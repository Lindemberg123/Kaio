package dev.allofus.fusioncore;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.materialswitch.MaterialSwitch;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.allofus.fusioncore.tools.Atalho;
import dev.allofus.fusioncore.tools.CrashDetector;
import dev.allofus.fusioncore.tools.GlobalMetadata;
import dev.allofus.fusioncore.tools.Guia;
import dev.allofus.fusioncore.tools.KaioConfig;
import dev.allofus.fusioncore.tools.MeusMods;
import dev.allofus.fusioncore.tools.ModsManager;
import dev.allofus.fusioncore.tools.Preparacao;
import dev.allofus.fusioncore.tools.Utilities;

// Kaio Mods: a tela inicial. Um jogo (Among Us), os mods embutidos com chave liga/desliga, os botões
// Meus mods / Servidores / Otimização e o JOGAR. Sem conta, sem chave e sem catálogo remoto: nenhum
// login é prometido e nenhum mod é baixado. O fluxo de abertura (permissões, metadados,
// BootstrapActivity) é o do Fusion Core, intacto.
public class SelectorActivity extends AppCompatActivity {
    private static final String TAG = "FusionCore";
    /** Sent by the "Jogar com mods" icon: press PLAY right away. */
    public static final String EXTRA_JOGAR_AGORA = "dev.allofus.fusioncore.JOGAR_AGORA";

    private String pendingLaunchPackage;
    private String pendingMetadataPackage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Utilities.init(this);
        setContentView(R.layout.activity_selector);

