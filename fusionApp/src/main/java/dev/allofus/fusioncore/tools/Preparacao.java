package dev.allofus.fusioncore.tools;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.util.Log;
import android.view.Display;
import android.view.WindowManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import dev.allofus.fusioncore.BuildConfig;

/**
 * Kaio Mods 1.2.0 (16/12, Kaio: "faça o carregamento em 2 plano enquanto tô no jogo
 * ele vai carregando aí no final só injenta... aperta play entra de uma vez").
 *
 * O que dá pra fazer de verdade, sem root: NÃO dá pra injetar o BepInEx num
 * Among Us vanilla já rodando nem trocar o processo no meio da partida sem
 * perder o jogo — os mods precisam nascer junto com o processo do jogo, e a
 * geração do interop precisa terminar antes de qualquer mod carregar.
 *
 * O mais perto disso: TODA a preparação de arquivos (copiar os dados do jogo,
 * descompactar BepInEx/.NET, baixar libunity/bibliotecas Unity, instalar os
 * mods, conferir a integridade, mapa de API) começa em SEGUNDO PLANO assim que
 * o launcher abre, enquanto a pessoa navega em Meus mods/Servidores/Otimização.
 * A tela inicial mostra "Preparando mods… X%" discreto. Ao apertar JOGAR:
 *  - se já preparou (aberturas seguintes): entra direto, sem tela extra;
 *  - se ainda está preparando: a tela de carregamento mostra o progresso real
 *    e o jogo abre sozinho assim que fica pronto.
 *
 * É uma preparação só por processo (single-flight): quem apertar JOGAR no meio
 * se junta à que já está rodando, nunca começa outra por cima. Se a pessoa
 * mudar mods/servidor/otimização depois de preparado, a assinatura muda e só
 * as etapas baratas (mods + integridade + opções de tela) rodam de novo no
 * JOGAR — o resto continua em cache.
 *
 * O que continua impossível aqui (documentado no README): a geração do
 * interop na primeira vez (~2 min) acontece dentro do processo do jogo, na
 * abertura dele. Ela não roda "enquanto joga sem mods" porque o jogo sem mods
 * é outro processo, que o Android não deixa a gente tocar sem root.
 */
public final class Preparacao {
    private static final String TAG = "KaioPreparacao";
    public static final String IL2CPP_API_MAP = "il2cpp-api.map";
    private static final String VERSAO_RESERVA = "2017.0.0";

    public enum Estado { PARADA, PREPARANDO, PRONTA, FALHOU }

    public interface Ouvinte {
        void mudou(Estado estado, int porcento, String etapa);
    }

    /** Falha com a frase pronta pra pessoa (mesmas frases do BootstrapActivity). */
    public static final class Falha extends RuntimeException {
        public final String paraAPessoa;
        public final boolean guardar;

        Falha(String paraAPessoa, String tecnico, Throwable causa, boolean guardar) {
            super(tecnico, causa);
            this.paraAPessoa = paraAPessoa;
            this.guardar = guardar;
        }
    }

    /** O resultado da preparação: tudo que o BootstrapActivity precisa pra montar o FusionConfig. */
    public static final class Resultado {
        public File bepInExDir, dotnetDir, copiedData, codeCacheScoped;
        public String versaoUnity;
        public boolean usarLibUnityOriginal;
        public Map<String, String> mapaApi = new HashMap<>();
        /** O jogo é ofuscado e não há mapa guardado: o Bootstrap ainda precisa pedir o arquivo à pessoa. */
        public boolean precisaMapaManual;
        /** Esta preparação fez trabalho de primeira vez (copiou/baixou/descompactou). */
        public boolean primeiraVez;
        String assinatura;
    }

    private static final Object trava = new Object();
    private static Estado estado = Estado.PARADA;
    private static int porcento;
    private static String etapa = "";
    private static Resultado resultado;
    private static Falha falha;
    private static CountDownLatch prontoLatch;
    private static String chaveAtual; // pacote + opções: mudar a opção invalida
    private static final List<Ouvinte> ouvintes = new CopyOnWriteArrayList<>();

