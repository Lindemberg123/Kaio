package dev.allofus.fusioncore.tools;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Kaio Mods: as DLLs que a própria pessoa importa ("Meus mods").
 *
 * Nada é baixado automaticamente: a pessoa escolhe o arquivo no seletor do Android e ele é copiado
 * pra pasta do app (getExternalFilesDir(null)/meus-mods/). A cada JOGAR, o ModsManager copia as
 * ativadas pra BepInEx/plugins e as inclui no conjunto verificado (senão a Integridade apagaria).
 * Desativada ou excluída, a DLL sai de plugins na próxima abertura (a Integridade limpa o que não
 * estiver no conjunto verificado).
 *
 * DLL é código que roda dentro do jogo, com o acesso do jogo. A conferência aqui é só de formato
 * (extensão .dll, cabeçalho MZ de executável Windows/.NET, no máximo 50 MB) — ela NÃO diz se a DLL
 * é segura nem se é um mod de Among Us. Quem decide em quem confiar é a pessoa, e a tela avisa.
 */
public final class MeusMods {
    private static final String TAG = "KaioMods";
    public static final String PASTA = "meus-mods";
    public static final long TAMANHO_MAXIMO = 50L * 1024 * 1024;
    private static final String PREFS = "kaio_meus_mods";

    private MeusMods() {}

    /** Onde as DLLs importadas moram: Android/data/br.com.kaio.mods/files/meus-mods/. */
    public static File pasta(Context context) {
        File base = context.getExternalFilesDir(null);
        if (base == null) base = context.getFilesDir();
        return new File(base, PASTA);
    }

