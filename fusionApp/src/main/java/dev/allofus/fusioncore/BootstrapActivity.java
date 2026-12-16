package dev.allofus.fusioncore;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager.NameNotFoundException;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.util.Log;
import android.view.View;
import android.webkit.MimeTypeMap;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import dev.allofus.fusioncore.hooks.InstrumentationHooks;
import dev.allofus.fusioncore.hooks.ActivityManagerHooks;
import dev.allofus.fusioncore.hooks.NotificationManagerHooks;
import dev.allofus.fusioncore.hooks.PackageManagerHooks;
import dev.allofus.fusioncore.hooks.GameRuntime;
import dev.allofus.fusioncore.tools.Abertura;
import dev.allofus.fusioncore.tools.Aparelho;
import dev.allofus.fusioncore.tools.FusionConfig;
import dev.allofus.fusioncore.tools.Il2CppApiMapper;
import dev.allofus.fusioncore.tools.Preparacao;
import dev.allofus.fusioncore.tools.NativeLibraryManager;
import dev.allofus.fusioncore.tools.Utilities;
import dev.allofus.fusioncore.tools.UnityUtils;

public class BootstrapActivity extends AppCompatActivity {

    private static final String TAG = "FusionCore";

    public static final String EXTRA_TARGET_PACKAGE = "target_package";
    public static final String EXTRA_USE_ORIGINAL_LIBUNITY = "og_libunity";
    public static final String EXTRA_USE_IL2CPP2MONO = "use_il2cpp2mono";
    public static final String BACKUP_UNITY_VERSION = "2017.0.0";
    public static final String IL2CPP_API_MAP = "il2cpp-api.map";

    // CriCri Mods (11/11): o que a pessoa lê quando não abre. Uma frase cada; ficam aqui, junto de quem as mostra (ver Aparelho).
    private static final String FALHA_GERAL = "Algo deu errado ao preparar o jogo. Abra o app de novo: ele oferece o relatório para você mandar.";
    private static final String FALHA_DADOS = "Não consegui copiar os dados do Among Us. Confira o espaço do celular e toque em JOGAR de novo.";
    private static final String FALHA_PECAS = "Não consegui preparar as peças dos mods. Confira o espaço do celular e toque em JOGAR de novo.";
    private static final String FALHA_REDE = "Não consegui baixar uma peça do jogo (é só na primeira vez). Se estiver no Wi-Fi, tente pelos dados móveis e toque em JOGAR de novo.";
    private static final String FALHA_ESTRANHOS ="Achei arquivos estranhos na pasta dos mods e não consegui apagar. Reinicie o celular e tente de novo.";

    /**
     * CriCri Mods (11/11, "segundo plano no meio da preparação"): a preparação roda numa linha própria e a primeira vez demora; a pessoa sai
     * do app e volta. Então:
     *  - só UMA preparação por vez no processo (uma tela recriada pelo Android se junta à que já está rodando, não começa outra);
     *  - quem atualiza a tela é sempre a tela ATUAL, não a que começou a preparação;
     *  - o jogo só é aberto com o app na frente (o Android 10+ recusa calado abrir uma tela a partir do fundo: a pessoa voltava e não havia
     *    nada). Se ficou pronto no fundo, abre quando ela voltar.
     */
    private static final AtomicBoolean emAndamento = new AtomicBoolean(false);
    // (12/11, pendência da revisão de 11/11) A preparação começa num post da tela; se a tela for destruída antes do post rodar (o
    // Android fecha a tela logo ao abrir), o post nunca roda e a marca acima ficava presa: a próxima abertura no mesmo processo
    // "se juntava" a uma preparação que não existia e parava na tela de carregamento. Quem pôs a marca e não começou, solta.
    private static final AtomicBoolean fluxoComecou = new AtomicBoolean(false);
    private boolean poasAMarca;
    private static volatile BootstrapActivity atual;
    private static volatile Lancar lancamentoPendente;
    private static volatile String ultimoStatus;

    private interface Lancar {
        void com(BootstrapActivity tela);
    }