    private Preparacao() {}

    public static Estado estado() { synchronized (trava) { return estado; } }
    public static int porcento() { synchronized (trava) { return porcento; } }
    public static String etapa() { synchronized (trava) { return etapa; } }
    public static boolean pronta() { return estado() == Estado.PRONTA; }

    public static void ouvir(Ouvinte o) { if (o != null && !ouvintes.contains(o)) ouvintes.add(o); }
    public static void pararDeOuvir(Ouvinte o) { ouvintes.remove(o); }

    private static void avisar() {
        Estado e; int p; String et;
        synchronized (trava) { e = estado; p = porcento; et = etapa; }
        for (Ouvinte o : ouvintes) {
            try { o.mudou(e, p, et); } catch (Exception ignored) {}
        }
    }

    private static void marcar(String novaEtapa, int novoPorcento) {
        synchronized (trava) {
            etapa = novaEtapa;
            if (novoPorcento > porcento) porcento = Math.min(100, novoPorcento);
        }
        avisar();
    }

    private static String chave(String pacote, boolean libOriginal, boolean il2cpp2mono) {
        return pacote + "|" + libOriginal + "|" + il2cpp2mono;
    }

    /**
     * Começa a preparar em segundo plano (se ainda não estiver preparando/pronto
     * com as mesmas opções). Chamar ao abrir o launcher e de novo ao voltar pra
     * tela inicial é seguro: vira no-op quando já está pronto.
     */
    public static void iniciarEmSegundoPlano(Context context, String pacote,
                                             boolean libOriginal, boolean il2cpp2mono) {
        if (il2cpp2mono) return; // caminho antigo com seletor de arquivo: só no JOGAR
        Context app = context.getApplicationContext();
        synchronized (trava) {
            String chave = chave(pacote, libOriginal, il2cpp2mono);
            if (chave.equals(chaveAtual) && (estado == Estado.PREPARANDO || estado == Estado.PRONTA)) return;
            chaveAtual = chave;
            estado = Estado.PREPARANDO;
            porcento = 0;
            etapa = "conferir";
            resultado = null;
            falha = null;
            prontoLatch = new CountDownLatch(1);
        }
        avisar();
        Thread t = new Thread(() -> executar(app, pacote, libOriginal), "kaio-preparacao");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1); // segundo plano de verdade: não disputa com a tela
        t.start();
    }

    /**
     * Espera a preparação terminar (começando agora se ninguém começou) e devolve
     * o resultado. É o que o BootstrapActivity chama no JOGAR: se já estava
     * pronto, volta na hora; se estava preparando, só aguarda o resto.
     */
    public static Resultado aguardar(Context context, String pacote,
                                     boolean libOriginal, boolean il2cpp2mono) {
        iniciarEmSegundoPlano(context, pacote, libOriginal, il2cpp2mono);
        CountDownLatch latch;
        synchronized (trava) { latch = prontoLatch; }
        if (latch != null) {
            try { latch.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        synchronized (trava) {
            if (estado == Estado.PRONTA && resultado != null) return resultado;
            if (falha != null) throw falha;
        }
        throw new Falha("Algo deu errado ao preparar o jogo. Abra o app de novo: ele oferece o relatório para você mandar.",
                "Preparacao terminou sem resultado nem falha", null, true);
    }

    /** Depois de uma falha, o próximo JOGAR tenta de novo do zero (o cache bom continua no disco). */
    public static void permitirNovaTentativa() {
        synchronized (trava) {
            if (estado == Estado.FALHOU) {
                estado = Estado.PARADA;
                chaveAtual = null;
            }
        }
    }

    /**
     * A pessoa pode ter mexido em mods/servidor/otimização enquanto preparava ou
     * depois de pronto. Se a assinatura mudou, roda só o barato (instalar mods,
     * integridade, opções de tela) — segundos, não a preparação inteira.
     * Chamar no JOGAR, depois de {@link #aguardar}. Devolve true se refez algo.
     */
    public static boolean revalidarSeMudou(Context context, String pacote) {
        Resultado r;
        synchronized (trava) { r = resultado; }
        if (r == null) return false;
        String agora = assinatura(context);
        if (agora.equals(r.assinatura)) return false;
        Log.i(TAG, "mods/servidor/otimizacao mudaram depois da preparacao: refazendo so o barato");
        Context app = context.getApplicationContext();
        Set<String> verificados = ModsManager.install(app, r.bepInExDir);
        if (!Integridade.conferir(app, r.bepInExDir, verificados, pacote)) {
            throw new Falha("Achei arquivos estranhos na pasta dos mods e não consegui apagar. Reinicie o celular e tente de novo.",
                    "Arquivos nao verificados na pasta de mods que nao deu para remover", null, true);
        }
        Otimizacoes.prepararJogo(app, tela(app), r.bepInExDir);
        synchronized (trava) { r.assinatura = agora; }
        return true;
    }

    /** Assinatura barata do que a pessoa pode mudar nas telas: mods ligados, DLLs dela, servidor/otimização. */
    static String assinatura(Context context) {
        StringBuilder sb = new StringBuilder();
        for (ModsManager.Mod mod : ModsManager.catalog(context)) {
            sb.append(mod.id).append('=').append(ModsManager.isEnabled(context, mod) ? 1 : 0).append(';');
        }
        for (File dll : MeusMods.listar(context)) {
            sb.append(dll.getName()).append(':').append(dll.length()).append(':').append(dll.lastModified())
                    .append(':').append(MeusMods.isAtivo(context, dll.getName()) ? 1 : 0).append(';');
        }
        for (String prefs : new String[]{KaioConfig.PREFS_OTIMIZACAO, KaioConfig.PREFS_SERVIDORES}) {
            Map<String, ?> tudo = context.getSharedPreferences(prefs, Context.MODE_PRIVATE).getAll();
            List<String> chaves = new ArrayList<>(tudo.keySet());
            java.util.Collections.sort(chaves);
            for (String k : chaves) sb.append(prefs).append('/').append(k).append('=').append(tudo.get(k)).append(';');
        }
        return sb.toString();
    }

    private static Display tela(Context context) {
        try {
            WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            return wm != null ? wm.getDefaultDisplay() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static File pastaDoMotor(Context context) {
        return context.getDir("fusion_runtime", Context.MODE_PRIVATE);
    }

    // ---------------- o trabalho (fora da thread da tela) ----------------

    private static void executar(Context app, String pacote, boolean libOriginalPedida) {
        long comeco = System.currentTimeMillis();
        try {
            Resultado r = preparar(app, pacote, libOriginalPedida);
            r.assinatura = assinatura(app);
            synchronized (trava) {
                resultado = r;
                estado = Estado.PRONTA;
                porcento = 100;
                etapa = "pronto";
            }
            Log.i(TAG, "preparacao pronta em " + (System.currentTimeMillis() - comeco) + " ms"
                    + (r.primeiraVez ? " (primeira vez)" : " (cache)"));
        } catch (Falha f) {
            synchronized (trava) { falha = f; estado = Estado.FALHOU; }
            Log.e(TAG, "preparacao falhou: " + f.getMessage(), f.getCause());
        } catch (Throwable t) {
            synchronized (trava) {
                falha = new Falha("Algo deu errado ao preparar o jogo. Abra o app de novo: ele oferece o relatório para você mandar.",
                        "Unexpected failure in background preparation", t, true);
                estado = Estado.FALHOU;
            }
            Log.e(TAG, "preparacao falhou", t);
        } finally {
            CountDownLatch latch;
            synchronized (trava) { latch = prontoLatch; }
            if (latch != null) latch.countDown();
            avisar();
        }
    }

    /**
     * As etapas de arquivo da abertura, na mesma ordem e com as mesmas frases de
     * erro que o BootstrapActivity usava — só que rodando desde que o launcher
     * abre. Pesos do progresso: conferir 2, dados 33, peças 20 (em paralelo),
     * unity 15, mods 10, segurança 15, resto 5.
     */
    private static Resultado preparar(Context app, String pacote, boolean libOriginalPedida) {
        Resultado r = new Resultado();
        boolean usarOriginal = libOriginalPedida;

        marcar("conferir", 2);
        Aparelho.Problema problema = Aparelho.conferir(app, pacote, new File(pastaDoMotor(app), pacote));
        if (problema != null) {
            throw new Falha(problema.mensagem, "Device check: " + problema.codigo, null, false);
        }

        ApplicationInfo jogoInfo;
        String gameLibDir;
        try {
            jogoInfo = app.getPackageManager().getApplicationInfo(pacote, 0);
            gameLibDir = jogoInfo.nativeLibraryDir;
        } catch (Exception e) {
            throw new Falha("Algo deu errado ao preparar o jogo. Abra o app de novo: ele oferece o relatório para você mandar.",
                    "Failed to read game application info", e, true);
        }
        String abi = gameLibDir == null ? null : new File(gameLibDir).getName();
        if (abi != null && abi.isEmpty()) abi = null;

        File dataOnSdCard = Utilities.getExternalFusionCoreDirectory(pacote, null);
        r.bepInExDir = new File(dataOnSdCard, "BepInEx");
        r.codeCacheScoped = new File(pastaDoMotor(app), pacote);
        r.dotnetDir = new File(pastaDoMotor(app), "dotnet");

        // As peças do app (BepInEx + .NET) não dependem do jogo: em paralelo com a cópia dos dados.
        final boolean[] pecasOk = {true, true};
        final boolean[] pecasExtraiu = {false};
        Thread pecas = new Thread(() -> {
            long antes = tamanhoDaPasta(r.bepInExDir) + tamanhoDaPasta(r.dotnetDir);
            pecasOk[0] = Utilities.extractZipFromAssetsIfChanged(app, "BepInEx-arm64.zip", r.bepInExDir, "config/");
            pecasOk[1] = Utilities.extractZipFromAssetsIfChanged(app, "dotnet-arm64.zip", r.dotnetDir, null);
            pecasExtraiu[0] = antes == 0;
        }, "kaio-preparacao-pecas");
        pecas.setDaemon(true);
        pecas.start();

        marcar("dados", 5);
        File assets = new File(dataOnSdCard, "Assets");
        File copiedData = new File(assets, "bin/Data");
        r.copiedData = copiedData;
        String carimboDoJogo = null;
        long jogoAtualizadoEm = 0L;
        try {
            PackageInfo jogo = app.getPackageManager().getPackageInfo(pacote, 0);
            long codigo = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? jogo.getLongVersionCode() : jogo.versionCode;
            carimboDoJogo = codigo + "|" + jogo.lastUpdateTime;
            jogoAtualizadoEm = jogo.lastUpdateTime;
        } catch (Exception e) {
            Log.w(TAG, "Could not read the game's version: the copy of its data is kept as it is");
        }
        boolean copiou;
        try {
            copiou = Utilities.copyAssets(jogoInfo, assets, carimboDoJogo, jogoAtualizadoEm,
                    (feito, total) -> {
                        r.primeiraVez = true;
                        if (total > 0) marcar("dados", 5 + (int) (30L * Math.min(feito, total) / total));
                    });
        } catch (Utilities.SemEspaco e) {
            esperar(pecas);
            throw new Falha(Aparelho.faltaEspaco(e.faltam), "No space to copy the game's data", e, false);
        }
        if (!copiou) {
            Log.e(TAG, "Failed to copy Unity Data assets! BepInEx may not work correctly.");
            if (!new File(copiedData, "Managed/Metadata/" + GlobalMetadata.FILE_NAME).isFile()) {
                esperar(pecas);
                throw new Falha("Não consegui copiar os dados do Among Us. Confira o espaço do celular e toque em JOGAR de novo.",
                        "Failed to copy the Unity Data assets", null, true);
            }
        }
        aplicarMetadataOverride(pacote, copiedData, jogoInfo);
        marcar("dados", 35);

        marcar("unity", 38);
        String versao = UnityUtils.TryGetVersion(copiedData);
        if (!BuildConfig.ALLOW_RUNTIME_DOWNLOADS) usarOriginal = true;
        if (versao == null) {
            Log.e(TAG, "Failed to determine Unity version! BepInEx may not work correctly.");
            versao = VERSAO_RESERVA;
            usarOriginal = true;
        } else if (!usarOriginal) {
            if (LibUnityDownloader.downloadAndCacheSafely(r.codeCacheScoped, versao, abi,
                    new LibUnityDownloader.DownloadProgressListener() {
                        @Override public void onDownloadStarted(String url, long totalBytes) {
                            r.primeiraVez = true;
                            marcar("unity", 40);
                        }
                        @Override public void onDownloadProgress(long baixado, long total) {
                            if (total > 0) marcar("unity", 40 + (int) (10L * Math.min(baixado, total) / total));
                        }
                        @Override public void onDownloadFinished(boolean success, boolean usedCache) {}
                    })) {
                Log.i(TAG, "Successfully downloaded libunity for version " + versao + " and ABI " + abi);
            } else {
                Log.e(TAG, "Failed to download libunity for version " + versao + ", falling back to original.");
                usarOriginal = true;
            }
        }
        r.versaoUnity = versao;
        r.usarLibUnityOriginal = usarOriginal;
        marcar("unity", 50);

        marcar("pecas", 52);
        esperar(pecas);
        if (!pecasOk[0] || !pecasOk[1]) {
            throw new Falha("Não consegui preparar as peças dos mods. Confira o espaço do celular e toque em JOGAR de novo.",
                    "Failed to unpack " + (pecasOk[0] ? "dotnet-arm64.zip" : "BepInEx-arm64.zip"), null, true);
        }
        if (pecasExtraiu[0]) r.primeiraVez = true;
        Utilities.setFirstLaunchOptions(r.bepInExDir);
        if (!BuildConfig.ALLOW_RUNTIME_DOWNLOADS) {
            Utilities.setUnityBaseLibrariesSource(r.bepInExDir, "");
        } else {
            Utilities.setUnityBaseLibrariesSource(r.bepInExDir, Utilities.DEFAULT_UNITY_BASE_LIBRARIES_SOURCE);
            if (!VERSAO_RESERVA.equals(versao)) {
                if (!UnityBaseLibraries.resolve(r.bepInExDir, versao, () -> {
                    r.primeiraVez = true;
                    marcar("pecas", 58);
                })) {
                    throw new Falha("Não consegui baixar uma peça do jogo (é só na primeira vez). Se estiver no Wi-Fi, tente pelos dados móveis e toque em JOGAR de novo.",
                            "Unity base libraries for " + versao + " unavailable and no interop yet", null, false);
                }
            }
        }
        marcar("pecas", 65);

        marcar("mods", 68);
        Set<String> verificados = ModsManager.install(app, r.bepInExDir);
        marcar("seguranca", 78);
        if (!Integridade.conferir(app, r.bepInExDir, verificados, pacote)) {
            throw new Falha("Achei arquivos estranhos na pasta dos mods e não consegui apagar. Reinicie o celular e tente de novo.",
                    "Arquivos nao verificados na pasta de mods que nao deu para remover", null, true);
        }
        marcar("conta", 93);
        Otimizacoes.prepararJogo(app, tela(app), r.bepInExDir);

        marcar("mapa", 96);
        resolverMapa(app, gameLibDir, r);
        marcar("pronto", 100);
        return r;
    }

    /** O mapa de API sem pedir arquivo a ninguém: automático ou o guardado. Se faltar, o Bootstrap pede no JOGAR. */
    private static void resolverMapa(Context app, String gameLibDir, Resultado r) {
        File gameLibIl2Cpp = new File(gameLibDir, "libil2cpp.so");
        File cachedLibUnity = new File(r.codeCacheScoped, "libunity.so");
        if (!r.usarLibUnityOriginal) {
            try {
                Map<String, String> mapa = Il2CppApiMapper.prepare(
                        new File(gameLibDir, "libunity.so"), gameLibIl2Cpp, cachedLibUnity);
                if (!mapa.isEmpty()) {
                    r.mapaApi = mapa;
                    return;
                }
            } catch (IOException e) {
                Log.e(TAG, "Failed to map obfuscated il2cpp exports automatically", e);
            }
        }
        try {
            if (!Il2CppApiMapper.hasObfuscatedExports(gameLibIl2Cpp)) return;
        } catch (IOException e) {
            Log.e(TAG, "Failed to read il2cpp exports", e);
            return;
        }
        File pastaMapa = new File(r.bepInExDir, "Deobfuscation");
        File arquivoMapa = new File(pastaMapa, IL2CPP_API_MAP);
        if (!arquivoMapa.isFile()) {
            r.precisaMapaManual = true;
            return;
        }
        r.mapaApi = lerMapa(pastaMapa);
        if (!r.usarLibUnityOriginal && !r.mapaApi.isEmpty()) {
            try {
                Il2CppApiMapper.patchLibUnity(cachedLibUnity, r.mapaApi);
            } catch (IOException e) {
                Log.e(TAG, "Failed to apply il2cpp api map to libunity", e);
            }
        }
    }

    /** Lê o il2cpp-api.map guardado (mesmo formato que o BootstrapActivity lia). */
    public static Map<String, String> lerMapa(File pastaMapa) {
        Map<String, String> mapa = new HashMap<>();
        File arquivo = new File(pastaMapa, IL2CPP_API_MAP);
        if (!arquivo.isFile()) return mapa;
        try (BufferedReader leitor = new BufferedReader(new FileReader(arquivo))) {
            String linha;
            while ((linha = leitor.readLine()) != null) {
                linha = linha.trim();
                if (linha.isEmpty() || linha.startsWith("#") || linha.startsWith("//")) continue;
                int doisPontos = linha.indexOf(':');
                if (doisPontos > 0) {
                    String normal = linha.substring(0, doisPontos).trim();
                    String real = linha.substring(doisPontos + 1).trim();
                    if (!normal.isEmpty() && !real.isEmpty()) mapa.put(normal, real);
                }
            }
        } catch (IOException e) {
            Log.e(TAG, "Failed to parse IL2CPP API map file: " + arquivo.getAbsolutePath(), e);
        }
        return mapa;
    }

    /** A troca de global-metadata.dat só vale se o do jogo for mesmo cifrado (Among Us não é). Ver BootstrapActivity. */
    private static void aplicarMetadataOverride(String pacote, File copiedData, ApplicationInfo jogoInfo) {
        if (!GlobalMetadata.hasValidOverride(pacote)) return;
        if (!GlobalMetadata.isEncrypted(jogoInfo)) {
            Log.w(TAG, "Ignoring the global-metadata override: this game's metadata is not encrypted");
            return;
        }
        File destino = new File(copiedData, "Managed/Metadata/" + GlobalMetadata.FILE_NAME);
        try (InputStream in = new FileInputStream(GlobalMetadata.getOverrideFile(pacote));
             FileOutputStream out = new FileOutputStream(destino, false)) {
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            Log.i(TAG, "Applied global-metadata override to " + destino.getAbsolutePath());
        } catch (IOException e) {
            Log.e(TAG, "Failed to apply global-metadata override", e);
        }
    }

    private static long tamanhoDaPasta(File pasta) {
        File[] itens = pasta == null ? null : pasta.listFiles();
        return itens == null ? 0 : itens.length;
    }

    private static void esperar(Thread linha) {
        if (linha == null) return;
        try {
            linha.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