    /** As DLLs importadas, em ordem de nome. */
    public static List<File> listar(Context context) {
        List<File> dlls = new ArrayList<>();
        File[] arquivos = pasta(context).listFiles();
        if (arquivos != null) {
            for (File arquivo : arquivos) {
                if (arquivo.isFile() && ehDll(arquivo.getName())) dlls.add(arquivo);
            }
        }
        Collections.sort(dlls, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return dlls;
    }

    public static boolean ehDll(String nome) {
        return nome != null && nome.toLowerCase(Locale.ROOT).endsWith(".dll");
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Importada já entra ativada (foi a pessoa que escolheu o arquivo); ela desliga na tela. */
    public static boolean isAtivo(Context context, String nomeDoArquivo) {
        return prefs(context).getBoolean("ativo:" + nomeDoArquivo, true);
    }

    public static void setAtivo(Context context, String nomeDoArquivo, boolean ativo) {
        prefs(context).edit().putBoolean("ativo:" + nomeDoArquivo, ativo).apply();
    }

    /** Apaga a DLL importada e a escolha dela. Sai de plugins na próxima abertura do jogo. */
    public static boolean excluir(Context context, File dll) {
        prefs(context).edit().remove("ativo:" + dll.getName()).apply();
        boolean apagou = !dll.exists() || dll.delete();
        if (!apagou) Log.w(TAG, "não apaguei " + dll.getAbsolutePath());
        return apagou;
    }

    /**
     * O nome que o arquivo vai ter na pasta: só o nome (sem caminho), com letras seguras e ".dll"
     * no fim. null se não dá pra usar (sem nome, ou não termina em .dll).
     */
    public static String nomeSeguro(String nomeOriginal) {
        if (nomeOriginal == null) return null;
        String nome = nomeOriginal.replace('\\', '/');
        int barra = nome.lastIndexOf('/');
        if (barra >= 0) nome = nome.substring(barra + 1);
        nome = nome.trim();
        if (!ehDll(nome)) return null;
        String base = nome.substring(0, nome.length() - 4).trim();
        StringBuilder limpo = new StringBuilder();
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            boolean seguro = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '-' || c == '_' || c == ' ';
            limpo.append(seguro ? c : '_');
        }
        String resultado = limpo.toString().trim();
        // ".dll" sozinho, "..dll" e afins não são nome de mod
        while (resultado.startsWith(".")) resultado = resultado.substring(1).trim();
        if (resultado.isEmpty()) return null;
        if (resultado.length() > 76) resultado = resultado.substring(0, 76).trim();
        return resultado + ".dll";
    }

    /** O nome que o seletor de arquivos mostra (ou o último pedaço do endereço). */
    public static String nomeDoUri(Context context, Uri uri) {
        try (Cursor cursor = context.getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int coluna = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (coluna >= 0) {
                    String nome = cursor.getString(coluna);
                    if (nome != null && !nome.isEmpty()) return nome;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "não li o nome do arquivo escolhido: " + e.getClass().getSimpleName());
        }
        String caminho = uri.getLastPathSegment();
        return caminho == null ? "" : caminho;
    }

    /** Um problema na importação, com a frase pronta pra mostrar. */
    public static final class Problema extends Exception {
        public Problema(String mensagem) {
            super(mensagem);
        }
    }

    /**
     * Copia a DLL escolhida pra pasta meus-mods, conferindo extensão, tamanho e cabeçalho MZ.
     * Se já existir uma com o mesmo nome, ela é substituída (a tela pergunta antes).
     * Chamar fora da linha da tela: são até 50 MB de cópia.
     */
    public static File importar(Context context, Uri uri) throws Problema {
        String nome = nomeSeguro(nomeDoUri(context, uri));
        if (nome == null) {
            throw new Problema("Isso não é um arquivo .dll. Escolha a DLL do mod (o nome tem que terminar em .dll).");
        }
        File pasta = pasta(context);
        if (!pasta.isDirectory() && !pasta.mkdirs()) {
            throw new Problema("Não consegui criar a pasta dos seus mods neste aparelho.");
        }
        File destino = new File(pasta, nome);
        File temporario = new File(pasta, nome + ".tmp");
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Problema("Não consegui abrir esse arquivo. Tente escolher de novo.");
            // MZ: a assinatura de executável/DLL do Windows (.NET inclusive), conferida antes de copiar
            int primeiroByte = in.read();
            int segundoByte = primeiroByte == -1 ? -1 : in.read();
            if (primeiroByte != 'M' || segundoByte != 'Z') {
                throw new Problema("Esse arquivo não parece uma DLL de verdade (falta o cabeçalho MZ). Nada foi importado.");
            }
            long total = 2;
            byte[] buffer = new byte[64 * 1024];
            try (OutputStream out = new FileOutputStream(temporario, false)) {
                out.write(primeiroByte);
                out.write(segundoByte);
                int lidos;
                while ((lidos = in.read(buffer)) != -1) {
                    total += lidos;
                    if (total > TAMANHO_MAXIMO) {
                        throw new Problema("Essa DLL passa de 50 MB e não foi importada. Mod de Among Us costuma ter poucos MB.");
                    }
                    out.write(buffer, 0, lidos);
                }
            }
        } catch (Problema problema) {
            //noinspection ResultOfMethodCallIgnored
            temporario.delete();
            throw problema;
        } catch (IOException | SecurityException e) {
            //noinspection ResultOfMethodCallIgnored
            temporario.delete();
            Log.w(TAG, "importação falhou: " + e.getClass().getSimpleName());
            throw new Problema("Não consegui copiar esse arquivo. Tente de novo.");
        }
        if (destino.exists() && !destino.delete()) {
            //noinspection ResultOfMethodCallIgnored
            temporario.delete();
            throw new Problema("Não consegui substituir a DLL que já tinha esse nome.");
        }
        if (!temporario.renameTo(destino)) {
            //noinspection ResultOfMethodCallIgnored
            temporario.delete();
            throw new Problema("Não consegui guardar a DLL na pasta dos seus mods.");
        }
        setAtivo(context, nome, true);
        Log.i(TAG, "DLL importada: " + nome + " (" + destino.length() + " bytes)");
        return destino;
    }

    /** A DLL guardada ainda tem formato de DLL (MZ) e tamanho aceitável? Conferido de novo no JOGAR. */
    public static boolean formatoOk(File dll) {
        if (dll == null || !dll.isFile() || dll.length() < 2 || dll.length() > TAMANHO_MAXIMO) return false;
        try (InputStream in = new FileInputStream(dll)) {
            return in.read() == 'M' && in.read() == 'Z';
        } catch (IOException e) {
            return false;
        }
    }

    /** "1,2 MB", "340 KB", "900 B" — do jeito que a tela mostra. */
    public static String tamanhoLegivel(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.forLanguageTag("pt-BR"), "%.0f KB", bytes / 1024.0);
        return String.format(Locale.forLanguageTag("pt-BR"), "%.1f MB", bytes / (1024.0 * 1024));
    }
}