    private volatile boolean visivel;
    private TextView statusView;
    private TextView progressDetailsView;
    private ProgressBar spinnerProgress;
    private ProgressBar downloadProgress;
    private final AtomicReference<Uri> selectedFileUri = new AtomicReference<>(null);
    private volatile CountDownLatch filePickerLatch;
    private final ActivityResultLauncher<Intent> selectFileLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                try {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null && result.getData().getData() != null) {
                        Uri uri = result.getData().getData();
                        selectedFileUri.set(uri);
                    } else {
                        selectedFileUri.set(null);
                    }
                } finally {
                    if (filePickerLatch != null) {
                        filePickerLatch.countDown();
                    }
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Utilities.init(this);
        // (12/11) O gravador de erros tambem liga aqui: se o Android recriar o processo direto nesta tela (sem a tela inicial), um erro
        // de Java na abertura ainda deixa o arquivo com a pilha para o relatorio. Uma vez por processo (CrashDetector).
        try { dev.allofus.fusioncore.tools.CrashDetector.init(this); } catch (Exception ignored) { }
        setContentView(R.layout.activity_bootstrap);
        statusView = findViewById(R.id.bootstrap_status);
        progressDetailsView = findViewById(R.id.bootstrap_progress_details);
        spinnerProgress = findViewById(R.id.bootstrap_progress);
        downloadProgress = findViewById(R.id.bootstrap_download_progress);
        atual = this;

        String targetPackage = getIntent().getStringExtra(EXTRA_TARGET_PACKAGE);
        if (targetPackage == null || targetPackage.isEmpty()) {
            failAndFinish("No target package specified in intent extras!", null);
            return;
        }

        if (GameRuntime.jogoAberto()) {
            // (11/11, "queda na volta do login") O jogo já está aberto neste processo e alguém tocou em JOGAR de novo (a tela inicial pode
            // aparecer por cima do jogo na volta do login). Preparar tudo outra vez por cima do jogo vivo (ganchos, bibliotecas, arquivos
            // que ele está usando) é pedir queda: esta tela só sai da frente e o jogo, que está logo atrás, volta.
            Log.i(TAG, "The game is already open in this process: going back to it");
            finish();
            return;
        }

        if (!emAndamento.compareAndSet(false, true)) {
            // uma preparação já está rodando neste processo (esta tela foi recriada): só mostra por onde ela anda
            Log.i(TAG, "Bootstrap already running: this screen joins it");
            String status = ultimoStatus;
            if (status != null && statusView != null) statusView.setText(status);
            return;
        }
        poasAMarca = true;
        fluxoComecou.set(false);
        setPhaseStatus(getString(R.string.bootstrap_status_preparing));

        // Let the loading screen render first, then perform initialization work.
        statusView.post(() -> new Thread(() -> {
            fluxoComecou.set(true);
            try {
                runBootstrapFlow(targetPackage);
            } catch (Throwable t) {
                falhar(FALHA_GERAL, "Unexpected failure in the bootstrap flow", t, true);
            }
        }, "bootstrap-flow").start());
    }

    @Override
    protected void onStart() {
        super.onStart();
        visivel = true;
        atual = this;
        Lancar pendente = lancamentoPendente;
        if (pendente != null) {
            lancamentoPendente = null;
            Log.i(TAG, "The app is back in front: opening the game that was ready");
            pendente.com(this);
        }
    }

    @Override
    protected void onStop() {
        visivel = false;
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (atual == this) atual = null;
        // a preparação desta tela nunca começou (o post não rodou): solta a marca para a próxima abertura
        if (poasAMarca && !fluxoComecou.get()) {
            emAndamento.set(false);
            Log.i(TAG, "Bootstrap screen closed before the flow started: mark released");
        }
        super.onDestroy();
    }

    private void runBootstrapFlow(String targetPackage) {
        Context appContext = getApplicationContext();
        File appDataDir = new File(appContext.getFilesDir(), targetPackage);
        Abertura.ouvir(new Abertura.Ouvinte() {
            @Override public void etapa(String nome, int indice, int total) {
            }

            @Override public void progresso(long feito, long total) {
                // (11/11, app-telas) "Copiando o jogo…" só aparece quando há mesmo o que copiar (o andamento só vem nesse caso); antes a
                // frase "(só na primeira vez)" piscava em toda abertura
                setBytesStatus(getString(R.string.bootstrap_status_copy_assets), feito, total);
            }
        });
        Abertura.comecar(appContext, appDataDir);

        // CriCri Mods (11/11, "erros de compatibilidade"): o aparelho e o jogo servem? Antes de copiar, descompactar ou baixar qualquer coisa.
        Abertura.etapa(Abertura.CONFERIR);
        Aparelho.Problema problema = Aparelho.conferir(appContext, targetPackage, new File(getRuntimeDir(appContext), targetPackage));
        if (problema != null) {
            falhar(problema.mensagem, "Device check: " + problema.codigo, null, false);
            return;
        }

        Context gameContext;
        try {
            gameContext = createPackageContext(targetPackage, CONTEXT_IGNORE_SECURITY | CONTEXT_INCLUDE_CODE);
        } catch (Exception e) {
            falhar(FALHA_GERAL, "Failed to create package context for target package: " + targetPackage, e, true);
            return;
        }

        try {
            gameContext = GameRuntime.prepareGameContext(gameContext, getClassLoader());
        } catch (Exception e) {
            falhar(FALHA_GERAL, "Failed to configure classes.", e, true);
            return;
        }

        Intent launchIntent = getPackageManager().getLaunchIntentForPackage(targetPackage);
        if (launchIntent == null) {
            falhar(FALHA_GERAL, "No launch intent for target package: " + targetPackage, null, true);
            return;
        }

        ComponentName launcherComponent = launchIntent.getComponent();
        if (launcherComponent == null) {
            launcherComponent = launchIntent.resolveActivity(getPackageManager());
        }

        var overrideActivity = FusionSettings.getActivityOverrideForGame(this, targetPackage);
        try {
            if (!overrideActivity.equals(getString(R.string.settings_automatic))) {
                var overrideClass = gameContext.getClassLoader().loadClass(overrideActivity);
                if (overrideClass != null) {
                    launcherComponent = new ComponentName(targetPackage, overrideActivity);
                    Log.i(TAG, "Using override activity " + overrideActivity);
                    runOnUiThread(() -> Toast.makeText(this, "Using override activity " + overrideActivity, Toast.LENGTH_LONG).show());
                } else {
                    Log.i(TAG, "Failed to find override activity " + overrideActivity);
                    runOnUiThread(()-> Toast.makeText(this, "Failed to find override activity.", Toast.LENGTH_LONG).show());
                }
            }
        } catch (Exception e) {
            runOnUiThread(()-> Toast.makeText(this, "Exception when finding override activity.", Toast.LENGTH_LONG).show());
            Log.e(TAG, "Failed to get override activity "+ overrideActivity, e);
        }

        if (launcherComponent == null) {
            falhar(FALHA_GERAL, "Failed to resolve launcher activity for target package: " + targetPackage, null, true);
            return;
        }

        final int targetOrientation = resolveTargetOrientation(launcherComponent);
        // CriCri Mods (11/11, CriCri: "essa tela de carregamento também vira de cabeça pra baixo do nada"): the loading screen was
        // "locked" to whatever side the phone had when it opened, and the game then picked its own landscape side, so the picture
        // turned 180° at the switch. The loading screen now follows the same orientation rule as the game.
        runOnUiThread(() -> {
            try {
                BootstrapActivity tela = atual;
                (tela != null ? tela : this).setRequestedOrientation(targetOrientation);
            } catch (Exception ignored) {}
        });

        boolean useOriginalLibUnity = getIntent().getBooleanExtra(EXTRA_USE_ORIGINAL_LIBUNITY, false);
        boolean useIl2Cpp2Mono = getIntent().getBooleanExtra(EXTRA_USE_IL2CPP2MONO, false);
        FusionConfig config;

        try {
            config = prepareConfig(
                    appContext,
                    gameContext,
                    launcherComponent,
                    targetPackage,
                    appDataDir,
                    useOriginalLibUnity,
                    useIl2Cpp2Mono
            );
        } catch (Falha f) {
            falhar(f.paraAPessoa, f.getMessage(), f.getCause(), f.guardar);
            return;
        } catch (Throwable t) {
            falhar(FALHA_GERAL, "Failed while preparing Fusion runtime.", t, true);
            return;
        }

        Class<?> launcherClass;
        try {
            launcherClass = gameContext.getClassLoader().loadClass(launcherComponent.getClassName());
        } catch (ClassNotFoundException e) {
            // (11/11) antes só escrevia no log e a tela de espera ficava para sempre
            falhar(FALHA_GERAL, "Failed to get class for launcher activity: " + launcherComponent.getClassName(), e, true);
            return;
        }

        Abertura.etapa(Abertura.GANCHOS);
        setPhaseStatus(getString(R.string.bootstrap_status_installing_hooks));
        try {
            PackageManagerHooks.install(appContext, gameContext);
            ActivityManagerHooks.install(appContext, gameContext);
            NotificationManagerHooks.install(appContext, gameContext);
            GameRuntime.install(gameContext);
        } catch (Exception e) {
            falhar(FALHA_GERAL, "Failed to install base hooks", e, true);
            return;
        }

        var className = launcherComponent.getClassName();
        final Context preparedGameContext = gameContext;

        try {
            Abertura.etapa(Abertura.ABRIR);
            // Kaio Mods (16/12, "~2 min esperando o mod carregar"): quem demora é a geração do interop dentro do jogo, e ela
            // acontece DEPOIS desta tela. Se ela vai acontecer agora, a tela diz isso antes de entregar o jogo, em vez de um
            // "Abrindo o Among Us…" que fica parado dois minutos sem explicação. Nas aberturas normais, nada muda.
            setPhaseStatus(getString(vaiGerarInterop(config)
                    ? R.string.bootstrap_status_primeira_vez
                    : R.string.bootstrap_status_launching));
            initializeFusion(config);
            Lancar lancar = tela -> {
                try {
                    GameRuntime.initializeApplication(preparedGameContext, appContext);
                    var intent = new Intent(tela, launcherClass);

                    // Using the stub activity intent here avoids one extra layer of hooks running.
                    // Its not necessary but could be more performant.
                    var intentWrapped = new Intent(tela, StubActivity.class);
                    intentWrapped.putExtra(InstrumentationHooks.EXTRA_IS_DYNAMIC_ACTIVITY, true);
                    intentWrapped.putExtra(InstrumentationHooks.EXTRA_ORIGINAL_INTENT, intent);
                    intentWrapped.putExtra(InstrumentationHooks.EXTRA_FUSION_CONFIG, config);
                    intentWrapped.putExtra(InstrumentationHooks.EXTRA_TARGET_ORIENTATION, targetOrientation);
                    tela.startActivity(intentWrapped);
                    tela.finish();
                    Abertura.fim(true, null);
                    emAndamento.set(false);
                } catch (Throwable t) {
                    falhar(FALHA_GERAL, "Failed to launch target app's launcher activity: " + className, t, true);
                }
            };
            runOnMainThread(() -> {
                BootstrapActivity tela = atual;
                if (tela != null && tela.visivel && !tela.isFinishing()) {
                    lancar.com(tela);
                } else {
                    Log.i(TAG, "The game is ready but the app is not in front: it opens when the player comes back");
                    lancamentoPendente = lancar;
                }
            });
        } catch (Exception e) {
            falhar(FALHA_GERAL, "Failed to launch target app's launcher activity: " + className, e, true);
        }
    }

    /** Uma falha da preparação que já sabe o que dizer à pessoa. guardar = vira relatório oferecido na próxima abertura do app. */
    private static final class Falha extends RuntimeException {
        final String paraAPessoa;
        final boolean guardar;

        Falha(String paraAPessoa, String tecnico, Throwable causa, boolean guardar) {
            super(tecnico, causa);
            this.paraAPessoa = paraAPessoa;
            this.guardar = guardar;
        }
    }

    private void setPhaseStatus(String status) {
        ultimoStatus = status;
        runOnMainThread(() -> {
            BootstrapActivity tela = atual;
            if (tela == null) return;
            if (tela.statusView != null) {
                tela.statusView.setText(status);
            }
            if (tela.spinnerProgress != null) {
                tela.spinnerProgress.setVisibility(View.VISIBLE);
            }
            if (tela.downloadProgress != null) {
                tela.downloadProgress.setVisibility(View.GONE);
                tela.downloadProgress.setIndeterminate(false);
                tela.downloadProgress.setProgress(0);
            }
            if (tela.progressDetailsView != null) {
                tela.progressDetailsView.setVisibility(View.GONE);
                tela.progressDetailsView.setText("");
            }
        });
    }

    private void setDownloadStatus(long downloadedBytes, long totalBytes) {
        setBytesStatus(getString(R.string.bootstrap_status_downloading_libunity), downloadedBytes, totalBytes);
    }

    /** A barra com os números de uma etapa longa (baixar a peça, copiar os dados). status null = o texto da etapa fica como está. */
    private void setBytesStatus(@Nullable String status, long doneBytes, long totalBytes) {
        if (status != null) ultimoStatus = status;
        runOnMainThread(() -> {
            BootstrapActivity tela = atual;
            if (tela == null) return;
            if (tela.spinnerProgress != null) {
                tela.spinnerProgress.setVisibility(View.GONE);
            }
            // (11/11) totalBytes vem 0 ou -1 quando o servidor não diz o tamanho: a divisão por zero fechava o app no meio do download
            boolean hasTotal = totalBytes > 0L;
            int percent = hasTotal ? (int) Math.max(0L, Math.min(100L, (doneBytes * 100L) / totalBytes)) : 0;
            if (tela.downloadProgress != null) {
                tela.downloadProgress.setVisibility(View.VISIBLE);
                tela.downloadProgress.setIndeterminate(!hasTotal);
                if (hasTotal) {
                    tela.downloadProgress.setProgress(percent);
                }
            }
            if (status != null && tela.statusView != null) {
                tela.statusView.setText(status);
            }
            if (tela.progressDetailsView != null) {
                tela.progressDetailsView.setVisibility(View.VISIBLE);
                tela.progressDetailsView.setText(tela.getString(
                        R.string.bootstrap_download_progress,
                        percent,
                        formatBytes(doneBytes),
                        hasTotal ? formatBytes(totalBytes) : "?"
                ));
            }
        });
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double value = bytes;
        String[] units = new String[]{"B", "KB", "MB", "GB"};
        int unitIndex = 0;
        while (value >= 1024.0 && unitIndex < units.length - 1) {
            value /= 1024.0;
            unitIndex++;
        }
        return String.format(Locale.US, "%.1f %s", value, units[unitIndex]);
    }

    private void failAndFinish(String message, Throwable error) {
        falhar(FALHA_GERAL, message, error, error != null);
    }

    /**
     * CriCri Mods (11/11, ele: "tem gente conseguindo e outras não"): não abriu. Antes era um aviso em inglês que some em 3 segundos e o app
     * fechava. Agora: uma frase em português numa janela que espera a pessoa ler, o motivo técnico no log e na medida da abertura, e, quando
     * não é uma causa conhecida do aparelho, um arquivo que a tela inicial oferece como relatório na próxima vez.
     */
    private void falhar(String paraAPessoa, String tecnico, @Nullable Throwable erro, boolean guardarRelatorio) {
        if (erro != null) {
            Log.e(TAG, tecnico, erro);
        } else {
            Log.e(TAG, tecnico);
        }
        String etapa = Abertura.etapaAtual();
        Abertura.fim(false, tecnico + (erro == null ? "" : " (" + erro.getClass().getSimpleName() + ")"));
        if (guardarRelatorio) Abertura.guardarFalha(etapa, tecnico, erro);
        emAndamento.set(false);
        lancamentoPendente = null;
        runOnMainThread(() -> {
            BootstrapActivity tela = atual;
            if (tela == null) tela = this;
            final BootstrapActivity onde = tela;
            if (onde.statusView != null) {
                onde.statusView.setText(onde.getString(R.string.bootstrap_status_error));
            }
            if (onde.spinnerProgress != null) onde.spinnerProgress.setVisibility(View.GONE);
            if (onde.downloadProgress != null) onde.downloadProgress.setVisibility(View.GONE);
            if (onde.progressDetailsView != null) onde.progressDetailsView.setVisibility(View.GONE);
            if (onde.isFinishing() || onde.isDestroyed()) {
                Toast.makeText(onde.getApplicationContext(), paraAPessoa, Toast.LENGTH_LONG).show();
                return;
            }
            try {
                new AlertDialog.Builder(onde)
                        .setTitle(R.string.bootstrap_status_error)
                        .setMessage(paraAPessoa)
                        .setPositiveButton(android.R.string.ok, null)
                        .setOnDismissListener(d -> onde.finish())
                        .show();
            } catch (Exception e) {
                // a janela não pôde ser mostrada (tela indo embora): o aviso curto ainda aparece
                Toast.makeText(onde.getApplicationContext(), paraAPessoa, Toast.LENGTH_LONG).show();
                onde.finish();
            }
        });
    }

    private void runOnMainThread(Runnable runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run();
        } else {
            runOnUiThread(runnable);
        }
    }

    private void initializeFusion(FusionConfig config) {
        Log.i(TAG, "Initializing Fusion for " + config.gamePackageId + " via " + config.gameLauncherName);

        try {
            NativeLibraryManager.addFusionLibrary("main");
            NativeLibraryManager.addFusionLibrary("fusion");
            if(!config.isIl2Cpp2Mono) {
                NativeLibraryManager.addCacheLibrary("il2cpp");
            }
            else {
                NativeLibraryManager.addDotnetLibrary("il2cpp");
                NativeLibraryManager.addDotnetLibrary("monosgen-2.0");
            }
            NativeLibraryManager.addCacheLibrary("unity");
            NativeLibraryManager.setupLibraryHooks(config);
        } catch (Throwable t) {
            throw new IllegalStateException("Failed to initialize Fusion library routing", t);
        }
    }

    private static File getRuntimeDir(Context context) {
        return context.getDir("fusion_runtime", Context.MODE_PRIVATE);
    }

    /**
     * O BepInEx vai gerar o interop nesta abertura (a parte dos ~2 min)? Sim quando a pasta interop ainda não existe ou está vazia
     * (primeira vez, ou a Integridade acabou de apagá-la na etapa SEGURANÇA) — um list() só, sem custo — ou quando a Abertura marcou
     * primeira vez (dados do jogo recopiados/baixados: jogo atualizado regenera mesmo com a pasta cheia do interop velho). O preço
     * do "ou": uma abertura que só reextraiu as peças também mostra o aviso, mesmo abrindo rápido. No caminho Il2Cpp2Mono não há
     * geração de interop, então nunca avisa.
     */
    private static boolean vaiGerarInterop(FusionConfig config) {
        if (config.isIl2Cpp2Mono) return false;
        if (Abertura.primeiraVez()) return true;
        String[] itens = new File(config.bepInExDirectory, "interop").list();
        return itens == null || itens.length == 0;
    }

    HashMap<String, String> GetIL2CPPMap(File DeobfuscationDir){
        File MapFile = new File(DeobfuscationDir, IL2CPP_API_MAP);
        HashMap<String, String> map = new HashMap<>();
        if (!MapFile.exists() || !MapFile.isFile()) {
            return map;
        }
        try (BufferedReader reader = new BufferedReader(new FileReader(MapFile))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) {
                    continue;
                }
                int colonIndex = line.indexOf(':');
                if (colonIndex > 0) {
                    String normal = line.substring(0, colonIndex).trim();
                    String deobfuscated = line.substring(colonIndex + 1).trim();
                    if (!normal.isEmpty() && !deobfuscated.isEmpty()) {
                        map.put(normal, deobfuscated);
                    }
                }
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to parse IL2CPP API map file: " + MapFile.getAbsolutePath(), e);
        }
        return map;
    }

    /**
     * Kaio Mods 1.2.0: a preparação de arquivos roda em SEGUNDO PLANO desde que o
     * launcher abre (tools/Preparacao). Aqui, no JOGAR, a gente só aguarda o que
     * faltar (ou nada, se já estava pronto) mostrando o progresso real, revalida
     * o barato se a pessoa mexeu em mods/servidor/otimização, e monta o config.
     * O caminho Il2Cpp2Mono (não usado no Among Us) continua inline, como antes.
     */
    private FusionConfig prepareConfig(Context appContext,
                                       Context gameContext,
                                       ComponentName launcherComponent,
                                       String targetPackage,
                                       File appDataDir,
                                       boolean useOriginalLibUnity,
                                       boolean useIl2Cpp2Mono) {
        String gameLibDir = gameContext.getApplicationInfo().nativeLibraryDir;
        String appLibDir = appContext.getApplicationInfo().nativeLibraryDir;
        File dataOnSdCard = Utilities.getExternalFusionCoreDirectory(targetPackage, null);
        File bepInExDir = new File(dataOnSdCard, "BepInEx");
        File codeCacheScoped = new File(getRuntimeDir(appContext), targetPackage);

        if (useIl2Cpp2Mono) {
            Abertura.etapa(Abertura.DADOS);
            File assets = new File(dataOnSdCard, "Assets");
            File copiedData = new File(assets, "bin/Data");
            Utilities.copyAssets(gameContext.getApplicationInfo(), assets);
            String version = UnityUtils.TryGetVersion(copiedData);
            if (version == null) version = BACKUP_UNITY_VERSION;
            File dotnetDir = new File(getRuntimeDir(appContext), "mono");
            Utilities.extractZipFromAssets(appContext, "il2cpp2mono-arm64.zip", dotnetDir);
            ensureManagedDllsForMono(new File(dataOnSdCard, "PersistentData"));
            Abertura.etapa(Abertura.MAPA);
            return new FusionConfig(targetPackage, launcherComponent.flattenToString(), gameLibDir, appLibDir,
                    appDataDir.getAbsolutePath(), codeCacheScoped.getAbsolutePath(), bepInExDir.getAbsolutePath(),
                    dotnetDir.getAbsolutePath(), copiedData.getAbsolutePath(), version, useOriginalLibUnity, true,
                    new String[]{}, new String[]{}, GetIL2CPPMap(new File(bepInExDir, "Deobfuscation")));
        }

        // progresso real na tela enquanto aguarda o que falta da preparação
        Preparacao.Ouvinte ouvinte = (estado, porcento, etapa) -> {
            if (estado == Preparacao.Estado.PREPARANDO) {
                setPhaseStatus(getString(R.string.bootstrap_status_preparando_porcento, porcento));
            }
        };
        Preparacao.ouvir(ouvinte);
        Preparacao.Resultado r;
        try {
            Abertura.etapa(Abertura.DADOS);
            r = Preparacao.aguardar(appContext, targetPackage, useOriginalLibUnity, false);
            if (r.primeiraVez) Abertura.marcarPrimeiraVez();
            Abertura.etapa(Abertura.MODS);
            Preparacao.revalidarSeMudou(appContext, targetPackage);
        } catch (Preparacao.Falha f) {
            Preparacao.permitirNovaTentativa();
            throw new Falha(f.paraAPessoa, f.getMessage(), f.getCause(), f.guardar);
        } finally {
            Preparacao.pararDeOuvir(ouvinte);
        }

        Abertura.etapa(Abertura.MAPA);
        Map<String, String> il2cppMap = r.mapaApi;
        if (r.precisaMapaManual) {
            // jogo ofuscado sem mapa guardado: só agora pede o arquivo à pessoa (como antes)
            File pastaMapa = new File(r.bepInExDir, "Deobfuscation");
            Uri selected = promptForFile(R.string.boostrap_file_request_il2cpp_map, "map");
            if (selected == null) {
                runOnMainThread(() -> Toast.makeText(this, "WARNING: no il2cpp api deobfuscation map selected. are you sure you know what you are doing?", Toast.LENGTH_LONG).show());
            } else {
                try {
                    copyUriToFile(selected, new File(pastaMapa, Preparacao.IL2CPP_API_MAP));
                    il2cppMap = Preparacao.lerMapa(pastaMapa);
                    if (!r.usarLibUnityOriginal && !il2cppMap.isEmpty()) {
                        Il2CppApiMapper.patchLibUnity(new File(r.codeCacheScoped, "libunity.so"), il2cppMap);
                    }
                } catch (IOException e) {
                    Log.e(TAG, "Couldn't copy the deobfuscated il2cpp api map!", e);
                }
            }
        }

        return new FusionConfig(
                targetPackage,
                launcherComponent.flattenToString(),
                gameLibDir,
                appLibDir,
                appDataDir.getAbsolutePath(),
                r.codeCacheScoped.getAbsolutePath(),
                r.bepInExDir.getAbsolutePath(),
                r.dotnetDir.getAbsolutePath(),
                r.copiedData.getAbsolutePath(),
                r.versaoUnity,
                r.usarLibUnityOriginal,
                false,
                new String[]{},
                new String[]{},
                il2cppMap
        );
    }

    private void copyUriToFile(Uri sourceUri, File target) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Failed to create parent directory: " + parent.getAbsolutePath());
        }

        try (InputStream in = getContentResolver().openInputStream(sourceUri);
             FileOutputStream out = new FileOutputStream(target, false)) {
            if (in == null) {
                throw new IOException("Unable to open input stream for URI: " + sourceUri);
            }
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) {
                out.write(buffer, 0, count);
            }
        }
    }

    private void ensureManagedDllsForMono(File GameDir) {
        File managedDir = new File(GameDir, "mono");
        File[] existingFiles = managedDir.listFiles();
        if (managedDir.exists() && existingFiles != null && existingFiles.length > 0) {
            Log.i(TAG, "Managed DLLs already present in " + managedDir.getAbsolutePath() + ", skipping selection prompt.");
            return;
        }

        Uri zipUri = promptForFile(R.string.bootstrap_request_dlls, "zip");
        if (zipUri == null) {
            throw new IllegalStateException("No Managed Zip file selected!");
        }

        setPhaseStatus(getString(R.string.bootstrap_status_extracting_mono_dlls));
        if (!extractZipFile(zipUri, managedDir)) {
            throw new IllegalStateException("Invalid or corrupted Managed Zip file provided!");
        }
    }

    public Uri promptForFile(int messageResId, @Nullable String extension) {
        filePickerLatch = new CountDownLatch(1);
        selectedFileUri.set(null);

        final String cleanExt = extension != null ? extension.trim().toLowerCase(Locale.ROOT).replace(".", "") : "";

        runOnMainThread(() -> {
            if (isFinishing() || isDestroyed()) {
                if (filePickerLatch != null) {
                    filePickerLatch.countDown();
                }
                return;
            }
            Toast.makeText(this, messageResId, Toast.LENGTH_LONG).show();
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);

            if (!cleanExt.isEmpty()) {
                String mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(cleanExt);
                intent.setType(Objects.requireNonNullElse(mimeType, "*/*"));
            } else {
                intent.setType("*/*");
            }
            try {
                selectFileLauncher.launch(intent);
            } catch (Exception e) {
                Log.e(TAG, "Failed to launch file picker for extension: " + extension, e);
                if (filePickerLatch != null) {
                    filePickerLatch.countDown();
                }
            }
        });

        try {
            filePickerLatch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Log.e(TAG, "Interrupted while waiting for file picker result", e);
            return null;
        }

        Uri resultUri = selectedFileUri.get();
        if (resultUri != null && !cleanExt.isEmpty()) {
            String fileName = getFileNameFromUri(resultUri);
            if (fileName != null && !fileName.toLowerCase(Locale.ROOT).endsWith("." + cleanExt)) {
                Log.w(TAG, "Selected file '" + fileName + "' does not match required extension: ." + cleanExt);
                runOnMainThread(() -> Toast.makeText(this, "Selected file must be a ." + cleanExt + " file", Toast.LENGTH_LONG).show());
                return null;
            }
        }

        return resultUri;
    }

    private String getFileNameFromUri(Uri uri) {
        if (uri == null) return null;
        if ("content".equals(uri.getScheme())) {
            try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (index != -1) {
                        String name = cursor.getString(index);
                        if (name != null && !name.isEmpty()) {
                            return name;
                        }
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to query display name for URI: " + uri, e);
            }
        }
        String path = uri.getPath();
        if (path != null) {
            int cut = path.lastIndexOf('/');
            if (cut != -1) {
                return path.substring(cut + 1);
            }
            return path;
        }
        return null;
    }

    private boolean extractZipFile(Uri uri, File Target) {
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) {
                Log.e(TAG, "openInputStream returned null for URI: " + uri);
                return false;
            }
            Utilities.extractZipFromInputStream(is, Target);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to extract zip from URI: " + uri, e);
            return false;
        }
    }

    private int resolveTargetOrientation(ComponentName launcher) {
        try {
            ActivityInfo info = getPackageManager().getActivityInfo(launcher, 0);
            if (info.screenOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
                Log.i(TAG, "Target orientation unspecified; defaulting to landscape");
                return ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
            }
            return info.screenOrientation;
        } catch (NameNotFoundException e) {
            return ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
        }
    }

    private String resolveTargetGameAbi(String gameLibDir) {
        if (gameLibDir == null || gameLibDir.isEmpty()) {
            return null;
        }

        String abi = new File(gameLibDir).getName();
        if (abi.isEmpty()) {
            return null;
        }

        return abi;
    }
}
