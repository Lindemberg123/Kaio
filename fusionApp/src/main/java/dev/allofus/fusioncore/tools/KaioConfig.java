package dev.allofus.fusioncore.tools;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Kaio Mods: o que a pessoa escolhe no launcher (otimização e servidores) e a entrega disso pro mod
 * dentro do jogo.
 *
 * As escolhas moram em SharedPreferences (telas OtimizacaoActivity e ServidoresActivity). A cada
 * JOGAR, {@link #escrever} grava BepInEx/config/kaio-mods.json, que é o contrato com o mod:
 * <pre>
 * {
 *   "fpsLimite": 60,              // 60, 90, 120 ou 0 = sem limite
 *   "mostrarFps": false,
 *   "escalaResolucao": 1.0,       // fracao: 1.0, 0.85, 0.7 ou 0.5 (a tela guarda por cento)
 *   "qualidade": "original",      // "original", "baixa", "media" ou "alta" (sem acento)
 *   "menuKaio": true,
 *   "notasLimparNoLobby": true,
 *   "servidorAtivo": null,        // ou {"nome","host","porta","https","usarAoAbrir"}
 *   "modsAtivos": ["Nome do mod", "MinhaDll.dll"]
 * }
 * </pre>
 * Quem aplica FPS/resolução/qualidade/servidor é o mod dentro do jogo; o launcher só guarda a
 * escolha e escreve o arquivo (e pede a taxa da tela, em Otimizacoes.pedirTaxaDaTela).
 */
public final class KaioConfig {
    private static final String TAG = "KaioMods";
    public static final String ARQUIVO = "kaio-mods.json";

    public static final String PREFS_OTIMIZACAO = "kaio_otimizacao";
    public static final String PREFS_SERVIDORES = "kaio_servidores";

    // Otimização: valores aceitos (a tela oferece só estes; a leitura cai no padrão se vier outra coisa).
    public static final int FPS_SEM_LIMITE = 0;
    public static final int[] FPS_OPCOES = {60, 90, 120, FPS_SEM_LIMITE};
    public static final int[] ESCALA_OPCOES = {100, 85, 70, 50};
    public static final String[] QUALIDADE_OPCOES = {"original", "baixa", "media", "alta"};

    private KaioConfig() {}

    // ---- otimização ----

    private static SharedPreferences prefsOtimizacao(Context context) {
        return context.getSharedPreferences(PREFS_OTIMIZACAO, Context.MODE_PRIVATE);
    }

    /** 60, 90, 120 ou 0 (sem limite). Padrão: 60. */
    public static int fpsLimite(Context context) {
        int fps = prefsOtimizacao(context).getInt("fpsLimite", 60);
        for (int opcao : FPS_OPCOES) if (fps == opcao) return fps;
        return 60;
    }

    public static void setFpsLimite(Context context, int fps) {
        prefsOtimizacao(context).edit().putInt("fpsLimite", fps).apply();
    }

    public static boolean mostrarFps(Context context) {
        return prefsOtimizacao(context).getBoolean("mostrarFps", false);
    }

    public static void setMostrarFps(Context context, boolean mostrar) {
        prefsOtimizacao(context).edit().putBoolean("mostrarFps", mostrar).apply();
    }

    /** Por cento: 100, 85, 70 ou 50. Padrão: 100. */
    public static int escalaResolucao(Context context) {
        int escala = prefsOtimizacao(context).getInt("escalaResolucao", 100);
        for (int opcao : ESCALA_OPCOES) if (escala == opcao) return escala;
        return 100;
    }

    public static void setEscalaResolucao(Context context, int escala) {
        prefsOtimizacao(context).edit().putInt("escalaResolucao", escala).apply();
    }

    /** "original", "baixa", "media" ou "alta". Padrão: "original". */
    public static String qualidade(Context context) {
        String qualidade = prefsOtimizacao(context).getString("qualidade", "original");
        for (String opcao : QUALIDADE_OPCOES) if (opcao.equals(qualidade)) return qualidade;
        return "original";
    }

    public static void setQualidade(Context context, String qualidade) {
        prefsOtimizacao(context).edit().putString("qualidade", qualidade).apply();
    }

    public static boolean menuKaio(Context context) {
        return prefsOtimizacao(context).getBoolean("menuKaio", true);
    }

    public static void setMenuKaio(Context context, boolean ligado) {
        prefsOtimizacao(context).edit().putBoolean("menuKaio", ligado).apply();
    }

    public static boolean notasLimparNoLobby(Context context) {
        return prefsOtimizacao(context).getBoolean("notasLimparNoLobby", true);
    }

    public static void setNotasLimparNoLobby(Context context, boolean limpar) {
        prefsOtimizacao(context).edit().putBoolean("notasLimparNoLobby", limpar).apply();
    }

    // ---- servidores/regiões ----

    /** Uma região cadastrada pela pessoa. Nenhum servidor de terceiros vem pré-cadastrado. */
    public static final class Servidor {
        public final String nome;
        public final String host;
        public final int porta;
        public final boolean https;
        public final boolean usarAoAbrir;

        public Servidor(String nome, String host, int porta, boolean https, boolean usarAoAbrir) {
            this.nome = nome;
            this.host = host;
            this.porta = porta;
            this.https = https;
            this.usarAoAbrir = usarAoAbrir;
        }

        JSONObject paraJson() throws JSONException {
            JSONObject json = new JSONObject();
            json.put("nome", nome);
            json.put("host", host);
            json.put("porta", porta);
            json.put("https", https);
            json.put("usarAoAbrir", usarAoAbrir);
            return json;
        }

        static Servidor deJson(JSONObject json) {
            if (json == null) return null;
            String nome = json.optString("nome", "").trim();
            String host = json.optString("host", "").trim();
            int porta = json.optInt("porta", 0);
            if (validar(nome, host, porta) != null) return null;
            return new Servidor(nome, host, porta,
                    json.optBoolean("https", false), json.optBoolean("usarAoAbrir", false));
        }

        /** "host:porta", do jeito que a tela mostra. */
        public String endereco() {
            return host + ":" + porta;
        }
    }

    /**
     * null se serve; senão a frase do problema, pronta pra mostrar. Host é nome ou IP, sem esquema
     * (nada de "https://"), sem espaços e sem caminho; porta de 1 a 65535.
     */
    public static String validar(String nome, String host, int porta) {
        if (nome == null || nome.trim().isEmpty()) return "Dê um nome pra região (ex.: Meu servidor).";
        if (nome.trim().length() > 40) return "O nome da região é muito longo (máximo 40 letras).";
        if (host == null || host.trim().isEmpty()) return "Escreva o host ou IP do servidor (ex.: 192.168.0.10 ou servidor.exemplo.com).";
        String h = host.trim();
        if (h.contains("://")) return "O host vai sem https:// ou http:// na frente — isso é a chave HTTPS aqui embaixo.";
        for (int i = 0; i < h.length(); i++) {
            char c = h.charAt(i);
            if (Character.isWhitespace(c)) return "O host não pode ter espaços.";
            if (c == '/' || c == '\\' || c == '@' || c == '?' || c == '#') {
                return "O host é só o nome ou IP, sem caminho (nada de / no meio).";
            }
        }
        if (h.length() > 253) return "Esse host é longo demais.";
        // "192.168.0.10:22023" colado: a porta tem campo próprio (IPv6, com vários ":", passa)
        if (h.indexOf(':') >= 0 && h.indexOf(':') == h.lastIndexOf(':')) {
            return "O host vai sem a porta — a porta tem o campo dela aqui embaixo.";
        }
        if (porta < 1 || porta > 65535) return "A porta tem que ser um número de 1 a 65535.";
        return null;
    }

    /** A porta escrita na tela: null se não é um número de 1 a 65535. */
    public static Integer portaDe(String texto) {
        if (texto == null) return null;
        try {
            int porta = Integer.parseInt(texto.trim());
            return porta >= 1 && porta <= 65535 ? porta : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static SharedPreferences prefsServidores(Context context) {
        return context.getSharedPreferences(PREFS_SERVIDORES, Context.MODE_PRIVATE);
    }

    public static List<Servidor> servidores(Context context) {
        List<Servidor> lista = new ArrayList<>();
        String guardado = prefsServidores(context).getString("lista", "[]");
        try {
            JSONArray array = new JSONArray(guardado == null ? "[]" : guardado);
            for (int i = 0; i < array.length(); i++) {
                Servidor servidor = Servidor.deJson(array.optJSONObject(i));
                if (servidor != null) lista.add(servidor);
            }
        } catch (JSONException e) {
            Log.w(TAG, "lista de servidores ilegível, começando vazia: " + e.getMessage());
        }
        return lista;
    }

    private static void guardarServidores(Context context, List<Servidor> lista, int ativo) {
        JSONArray array = new JSONArray();
        try {
            for (Servidor servidor : lista) array.put(servidor.paraJson());
        } catch (JSONException e) {
            Log.w(TAG, "não guardei os servidores: " + e.getMessage());
            return;
        }
        prefsServidores(context).edit()
                .putString("lista", array.toString())
                .putInt("ativo", ativo)
                .apply();
    }

    /** Índice do servidor ativo na lista, ou -1 = servidores oficiais do jogo. */
    public static int indiceAtivo(Context context) {
        int ativo = prefsServidores(context).getInt("ativo", -1);
        return ativo >= 0 && ativo < servidores(context).size() ? ativo : -1;
    }

    /** O servidor ativo, ou null = oficiais. */
    public static Servidor servidorAtivo(Context context) {
        int ativo = indiceAtivo(context);
        return ativo < 0 ? null : servidores(context).get(ativo);
    }

    /** Escolhe o ativo (-1 = oficiais). */
    public static void setServidorAtivo(Context context, int indice) {
        List<Servidor> lista = servidores(context);
        guardarServidores(context, lista, indice >= 0 && indice < lista.size() ? indice : -1);
    }

    /** Cadastra (indice < 0) ou edita o servidor do índice. O ativo continua sendo o mesmo servidor. */
    public static void salvarServidor(Context context, int indice, Servidor servidor) {
        List<Servidor> lista = servidores(context);
        int ativo = indiceAtivo(context);
        if (indice >= 0 && indice < lista.size()) {
            lista.set(indice, servidor);
        } else {
            lista.add(servidor);
        }
        guardarServidores(context, lista, ativo);
    }

    /** Exclui o servidor do índice; se ele era o ativo, volta pros oficiais. */
    public static void excluirServidor(Context context, int indice) {
        List<Servidor> lista = servidores(context);
        if (indice < 0 || indice >= lista.size()) return;
        int ativo = indiceAtivo(context);
        lista.remove(indice);
        if (ativo == indice) ativo = -1;
        else if (ativo > indice) ativo--;
        guardarServidores(context, lista, ativo);
    }

    // ---- o arquivo pro mod ----

    /**
     * Escreve bepInExDir/config/kaio-mods.json (cria a pasta config se precisar).
     * modsAtivos: nomes dos mods embutidos ativados e instalados + nomes dos arquivos .dll do
     * usuário ativados e copiados pra plugins (quem chama é o ModsManager.install).
     */
    public static void escrever(Context context, File bepInExDir, List<String> modsAtivos) {
        try {
            JSONObject json = new JSONObject();
            json.put("fpsLimite", fpsLimite(context));
            json.put("mostrarFps", mostrarFps(context));
            json.put("escalaResolucao", escalaResolucao(context) / 100.0);
            json.put("qualidade", qualidade(context));
            json.put("menuKaio", menuKaio(context));
            json.put("notasLimparNoLobby", notasLimparNoLobby(context));
            Servidor ativo = servidorAtivo(context);
            json.put("servidorAtivo", ativo == null ? JSONObject.NULL : ativo.paraJson());
            JSONArray mods = new JSONArray();
            if (modsAtivos != null) {
                for (String nome : modsAtivos) {
                    if (nome != null && !nome.isEmpty()) mods.put(nome);
                }
            }
            json.put("modsAtivos", mods);

            File configDir = new File(bepInExDir, "config");
            if (!configDir.isDirectory() && !configDir.mkdirs()) {
                Log.e(TAG, "não criei " + configDir.getAbsolutePath() + "; kaio-mods.json não foi escrito");
                return;
            }
            File destino = new File(configDir, ARQUIVO);
            File temporario = new File(configDir, ARQUIVO + ".tmp");
            try (OutputStream out = new FileOutputStream(temporario, false)) {
                out.write(json.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            if (destino.exists() && !destino.delete()) {
                throw new IOException("não substituí " + destino.getAbsolutePath());
            }
            if (!temporario.renameTo(destino)) {
                throw new IOException("não movi " + temporario.getAbsolutePath());
            }
            Log.i(TAG, ARQUIVO + " escrito em " + destino.getAbsolutePath());
        } catch (IOException | JSONException e) {
            // sem o arquivo o mod usa os padrões dele; o jogo abre do mesmo jeito
            Log.e(TAG, "não escrevi o " + ARQUIVO, e);
        }
    }
}
