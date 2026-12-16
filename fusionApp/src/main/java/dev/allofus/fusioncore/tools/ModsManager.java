package dev.allofus.fusioncore.tools;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

// Kaio Mods: os mods embutidos vêm dentro do APK (assets/mods) e nunca são baixados — não há
// catálogo remoto nem site. Além deles, a pessoa pode importar as próprias DLLs (MeusMods), que
// são copiadas pra plugins aqui, no JOGAR, e entram no conjunto verificado da Integridade.
public final class ModsManager {
    private static final String TAG = "KaioMods";
    private static final String PREFS_NAME = "kaio_mods";
    private static final String CATALOG_ASSET = "mods/mods.json";
    private static final String MODS_ASSET_DIR = "mods/";

    private ModsManager() {
    }

    public static final class Mod {
        public final String id;
        public final String name;
        public final String version;
        public final String file;
        public final String sha256;
        public final String description;
        public final boolean enabledByDefault;
        // Part of the app itself (e.g. the in-game options, the login): always installed and on, no switch.
        public final boolean hidden;
        // Shown in the list (with "Sempre ligado" when hidden): every mod by default.
        public final boolean listed;
        public final String author;
        // Key of the mod's icon drawn for the app (SelectorActivity.icone), "" = the generic one
        public final String icon;
        // The details sheet: what it does (one line each) and where it is in the game
        public final List<String> details;
        public final String where;
        public final List<String> gameVersions;
        // Legado do catálogo remoto (removido): sempre false no Kaio Mods, mantido só pra não
        // quebrar quem ainda lê o campo. Nenhum mod é baixado.
        public final boolean remoto;
        public final String url;

        Mod(JSONObject json) throws JSONException {
            this(json, false);
        }