        View root = findViewById(R.id.selector_root);
        Utilities.applyWindowInsets(root, 0);
        // the content scrolls under the fixed play bar: keep its end reachable above the bar
        View barra = findViewById(R.id.barra_jogar);
        View scroll = findViewById(R.id.scroll);
        barra.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                scroll.setPadding(scroll.getPaddingLeft(), scroll.getPaddingTop(), scroll.getPaddingRight(), b - t));

        findViewById(R.id.play_button).setOnClickListener(v -> jogar());
        findViewById(R.id.jogar_sem_mods_button).setOnClickListener(v -> jogarSemMods());
        findViewById(R.id.install_game_button).setOnClickListener(v -> openGameStorePage());
        findViewById(R.id.about_button).setOnClickListener(v -> showAbout());
        findViewById(R.id.about_link).setOnClickListener(v -> showAbout());
        findViewById(R.id.tutorial_link).setOnClickListener(v -> mostrarGuia());
        findViewById(R.id.atalho_button).setOnClickListener(v -> pedirAtalho());
        findViewById(R.id.meus_mods_button).setOnClickListener(
                v -> startActivity(new Intent(this, MeusModsActivity.class)));
        findViewById(R.id.servidores_button).setOnClickListener(
                v -> startActivity(new Intent(this, ServidoresActivity.class)));
        findViewById(R.id.otimizacao_button).setOnClickListener(
                v -> startActivity(new Intent(this, OtimizacaoActivity.class)));
        // a seção de conta/chave saiu do Kaio Mods: escondida sempre (o layout mantém os ids antigos)
        findViewById(R.id.secao_conta).setVisibility(View.GONE);

        CrashDetector.init(this);
        // Kaio Mods 1.2.0: a preparação começa em segundo plano assim que o app
        // abre, enquanto a pessoa navega nas telas. JOGAR só aguarda o resto.
        Preparacao.ouvir(ouvintePreparacao);
        comecarPreparacao();
        lancandoAgora = jogarSePedido(getIntent());
    }

    // true while this screen was opened only to launch the game ("Jogar com mods"): no guide over it then
    private boolean lancandoAgora;

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        jogarSePedido(intent);
    }

    private boolean jogarSePedido(Intent intent) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_JOGAR_AGORA, false)) return false;
        intent.removeExtra(EXTRA_JOGAR_AGORA);
        if (findGame() == null) return false;
        maybeLaunchBootstrap(BuildConfig.TARGET_PACKAGE);
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        // The game may have been installed or updated while we were in the background.
        refresh();
        comecarPreparacao();
        atualizarPreparacao();
        java.io.File erro = lancandoAgora ? null : dev.allofus.fusioncore.tools.RelatorioDeErro.novo(this);
        if (erro != null) {
            findViewById(R.id.selector_root).postDelayed(() -> {
                if (!isFinishing() && getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) oferecerRelatorio(erro);
            }, 450);
        } else if (!lancandoAgora && !Guia.jaVisto(this)) {
            findViewById(R.id.selector_root).postDelayed(() -> {
                if (!isFinishing() && getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) mostrarGuia();
            }, 450);
        } else if (!lancandoAgora && !Atalho.jaOferecido(this) && findGame() != null && Atalho.suportado(this)) {
            // once, after the guide: the shortcut that keeps the habit from opening the plain game
            findViewById(R.id.selector_root).postDelayed(() -> {
                if (!isFinishing() && getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) oferecerAtalho();
            }, 600);
        }
        lancandoAgora = false;
    }

    // CriCri Mods (11/11): the app or the game closed by itself last time. The player chooses to share or copy the report; nothing is sent by us.
    private void oferecerRelatorio(java.io.File erro) {
        dev.allofus.fusioncore.tools.RelatorioDeErro.marcarVisto(this, erro);
        String texto = dev.allofus.fusioncore.tools.RelatorioDeErro.montar(this, erro);
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.relatorio_titulo)
                .setMessage(R.string.relatorio_texto)
                .setPositiveButton(R.string.relatorio_mandar, (d, w) -> {
                    Intent enviar = new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.relatorio_assunto))
                            .putExtra(Intent.EXTRA_TEXT, texto);
                    try { startActivity(Intent.createChooser(enviar, getString(R.string.relatorio_mandar))); }
                    catch (Exception e) { copiarRelatorio(texto); }
                })
                // (11/11, ele: "menos complexidade") two buttons: the phone's share sheet already offers "Copiar"; without any app to
                // share with, "Mandar" copies by itself (the catch above)
                .setNegativeButton(R.string.relatorio_agora_nao, null)
                .show();
    }

    private void copiarRelatorio(String texto) {
        android.content.ClipboardManager cm = getSystemService(android.content.ClipboardManager.class);
        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.relatorio_assunto), texto));
        android.widget.Toast.makeText(this, R.string.relatorio_copiado, android.widget.Toast.LENGTH_SHORT).show();
    }

    // Guia da primeira vez (também pelo "Como usar o app" no rodapé): os botões novos e o JOGAR.
    // Sem passo de conta: o Kaio Mods não promete login.
    private void mostrarGuia() {
        // without the game the one thing to do is on the button; the guide waits for the game (it is not marked as seen)
        if (findGame() == null) return;
        Guia.mostrar(this, java.util.Arrays.asList(
                new Guia.Passo(findViewById(R.id.ferramentas_botoes), R.string.guia_ferramentas_titulo, R.string.guia_ferramentas_texto),
                new Guia.Passo(findViewById(R.id.play_button), R.string.guia_jogar_titulo, R.string.guia_jogar_texto)));
    }

    private void refresh() {
        PackageInfo game = findGame();
        String gameVersion = game != null ? game.versionName : null;

        ImageView icon = findViewById(R.id.game_icon);
        TextView status = findViewById(R.id.game_status);
        if (game != null) {
            icon.setImageDrawable(getPackageManager().getApplicationIcon(game.applicationInfo));
            boolean conferido = modsConferidos(gameVersion);
            // (11/11, ele: "menos texto") the version number left this line: it is in "Sobre" (the i up there) and, for a mod that
            // was not checked on it, in that mod's details
            status.setText(conferido ? R.string.jogo_pronto : R.string.jogo_nao_conferido);
            status.setTextColor(ContextCompat.getColor(this, conferido ? R.color.cricri_ok : R.color.cricri_warning));
            Log.i(TAG, "Among Us installed: " + gameVersion);
        } else {
            icon.setImageResource(R.drawable.ic_jogo_ausente);
            status.setText(R.string.game_not_installed);
            status.setTextColor(ContextCompat.getColor(this, R.color.cricri_erro));
        }
        // without the game, the one action becomes installing it: no account, no shortcut and no guide to offer yet
        findViewById(R.id.play_button).setVisibility(game != null ? View.VISIBLE : View.GONE);
        // the shortcut button is there only while there is something to do: it leaves once the shortcut is on the home screen
        findViewById(R.id.atalho_button).setVisibility(
                game != null && Atalho.suportado(this) && !atalhoNaTelaInicial() ? View.VISIBLE : View.GONE);
        findViewById(R.id.install_game_button).setVisibility(game != null ? View.GONE : View.VISIBLE);
        findViewById(R.id.secao_conta).setVisibility(View.GONE);
        findViewById(R.id.tutorial_link).setVisibility(game != null ? View.VISIBLE : View.GONE);

        populateMods(game != null ? gameVersion : null);
        atualizarResumo(game != null);
    }

    // The "Among Us (mod)" shortcut is pinned on the home screen (the launcher tells the system; a launcher that does not answer
    // counts as "not there", and the button stays).
    private boolean atalhoNaTelaInicial() {
        try {
            for (androidx.core.content.pm.ShortcutInfoCompat atalho : androidx.core.content.pm.ShortcutManagerCompat
                    .getShortcuts(this, androidx.core.content.pm.ShortcutManagerCompat.FLAG_MATCH_PINNED)) {
                if (Atalho.ID.equals(atalho.getId())) return true;
            }
        } catch (Exception e) {
            Log.w(TAG, "nao li os atalhos da tela inicial: " + e.getClass().getSimpleName());
        }
        return false;
    }

    // every mod that is on was checked on this game version
    private boolean modsConferidos(String gameVersion) {
        for (ModsManager.Mod mod : ModsManager.catalog(this)) {
            if (!mod.hidden && ModsManager.isEnabled(this, mod) && !mod.supportsGame(gameVersion)) return false;
        }
        return true;
    }

    // A linha acima do JOGAR: quantos mods ligados (embutidos + DLLs do usuário) e qual servidor.
    private void atualizarResumo(boolean temJogo) {
        TextView resumo = findViewById(R.id.jogar_resumo);
        if (!temJogo) {
            resumo.setText(R.string.resumo_sem_jogo);
            return;
        }
        int ligados = 0;
        java.util.Set<String> nomesEmbutidos = new java.util.HashSet<>();
        for (ModsManager.Mod mod : ModsManager.catalog(this)) {
            nomesEmbutidos.add(mod.file.toLowerCase(java.util.Locale.ROOT));
            if (!mod.hidden && ModsManager.isEnabled(this, mod)) ligados++;
        }
        for (java.io.File dll : MeusMods.listar(this)) {
            // DLL com nome de mod embutido é ignorada no JOGAR: não conta como ligada
            if (MeusMods.isAtivo(this, dll.getName())
                    && !nomesEmbutidos.contains(dll.getName().toLowerCase(java.util.Locale.ROOT))) ligados++;
        }
        String mods = ligados == 0 ? getString(R.string.resumo_sem_mods)
                : ligados == 1 ? getString(R.string.resumo_um_mod)
                : getString(R.string.resumo_mods_format, ligados);
        KaioConfig.Servidor servidor = KaioConfig.servidorAtivo(this);
        String onde = servidor != null
                ? getString(R.string.resumo_servidor_format, servidor.nome)
                : getString(R.string.resumo_oficiais);
        resumo.setText(mods + " · " + onde);
    }

    private int corSecundaria() {
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.textColorSecondary, tv, true);
        return tv.resourceId != 0 ? ContextCompat.getColor(this, tv.resourceId) : tv.data;
    }

    // ---- the habit of opening the plain game (tools/Atalho) ----

    private void oferecerAtalho() {
        Atalho.marcarOferecido(this);
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.atalho_dica_titulo)
                .setMessage(R.string.atalho_dica_texto)
                .setPositiveButton(R.string.atalho_por, (d, w) -> pedirAtalho())
                .setNegativeButton(R.string.login_cancelar, null)
                .show();
    }

    private void pedirAtalho() {
        boolean pedido = Atalho.pedir(this);
        String fabricante = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.toLowerCase(java.util.Locale.ROOT);
        boolean xiaomi = fabricante.contains("xiaomi") || fabricante.contains("redmi") || fabricante.contains("poco");
        if (pedido && !xiaomi) {
            Toast.makeText(this, R.string.atalho_pedido, Toast.LENGTH_LONG).show();
            return;
        }
        // Xiaomi/HyperOS drops the request silently unless the app may add home-screen shortcuts
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.atalho_xiaomi_titulo)
                .setMessage(pedido ? R.string.atalho_xiaomi_texto : R.string.atalho_negado_texto)
                .setPositiveButton(R.string.atalho_abrir_permissoes, (d, w) -> {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", getPackageName(), null)));
                    } catch (ActivityNotFoundException e) {
                        Toast.makeText(this, R.string.atalho_negado_texto, Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(R.string.conta_fechar, null)
                .show();
    }

    // JOGAR: direto, sem pedir login (o Kaio Mods não promete conta). Se a
    // preparação em segundo plano ainda não terminou, a tela de carregamento
    // mostra o progresso real e entra sozinha quando ficar pronto.
    private void jogar() {
        maybeLaunchBootstrap(BuildConfig.TARGET_PACKAGE);
    }

    // ---- preparação em segundo plano (tools/Preparacao) ----

    private final Preparacao.Ouvinte ouvintePreparacao = (estado, porcento, etapa) ->
            runOnUiThread(this::atualizarPreparacao);

    private void comecarPreparacao() {
        if (findGame() == null) return;
        Preparacao.iniciarEmSegundoPlano(this, BuildConfig.TARGET_PACKAGE,
                !FusionSettings.getUseUnstrippedLibUnityForGame(this, BuildConfig.TARGET_PACKAGE),
                FusionSettings.getUseIl2Cpp2Mono(this, BuildConfig.TARGET_PACKAGE));
    }

    private void atualizarPreparacao() {
        if (isFinishing() || isDestroyed()) return;
        TextView texto = findViewById(R.id.preparacao_texto);
        android.widget.ProgressBar barra = findViewById(R.id.preparacao_barra);
        View semMods = findViewById(R.id.jogar_sem_mods_button);
        if (texto == null || barra == null) return;
        switch (Preparacao.estado()) {
            case PREPARANDO:
                texto.setVisibility(View.VISIBLE);
                texto.setText(getString(R.string.preparando_mods_format, Preparacao.porcento()));
                barra.setVisibility(View.VISIBLE);
                barra.setProgress(Preparacao.porcento());
                semMods.setVisibility(findGame() != null ? View.VISIBLE : View.GONE);
                break;
            case PRONTA:
                texto.setVisibility(View.VISIBLE);
                texto.setText(R.string.mods_prontos);
                barra.setVisibility(View.GONE);
                semMods.setVisibility(View.GONE);
                break;
            case FALHOU:
                texto.setVisibility(View.VISIBLE);
                texto.setText(R.string.preparacao_falhou);
                barra.setVisibility(View.GONE);
                semMods.setVisibility(findGame() != null ? View.VISIBLE : View.GONE);
                break;
            default:
                texto.setVisibility(View.GONE);
                barra.setVisibility(View.GONE);
                semMods.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onDestroy() {
        Preparacao.pararDeOuvir(ouvintePreparacao);
        super.onDestroy();
    }

    // Enquanto prepara: entrar no Among Us puro agora. Honesto: os mods NÃO
    // entram no meio da partida (sem root não dá pra injetar num jogo já
    // rodando); só fechando o jogo e abrindo pelo Kaio Mods.
    private void jogarSemMods() {
        Intent puro = getPackageManager().getLaunchIntentForPackage(BuildConfig.TARGET_PACKAGE);
        if (puro == null) return;
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setMessage(R.string.jogar_sem_mods_aviso)
                .setPositiveButton(R.string.jogar_sem_mods, (d, w) -> {
                    try { startActivity(puro.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                    catch (Exception e) { Toast.makeText(this, R.string.no_store, Toast.LENGTH_LONG).show(); }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private PackageInfo findGame() {
        try {
            PackageManager pm = getPackageManager();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return pm.getPackageInfo(BuildConfig.TARGET_PACKAGE, PackageManager.PackageInfoFlags.of(0));
            }
            return pm.getPackageInfo(BuildConfig.TARGET_PACKAGE, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private void populateMods(String gameVersion) {
        LinearLayout list = findViewById(R.id.mods_list);
        list.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);

        List<ModsManager.Mod> mods = ModsManager.catalog(this);
        if (mods.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(R.string.mods_empty);
            list.addView(empty);
            return;
        }

        // the ones the person can switch first, then the ones that are part of the app
        List<ModsManager.Mod> ordem = new ArrayList<>();
        for (ModsManager.Mod mod : mods) if (mod.listed && !mod.hidden) ordem.add(mod);
        for (ModsManager.Mod mod : mods) if (mod.listed && mod.hidden) ordem.add(mod);

        for (ModsManager.Mod mod : ordem) {
            View row = inflater.inflate(R.layout.item_mod, list, false);
            ((ImageView) row.findViewById(R.id.mod_icone)).setImageResource(icone(mod.icon));
            ((TextView) row.findViewById(R.id.mod_name)).setText(mod.name);
            // (11/11, ele: "menos texto") who made it and the version are in the details sheet; the row names the author only when
            // the mod is not the app's own
            TextView autor = row.findViewById(R.id.mod_autor);
            autor.setText(autorEVersao(mod, R.string.mod_autor_format));
            boolean doApp = mod.author.isEmpty()
                    || mod.author.equalsIgnoreCase(getString(R.string.autor_do_app))
                    || mod.author.equalsIgnoreCase("CriCri");   // catálogo antigo: não mostra o nome
            autor.setVisibility(doApp ? View.GONE : View.VISIBLE);
            ((TextView) row.findViewById(R.id.mod_description)).setText(mod.description);

            TextView warning = row.findViewById(R.id.mod_warning);
            if (gameVersion != null && !mod.supportsGame(gameVersion)) {
                // short on the row; the version number and what to do about it are in the details sheet
                warning.setText(R.string.mod_nao_conferido_curto);
                warning.setVisibility(View.VISIBLE);
            }

            MaterialSwitch toggle = row.findViewById(R.id.mod_switch);
            if (mod.hidden) {
                toggle.setVisibility(View.GONE);
                row.findViewById(R.id.mod_sempre).setVisibility(View.VISIBLE);
            } else {
                toggle.setChecked(ModsManager.isEnabled(this, mod));
                toggle.setContentDescription(mod.name);
                toggle.setOnCheckedChangeListener((button, checked) -> {
                    ModsManager.setEnabled(this, mod, checked);
                    atualizarResumo(gameVersion != null);
                });
            }
            // the row opens what the mod does; the switch alone turns it on and off
            row.setOnClickListener(v -> abrirDetalhes(mod, gameVersion, toggle));
            list.addView(row);
        }
    }

    // The icons drawn for each mod (res/drawable/ic_mod_*). A switch instead of getIdentifier: the resource
    // shrinker keeps only what the code names.
    static int icone(String chave) {
        switch (chave) {
            case "replay": return R.drawable.ic_mod_replay;
            case "otimizacao": return R.drawable.ic_mod_otimizacao;
            case "conta": return R.drawable.ic_mod_conta;
            case "servidor": return R.drawable.ic_mod_servidor;
            case "menu": return R.drawable.ic_mod_menu;
            default: return R.drawable.ic_mod_padrao;
        }
    }

    private String autorEVersao(ModsManager.Mod mod, int formato) {
        // autor vazio ou do catálogo antigo vira o nome do app: nenhum texto da tela promete outra marca
        String autor = mod.author.isEmpty() || mod.author.equalsIgnoreCase("CriCri")
                ? getString(R.string.app_name) : mod.author;
        return getString(formato, autor, mod.version);
    }

    // The details of one mod, from the bottom of the screen: what it does, where it is in the game, the game
    // version it was checked on and its switch (the same as the row's).
    private void abrirDetalhes(ModsManager.Mod mod, String gameVersion, MaterialSwitch chaveDaLinha) {
        var folha = new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        View v = LayoutInflater.from(this).inflate(R.layout.sheet_mod, null, false);
        ((ImageView) v.findViewById(R.id.sheet_icone)).setImageResource(icone(mod.icon));
        ((TextView) v.findViewById(R.id.sheet_nome)).setText(mod.name);
        ((TextView) v.findViewById(R.id.sheet_autor)).setText(autorEVersao(mod, R.string.sheet_autor_format));
        ((TextView) v.findViewById(R.id.sheet_resumo)).setText(mod.description);

        LinearLayout itens = v.findViewById(R.id.sheet_itens);
        for (String item : mod.details) {
            TextView t = new TextView(this);
            t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
            // hanging indent: the wrapped lines start under the text, not under the bullet
            String linha = getString(R.string.sheet_item_format, item);
            String marca = linha.substring(0, linha.length() - item.length());
            android.text.SpannableString recuado = new android.text.SpannableString(linha);
            recuado.setSpan(new android.text.style.LeadingMarginSpan.Standard(0, Math.round(t.getPaint().measureText(marca))),
                    0, linha.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            t.setText(recuado);
            t.setTextColor(corPrimaria());
            t.setPadding(0, dp(8), 0, 0);
            itens.addView(t);
        }
        v.findViewById(R.id.sheet_titulo_itens).setVisibility(mod.details.isEmpty() ? View.GONE : View.VISIBLE);
        v.findViewById(R.id.sheet_titulo_onde).setVisibility(mod.where.isEmpty() ? View.GONE : View.VISIBLE);
        TextView onde = v.findViewById(R.id.sheet_onde);
        onde.setText(mod.where);
        onde.setVisibility(mod.where.isEmpty() ? View.GONE : View.VISIBLE);

        TextView compat = v.findViewById(R.id.sheet_compat);
        if (gameVersion != null && !mod.supportsGame(gameVersion)) {
            compat.setText(getString(R.string.mod_not_checked_format, gameVersion));
            compat.setTextColor(ContextCompat.getColor(this, R.color.cricri_warning));
        } else if (!mod.gameVersions.isEmpty()) {
            compat.setText(getString(R.string.sheet_compat_format, mod.gameVersions.get(mod.gameVersions.size() - 1)));
        } else {
            compat.setVisibility(View.GONE);
        }

        TextView estado = v.findViewById(R.id.sheet_estado);
        MaterialSwitch chave = v.findViewById(R.id.sheet_chave);
        if (mod.hidden) {
            estado.setText(R.string.sheet_parte_do_app);
            estado.setTextColor(corSecundaria());
            chave.setVisibility(View.GONE);
        } else {
            boolean ligado = ModsManager.isEnabled(this, mod);
            chave.setChecked(ligado);
            chave.setContentDescription(mod.name);
            estado.setText(ligado ? R.string.sheet_ligado : R.string.sheet_desligado);
            chave.setOnCheckedChangeListener((b, marcado) -> {
                estado.setText(marcado ? R.string.sheet_ligado : R.string.sheet_desligado);
                // the row's switch saves it and updates the line above JOGAR
                if (chaveDaLinha.isChecked() != marcado) chaveDaLinha.setChecked(marcado);
            });
            v.findViewById(R.id.sheet_linha_chave).setOnClickListener(x -> chave.toggle());
        }
        folha.setContentView(v);
        folha.show();
        ultimaFolha = folha;
    }

    // for the tests: the details sheet on screen
    android.app.Dialog ultimaFolha;

    private int corPrimaria() {
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.textColorPrimary, tv, true);
        return tv.resourceId != 0 ? ContextCompat.getColor(this, tv.resourceId) : tv.data;
    }

    private int dp(int valor) {
        return Math.round(valor * getResources().getDisplayMetrics().density);
    }

    // GPL-3.0 section 5(d): an interactive program shows its legal notices (copyright, no warranty,
    // the license and how to see it). This is also where the source address lives.
    private void showAbout() {
        String source = BuildConfig.SOURCE_URL.isEmpty() ? getString(R.string.about_source_missing) : BuildConfig.SOURCE_URL;
        // the game's version left the home screen (11/11, "menos texto"); it is here for whoever asks "qual a sua versão?"
        PackageInfo jogo = findGame();
        String versoes = BuildConfig.VERSION_NAME + (jogo != null ? " · Among Us " + jogo.versionName : "");
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.about_title)
                .setMessage(getString(R.string.about_text_format, versoes, source))
                .setPositiveButton(R.string.about_close, null)
                // (11/11, ele: "menos complexidade") two buttons, side by side: with three the dialog stacked them and the last one fell off
                // a normal screen. "Licenças" lists every piece of the app and its license (TERCEIROS.txt) and carries the "Ver licença"
                // button, which opens the GPL text.
                .setNegativeButton(R.string.about_third_party, (d, w) -> showTextAsset(R.string.about_third_party, "legal/TERCEIROS.txt", true))
                .show();
    }

    private void showTextAsset(int titleRes, String asset, boolean comVerLicenca) {
        String text;
        try (InputStream in = getAssets().open(asset)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            int count;
            while ((count = in.read(buffer)) != -1) {
                out.write(buffer, 0, count);
            }
            text = out.toString("UTF-8");
        } catch (Exception e) {
            Log.e(TAG, "Failed to read " + asset, e);
            text = asset;
        }

        TextView view = new TextView(this);
        int pad = Math.round(getResources().getDisplayMetrics().density * 20f);
        view.setPadding(pad, pad / 2, pad, pad / 2);
        view.setTextSize(12f);
        view.setTextIsSelectable(true);
        view.setText(text);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(view);

        var dialogo = new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(titleRes)
                .setView(scroll)
                .setPositiveButton(R.string.about_close, null);
        if (comVerLicenca) {
            dialogo.setNegativeButton(R.string.about_view_license, (d, w) -> showTextAsset(R.string.about_view_license, "legal/LICENSE.txt", false));
        }
        dialogo.show();
    }

    private void openGameStorePage() {
        Uri market = Uri.parse("market://details?id=" + BuildConfig.TARGET_PACKAGE);
        Uri web = Uri.parse("https://play.google.com/store/apps/details?id=" + BuildConfig.TARGET_PACKAGE);
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, market));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, web));
            } catch (Exception inner) {
                Toast.makeText(this, R.string.no_store, Toast.LENGTH_LONG).show();
            }
        }
    }

    private void launchBootstrap(String packageName) {
        if (requestMetadataIfNeeded(packageName)) {
            return;
        }

        Intent intent = new Intent(this, BootstrapActivity.class);
        intent.putExtra(BootstrapActivity.EXTRA_TARGET_PACKAGE, packageName);
        intent.putExtra(BootstrapActivity.EXTRA_USE_ORIGINAL_LIBUNITY,
                !FusionSettings.getUseUnstrippedLibUnityForGame(this, packageName));
        intent.putExtra(BootstrapActivity.EXTRA_USE_IL2CPP2MONO,
                FusionSettings.getUseIl2Cpp2Mono(this, packageName));

        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(intent);
        //noinspection deprecation
        overridePendingTransition(0, 0);
        finish();
        //noinspection deprecation
        overridePendingTransition(0, 0);
    }

    private final ActivityResultLauncher<String[]> requestPermissionsLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), isGrantedMap -> {
                for (Map.Entry<String, Boolean> entry : isGrantedMap.entrySet()) {
                    String permission = entry.getKey();
                    boolean isGranted = entry.getValue();

                    if (isGranted) {
                        Log.i(TAG, "Got permission: " +permission);
                    } else {
                        Log.e(TAG, "Permission denied: " +permission);
                    }
                }

                String packageName = pendingLaunchPackage;
                pendingLaunchPackage = null;
                if (packageName != null) {
                    launchBootstrap(packageName);
                }
            });

    private void maybeLaunchBootstrap(String packageName) {
        if (requestMetadataIfNeeded(packageName)) {
            return;
        }

        try {
            var packageInfo = getPackageManager().getPackageInfo(packageName, PackageManager.GET_PERMISSIONS);
            var perms = packageInfo.requestedPermissions;
            // Fusion Core asked for ALL the game's permissions on every launch, 1.2 s of a system screen
            // each time on the CriCri's phone (08/11), and most can never be granted to this app (ads, billing, ad
            // id): only the ones this app declares can be. Each is asked once; Android keeps the answer.
            var mine = getPackageManager().getPackageInfo(getPackageName(), PackageManager.GET_PERMISSIONS).requestedPermissions;
            java.util.Set<String> declared = new java.util.HashSet<>();
            if (mine != null) java.util.Collections.addAll(declared, mine);
            var asked = getSharedPreferences("kaio_permissoes", MODE_PRIVATE);
            if (perms != null) {
                ArrayList<String> newPerms = new ArrayList<>();
                for (var p : perms) {
                    if (!declared.contains(p) || asked.getBoolean(p, false)) continue;
                    if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) {
                        newPerms.add(p);
                    }
                }

                if (!newPerms.isEmpty()) {
                    var edit = asked.edit();
                    for (var p : newPerms) edit.putBoolean(p, true);
                    edit.apply();
                    pendingLaunchPackage = packageName;
                    requestPermissionsLauncher.launch(newPerms.toArray(new String[0]));
                    return;
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failure getting package info for " + packageName, e);
        }

        launchBootstrap(packageName);
    }

    private final ActivityResultLauncher<String[]> pickMetadataLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                String packageName = pendingMetadataPackage;
                pendingMetadataPackage = null;
                if (uri == null || packageName == null) {
                    return;
                }

                new Thread(() -> {
                    boolean installed;
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        installed = in != null && GlobalMetadata.installOverride(in, packageName);
                    } catch (Exception e) {
                        Log.e(TAG, "Failed to install metadata override for " + packageName, e);
                        installed = false;
                    }

                    boolean success = installed;
                    runOnUiThread(() -> {
                        if (success) {
                            maybeLaunchBootstrap(packageName);
                        } else {
                            Toast.makeText(this, getString(R.string.selector_metadata_invalid), Toast.LENGTH_LONG).show();
                        }
                    });
                }).start();
            });

    private boolean requestMetadataIfNeeded(String packageName) {
        if (FusionSettings.getUseIl2Cpp2Mono(this, packageName)) {
            return false;
        }
        if (GlobalMetadata.hasValidOverride(packageName)) {
            return false;
        }
        try {
            if (!GlobalMetadata.isEncrypted(getPackageManager().getApplicationInfo(packageName, 0))) {
                return false;
            }
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.selector_metadata_title)
                .setMessage(getString(R.string.selector_metadata_message))
                .setPositiveButton(R.string.selector_metadata_select, (dialog, which) -> {
                    pendingMetadataPackage = packageName;
                    pickMetadataLauncher.launch(new String[]{"*/*"});
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        return true;
    }
}
