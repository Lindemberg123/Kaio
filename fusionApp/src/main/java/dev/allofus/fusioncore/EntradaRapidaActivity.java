package dev.allofus.fusioncore;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;


import dev.allofus.fusioncore.hooks.GameRuntime;

/**
 * Kaio Mods: o atalho "Jogar com mods" (e o link kaiomods://jogar). Um toque abre o Among Us
 * com os mods, sem pedir login:
 *  - jogo já aberto: só traz ele de volta (nunca abre um segundo);
 *  - sem o jogo instalado: abre a tela inicial (que oferece instalar);
 *  - senão: direto pro jogo, pelo fluxo da tela inicial (permissões, metadados).
 */
public class EntradaRapidaActivity extends AppCompatActivity {
    private static final String PREFS = "kaio_entrada_rapida";
    private static final String JOGAR_DEPOIS_DO_LOGIN = "jogar_depois_do_login";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (GameRuntime.jogoAberto()) {
            voltarProApp();
            return;
        }
        abrirInicio(amongUsInstalado());
    }

    // The home screen, optionally told to press PLAY by itself.
    private void abrirInicio(boolean jogar) {
        Intent inicio = new Intent(this, SelectorActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (jogar) inicio.putExtra(SelectorActivity.EXTRA_JOGAR_AGORA, true);
        startActivity(inicio);
        finish();
    }

    private void voltarProApp() {
        Intent abrir = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (abrir != null) startActivity(abrir.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

    private boolean amongUsInstalado() {
        try {
            getPackageManager().getPackageInfo(BuildConfig.TARGET_PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static void marcarJogarDepoisDoLogin(Context context, boolean valor) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(JOGAR_DEPOIS_DO_LOGIN, valor)
                .putLong("quando", System.currentTimeMillis()).apply();
    }

    // True once, and only within 15 minutes of asking (an abandoned login must not start the game hours later).
    static boolean consumirJogarDepoisDoLogin(Context context) {
        var prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean marcado = prefs.getBoolean(JOGAR_DEPOIS_DO_LOGIN, false)
                && System.currentTimeMillis() - prefs.getLong("quando", 0) < 15 * 60 * 1000L;
        prefs.edit().putBoolean(JOGAR_DEPOIS_DO_LOGIN, false).apply();
        return marcado;
    }
}