        Mod(JSONObject json, boolean remoto) throws JSONException {
            this.remoto = remoto;
            url = json.optString("url", "");
            id = json.getString("id");
            name = json.getString("name");
            version = json.getString("version");
            file = json.getString("file");
            sha256 = json.getString("sha256").toLowerCase(Locale.ROOT);
            description = json.optString("description", "");
            enabledByDefault = json.optBoolean("enabledByDefault", true);
            hidden = json.optBoolean("hidden", false);
            listed = json.optBoolean("listed", !hidden);
            author = json.optString("author", "");
            icon = json.optString("icon", "");
            where = json.optString("where", "");
            List<String> itens = new ArrayList<>();
            JSONArray detalhes = json.optJSONArray("details");
            if (detalhes != null) {
                for (int i = 0; i < detalhes.length(); i++) {
                    itens.add(detalhes.getString(i));
                }
            }
            details = Collections.unmodifiableList(itens);
            List<String> versions = new ArrayList<>();
            JSONArray array = json.optJSONArray("gameVersions");
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    versions.add(array.getString(i));
                }
            }
            gameVersions = Collections.unmodifiableList(versions);
        }

        // An empty list means the mod does not depend on the game version.
        public boolean supportsGame(String gameVersion) {
            if (gameVersions.isEmpty()) {
                return true;
            }
            if (gameVersion == null) {
                return false;
            }
            for (String supported : gameVersions) {
                if (gameVersion.contains(supported)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** Os mods embutidos, só os de dentro do APK (assets/mods/mods.json). Sem catálogo remoto. */
    public static List<Mod> catalog(Context context) {
        return packaged(context);
    }

    /** Sem catálogo remoto, nenhum mod é "retirado" pelo site: lista sempre vazia. */
    static List<String> retiredFiles(Context context) {
        return new ArrayList<>();
    }

    /** DLLs this app shipped before and no longer ships ("removidos" in assets/mods/mods.json): plain file names only. */
    static List<String> removedFiles(Context context) {
        List<String> files = new ArrayList<>();
        try (InputStream in = context.getAssets().open(CATALOG_ASSET)) {
            JSONArray array = new JSONObject(new String(readAll(in), StandardCharsets.UTF_8)).optJSONArray("removidos");
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    String file = array.optString(i, "");
                    if (file.endsWith(".dll") && !file.contains("/") && !file.contains("\\")) files.add(file);
                }
            }
        } catch (IOException | JSONException e) {
            Log.e(TAG, "Failed to read the removed mods list", e);
        }
        return files;
    }

    static List<Mod> packaged(Context context) {
        List<Mod> mods = new ArrayList<>();
        try (InputStream in = context.getAssets().open(CATALOG_ASSET)) {
            JSONArray array = new JSONObject(new String(readAll(in), StandardCharsets.UTF_8)).getJSONArray("mods");
            for (int i = 0; i < array.length(); i++) {
                mods.add(new Mod(array.getJSONObject(i)));
            }
        } catch (IOException | JSONException e) {
            Log.e(TAG, "Failed to read the mod catalog", e);
        }
        return mods;
    }


    public static boolean isEnabled(Context context, Mod mod) {
        if (mod.hidden) {
            return true;
        }
        return prefs(context).getBoolean(mod.id + ":enabled", mod.enabledByDefault);
    }

    public static void setEnabled(Context context, Mod mod, boolean enabled) {
        prefs(context).edit().putBoolean(mod.id + ":enabled", enabled).apply();
    }

    // Põe em BepInEx/plugins os mods embutidos ativados e as DLLs do usuário ativadas (MeusMods),
    // e tira os desativados. Uma DLL embutida cujo sha256 não bate com o catálogo nunca é instalada.
    // Devolve os arquivos verificados na pasta: nada além deles pode ficar lá (Integridade) — é
    // assim que DLL desativada/excluída sai de plugins. Também escreve o kaio-mods.json (KaioConfig).
    public static Set<String> install(Context context, File bepInExDir) {
        Set<String> verificados = new HashSet<>();
        File plugins = new File(bepInExDir, "plugins");
        if (!plugins.isDirectory() && !plugins.mkdirs()) {
            Log.e(TAG, "Failed to create " + plugins.getAbsolutePath());
            return verificados;
        }

        List<Mod> mods = catalog(context);
        // pro kaio-mods.json: nomes dos embutidos ativados e instalados + arquivos .dll do usuário
        List<String> modsAtivos = new ArrayList<>();
        // a mod this app shipped before and no longer ships (the Menu, 08/11): out of the plugins folder too
        for (String file : removedFiles(context)) {
            boolean voltou = false;
            for (Mod mod : mods) if (mod.file.equalsIgnoreCase(file)) { voltou = true; break; }
            if (voltou) continue;
            File target = new File(plugins, file);
            if (target.isFile() && target.delete()) Log.i(TAG, "Removed " + file + " (o app nao traz mais esse mod)");
        }

        for (Mod mod : mods) {
            File target = new File(plugins, mod.file);
            if (!isEnabled(context, mod)) {
                if (target.isFile() && !target.delete()) {
                    Log.w(TAG, "Failed to remove disabled mod " + target.getAbsolutePath());
                } else {
                    Log.i(TAG, mod.name + " is disabled");
                }
                continue;
            }

            try {
                // (11/11) o que já está na pasta com o sha256 do catálogo está instalado e conferido: não precisa abrir o do APK de novo
                if (target.isFile() && sha256(target).equals(mod.sha256)) {
                    Log.i(TAG, mod.name + " " + mod.version + " already installed");
                    verificados.add(mod.file);
                    modsAtivos.add(mod.name);
                    continue;
                }
                // só de dentro do APK: nenhum mod é baixado
                byte[] packaged;
                try (InputStream in = context.getAssets().open(MODS_ASSET_DIR + mod.file)) {
                    packaged = readAll(in);
                }
                String packagedHash = sha256(packaged);
                if (!packagedHash.equals(mod.sha256)) {
                    Log.e(TAG, "Refusing to install " + mod.file + ": sha256 " + packagedHash
                            + " does not match the catalog (" + mod.sha256 + ")");
                    continue;
                }

                File temp = new File(plugins, mod.file + ".tmp");
                try (OutputStream out = new FileOutputStream(temp, false)) {
                    out.write(packaged);
                }
                if (target.exists() && !target.delete()) {
                    throw new IOException("Failed to replace " + target.getAbsolutePath());
                }
                if (!temp.renameTo(target)) {
                    throw new IOException("Failed to move " + temp.getAbsolutePath());
                }
                Log.i(TAG, "Installed " + mod.name + " " + mod.version + " to " + target.getAbsolutePath());
                verificados.add(mod.file);
                modsAtivos.add(mod.name);
            } catch (IOException e) {
                Log.e(TAG, "Failed to install " + mod.name, e);
            }
        }

        instalarDllsDoUsuario(context, plugins, mods, verificados, modsAtivos);
        KaioConfig.escrever(context, bepInExDir, modsAtivos);
        return verificados;
    }

    /**
     * As DLLs importadas pela pessoa (MeusMods): as ativadas são copiadas pra plugins e entram no
     * conjunto verificado (senão a Integridade apagaria); as desativadas saem de plugins. Excluída
     * nem aparece aqui — sai porque não está no conjunto verificado.
     * Colisão de nome com um mod embutido: o embutido vence e a DLL do usuário é ignorada (a tela
     * "Meus mods" avisa). Ignorar sem apagar: o arquivo em plugins com esse nome é o embutido.
     */
    private static void instalarDllsDoUsuario(Context context, File plugins, List<Mod> embutidos,
                                              Set<String> verificados, List<String> modsAtivos) {
        Set<String> nomesEmbutidos = new HashSet<>();
        for (Mod mod : embutidos) nomesEmbutidos.add(mod.file.toLowerCase(Locale.ROOT));

        for (File dll : MeusMods.listar(context)) {
            String nome = dll.getName();
            if (nomesEmbutidos.contains(nome.toLowerCase(Locale.ROOT))) {
                Log.w(TAG, "DLL do usuário ignorada (mesmo nome de mod embutido, o embutido vence): " + nome);
                continue;
            }
            File target = new File(plugins, nome);
            if (!MeusMods.isAtivo(context, nome)) {
                if (target.isFile() && target.delete()) {
                    Log.i(TAG, "DLL do usuário desativada, fora de plugins: " + nome);
                }
                continue;
            }
            if (!MeusMods.formatoOk(dll)) {
                Log.w(TAG, "DLL do usuário fora do formato (MZ/tamanho), não instalada: " + nome);
                if (target.isFile()) {
                    //noinspection ResultOfMethodCallIgnored
                    target.delete();
                }
                continue;
            }
            try {
                if (target.isFile() && target.length() == dll.length()
                        && sha256(target).equals(sha256(dll))) {
                    Log.i(TAG, "DLL do usuário já instalada: " + nome);
                } else {
                    File temp = new File(plugins, nome + ".tmp");
                    try (InputStream in = new FileInputStream(dll);
                         OutputStream out = new FileOutputStream(temp, false)) {
                        byte[] buffer = new byte[64 * 1024];
                        int count;
                        while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                    }
                    if (target.exists() && !target.delete()) {
                        throw new IOException("Failed to replace " + target.getAbsolutePath());
                    }
                    if (!temp.renameTo(target)) {
                        throw new IOException("Failed to move " + temp.getAbsolutePath());
                    }
                    Log.i(TAG, "DLL do usuário instalada: " + nome);
                }
                verificados.add(nome);
                modsAtivos.add(nome);
            } catch (IOException e) {
                Log.e(TAG, "Failed to install user DLL " + nome, e);
            }
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static String sha256(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            return sha256(readAll(in));
        }
    }

    private static String sha256(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format(Locale.ROOT, "%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[64 * 1024];
        int count;
        while ((count = in.read(buffer)) != -1) {
            out.write(buffer, 0, count);
        }
        return out.toByteArray();
    }
}
