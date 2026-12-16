package dev.allofus.fusioncore;

import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import dev.allofus.fusioncore.tools.MeusMods;
import dev.allofus.fusioncore.tools.ModsManager;

/**
 * Kaio Mods: "Meus mods" — as DLLs que a pessoa importa do próprio aparelho.
 *
 * Importar pede confirmação com o aviso (DLL é código), abre o seletor de arquivos do Android e
 * copia pra pasta do app. Nada é baixado automaticamente e nenhuma DLL vem de servidor nosso.
 * Ativar/desativar e excluir valem na próxima abertura do jogo (o ModsManager põe/tirar de
 * BepInEx/plugins no JOGAR).
 */
public class MeusModsActivity extends TelaBase {
    private LinearLayout lista;

    private final ActivityResultLauncher<String[]> escolherArquivo =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) conferirEImportar(uri);
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        montarTela("Meus mods",
                "DLLs suas, do seu aparelho. Nada é baixado automaticamente: você escolhe o arquivo "
                        + "e ele fica guardado só neste celular.");
        conteudo.addView(botaoGrande("Importar DLL", v -> avisarEImportar()));
        conteudo.addView(nota("A DLL ativada entra no jogo na próxima vez que você tocar em JOGAR. "
                + "Desativar ou excluir tira ela do jogo na próxima abertura também."));
        conteudo.addView(secao("Suas DLLs"));
        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        conteudo.addView(lista);
        atualizarLista();
    }

    @Override
    protected void onResume() {
        super.onResume();
        atualizarLista();
    }

    // O aviso vem ANTES do seletor: a pessoa decide sabendo o que uma DLL é.
    private void avisarEImportar() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Antes de importar")
                .setMessage("DLL é código: só importe de quem você confia. Nada é baixado automaticamente.\n\n"
                        + "Uma DLL roda dentro do jogo e pode fazer o que o jogo faz (mexer na sua conta, "
                        + "nos seus arquivos do jogo, na internet). O app só confere o formato do arquivo "
                        + "(.dll, cabeçalho MZ, até 50 MB) — ele não sabe se a DLL é segura.")
                .setPositiveButton("Entendi, escolher arquivo", (d, w) -> {
                    try {
                        // "*/*": o Android não tem um tipo certo pra .dll e esconderia o arquivo
                        escolherArquivo.launch(new String[]{"*/*"});
                    } catch (Exception e) {
                        Toast.makeText(this, "Não achei um seletor de arquivos neste aparelho.",
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void conferirEImportar(Uri uri) {
        String nome = MeusMods.nomeSeguro(MeusMods.nomeDoUri(this, uri));
        if (nome == null) {
            Toast.makeText(this, "Isso não é um arquivo .dll. Escolha a DLL do mod.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        File existente = new File(MeusMods.pasta(this), nome);
        if (existente.isFile()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Já tem essa DLL")
                    .setMessage("Já existe um \"" + nome + "\" nos seus mods. Substituir pelo arquivo escolhido?")
                    .setPositiveButton("Substituir", (d, w) -> importar(uri))
                    .setNegativeButton("Cancelar", null)
                    .show();
            return;
        }
        importar(uri);
    }

    private void importar(Uri uri) {
        Toast.makeText(this, "Importando…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                File dll = MeusMods.importar(this, uri);
                runOnUiThread(() -> {
                    Toast.makeText(this, dll.getName() + " importada e ativada. Vale no próximo JOGAR.",
                            Toast.LENGTH_LONG).show();
                    atualizarLista();
                });
            } catch (MeusMods.Problema problema) {
                runOnUiThread(() -> new MaterialAlertDialogBuilder(this)
                        .setTitle("Não importou")
                        .setMessage(problema.getMessage())
                        .setPositiveButton("Entendi", null)
                        .show());
            }
        }, "kaio-importar-dll").start();
    }

    private void atualizarLista() {
        if (lista == null) return;
        lista.removeAllViews();
        List<File> dlls = MeusMods.listar(this);
        if (dlls.isEmpty()) {
            lista.addView(nota("Nenhuma DLL importada ainda. Toque em IMPORTAR DLL e escolha o arquivo "
                    + "de um mod em quem você confia."));
            return;
        }
        // nomes dos mods que já vêm no app: se a DLL da pessoa tiver o mesmo nome, o do app vence
        Set<String> embutidos = new HashSet<>();
        for (ModsManager.Mod mod : ModsManager.catalog(this)) {
            embutidos.add(mod.file.toLowerCase(Locale.ROOT));
        }
        for (File dll : dlls) {
            lista.addView(linhaDaDll(dll, embutidos.contains(dll.getName().toLowerCase(Locale.ROOT))));
        }
        lista.addView(nota("Se uma DLL sua tiver o mesmo nome de um mod que já vem no app, o mod do app "
                + "vence e a sua é ignorada (não entra no jogo). Renomeie o arquivo e importe de novo "
                + "se quiser usar a sua."));
    }

    private LinearLayout linhaDaDll(File dll, boolean colideComEmbutido) {
        LinearLayout bloco = new LinearLayout(this);
        bloco.setOrientation(LinearLayout.VERTICAL);
        bloco.setPadding(0, dp(14), 0, dp(6));

        LinearLayout linha = new LinearLayout(this);
        linha.setOrientation(LinearLayout.HORIZONTAL);
        linha.setGravity(Gravity.CENTER_VERTICAL);
        linha.setMinimumHeight(dp(56));

        LinearLayout textos = new LinearLayout(this);
        textos.setOrientation(LinearLayout.VERTICAL);
        TextView nome = texto(dll.getName(), 17, true);
        textos.addView(nome);
        TextView tamanho = texto(MeusMods.tamanhoLegivel(dll.length())
                + (MeusMods.isAtivo(this, dll.getName()) ? " · ativada" : " · desativada"), 14, false);
        tamanho.setTextColor(corSecundaria());
        textos.addView(tamanho);
        linha.addView(textos, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        MaterialSwitch chave = new MaterialSwitch(this);
        chave.setChecked(MeusMods.isAtivo(this, dll.getName()));
        chave.setContentDescription(dll.getName());
        chave.setOnCheckedChangeListener((botao, ligado) -> {
            MeusMods.setAtivo(this, dll.getName(), ligado);
            tamanho.setText(MeusMods.tamanhoLegivel(dll.length()) + (ligado ? " · ativada" : " · desativada"));
            Toast.makeText(this, ligado
                    ? dll.getName() + " ativada. Vale no próximo JOGAR."
                    : dll.getName() + " desativada. Sai do jogo no próximo JOGAR.", Toast.LENGTH_SHORT).show();
        });
        linha.addView(chave);
        bloco.addView(linha);

        if (colideComEmbutido) {
            TextView aviso = nota("Mesmo nome de um mod que já vem no app: o do app vence e esta DLL "
                    + "é ignorada, mesmo ativada.");
            bloco.addView(aviso);
        }
        if (!MeusMods.formatoOk(dll)) {
            bloco.addView(nota("Este arquivo não parece uma DLL válida (formato ou tamanho) e não "
                    + "vai entrar no jogo."));
        }

        bloco.addView(botaoQuieto("Excluir", v -> confirmarExclusao(dll)));
        return bloco;
    }

    private void confirmarExclusao(File dll) {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Excluir " + dll.getName() + "?")
                .setMessage("A DLL sai dos seus mods e do jogo na próxima abertura. "
                        + "Pra usar de novo, importe o arquivo outra vez.")
                .setPositiveButton("Excluir", (d, w) -> {
                    boolean apagou = MeusMods.excluir(this, dll);
                    Toast.makeText(this, apagou
                            ? dll.getName() + " excluída."
                            : "Não consegui excluir " + dll.getName() + ".", Toast.LENGTH_LONG).show();
                    atualizarLista();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }
}
