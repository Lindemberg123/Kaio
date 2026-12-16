package dev.allofus.fusioncore;

import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.List;

import dev.allofus.fusioncore.tools.KaioConfig;

/**
 * Kaio Mods: "Servidores" — regiões que a pessoa cadastra (nome, host/IP, porta, HTTPS e se é pra
 * usar ao abrir o jogo). Uma fica ativa, ou nenhuma (servidores oficiais).
 *
 * O launcher só guarda a lista e entrega a ativa pro mod no kaio-mods.json; quem põe a região na
 * lista do jogo é o mod. Nenhum servidor de terceiros vem pré-cadastrado.
 */
public class ServidoresActivity extends TelaBase {
    private LinearLayout lista;
    private TextView tituloFormulario;
    private TextInputEditText campoNome;
    private TextInputEditText campoHost;
    private TextInputEditText campoPorta;
    private MaterialSwitch chaveHttps;
    private MaterialSwitch chaveUsarAoAbrir;
    private View botaoCancelarEdicao;
    /** -1 = cadastrando um novo; senão, o índice do servidor sendo editado. */
    private int editando = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        montarTela("Servidores",
                "Cadastre uma região (um servidor) pra ela aparecer na lista do jogo. O servidor "
                        + "precisa ser compatível com o Among Us — por exemplo, um servidor privado "
                        + "seu ou de alguém em quem você confia. Nenhum servidor de terceiros vem "
                        + "pré-cadastrado neste app.");

        conteudo.addView(secao("Qual usar"));
        lista = new LinearLayout(this);
        lista.setOrientation(LinearLayout.VERTICAL);
        conteudo.addView(lista);

        tituloFormulario = secao("Cadastrar região");
        conteudo.addView(tituloFormulario);
        campoNome = campo("Nome da região", "Ex.: Meu servidor", InputType.TYPE_CLASS_TEXT);
        campoHost = campo("Host ou IP (sem https://)", "Ex.: 192.168.0.10 ou servidor.exemplo.com",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        campoPorta = campo("Porta", "Ex.: 22023", InputType.TYPE_CLASS_NUMBER);
        campoPorta.setText("22023");
        conteudo.addView(linhaChaveComNota("Usar HTTPS",
                "Ligue só se o servidor atende em HTTPS. Servidor privado comum (ex.: na sua rede) "
                        + "costuma ser sem HTTPS.", false, chave -> chaveHttps = chave));
        conteudo.addView(linhaChaveComNota("Usar ao abrir o jogo",
                "Com isso ligado, o jogo já abre nessa região. Desligado, a região só aparece na "
                        + "lista e você escolhe dentro do jogo.", true, chave -> chaveUsarAoAbrir = chave));
        conteudo.addView(botaoGrande("Salvar região", v -> salvar()));
        botaoCancelarEdicao = botaoQuieto("Cancelar edição", v -> limparFormulario());
        botaoCancelarEdicao.setVisibility(View.GONE);
        conteudo.addView(botaoCancelarEdicao);
        conteudo.addView(nota("A escolha vale na próxima vez que você tocar em JOGAR. Se o servidor "
                + "não responder, o jogo pode não achar salas — volte pros oficiais aqui."));
        atualizarLista();
    }

    @Override
    protected void onResume() {
        super.onResume();
        atualizarLista();
    }

    private interface AoCriarChave {
        void criada(MaterialSwitch chave);
    }

    private LinearLayout linhaChaveComNota(String rotulo, String explicacao, boolean ligado, AoCriarChave aoCriar) {
        LinearLayout bloco = new LinearLayout(this);
        bloco.setOrientation(LinearLayout.VERTICAL);
        bloco.addView(linhaChave(rotulo, ligado, null));
        // a chave é a última view da linha; guarda a referência pra ler na hora de salvar
        LinearLayout linha = (LinearLayout) bloco.getChildAt(0);
        aoCriar.criada((MaterialSwitch) linha.getChildAt(linha.getChildCount() - 1));
        bloco.addView(nota(explicacao));
        return bloco;
    }

    private TextInputEditText campo(String rotulo, String dica, int tipo) {
        TextInputLayout caixa = new TextInputLayout(this);
        caixa.setHint(rotulo);
        caixa.setHelperText(dica);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(10);
        caixa.setLayoutParams(params);
        TextInputEditText campo = new TextInputEditText(this);
        campo.setInputType(tipo);
        campo.setTextSize(17);
        campo.setMinHeight(dp(56));
        caixa.addView(campo);
        conteudo.addView(caixa);
        return campo;
    }

    private void atualizarLista() {
        if (lista == null) return;
        lista.removeAllViews();
        int ativo = KaioConfig.indiceAtivo(this);
        lista.addView(linhaDoServidor("Servidores oficiais", "Os servidores normais do Among Us.",
                ativo < 0, -1));
        List<KaioConfig.Servidor> servidores = KaioConfig.servidores(this);
        if (servidores.isEmpty()) {
            lista.addView(nota("Nenhuma região cadastrada ainda. Cadastre a sua aqui embaixo."));
        }
        for (int i = 0; i < servidores.size(); i++) {
            KaioConfig.Servidor servidor = servidores.get(i);
            String detalhe = servidor.endereco()
                    + (servidor.https ? " · HTTPS" : " · sem HTTPS")
                    + (servidor.usarAoAbrir ? " · usa ao abrir" : " · só na lista");
            lista.addView(linhaDoServidor(servidor.nome, detalhe, ativo == i, i));
        }
    }

    private LinearLayout linhaDoServidor(String nome, String detalhe, boolean ativo, int indice) {
        LinearLayout bloco = new LinearLayout(this);
        bloco.setOrientation(LinearLayout.VERTICAL);
        bloco.setPadding(0, dp(14), 0, dp(6));
        TextView nomeView = texto(nome + (ativo ? "  ✓ EM USO" : ""), 18, true);
        bloco.addView(nomeView);
        TextView detalheView = texto(detalhe, 14, false);
        detalheView.setTextColor(corSecundaria());
        bloco.addView(detalheView);
        if (!ativo) {
            bloco.addView(botaoGrande(indice < 0 ? "Usar os oficiais" : "Usar esta região", v -> {
                KaioConfig.setServidorAtivo(this, indice);
                Toast.makeText(this, indice < 0
                        ? "Servidores oficiais. Vale no próximo JOGAR."
                        : nome + " em uso. Vale no próximo JOGAR.", Toast.LENGTH_LONG).show();
                atualizarLista();
            }));
        }
        if (indice >= 0) {
            bloco.addView(botaoQuieto("Editar", v -> editar(indice)));
            bloco.addView(botaoQuieto("Excluir", v -> confirmarExclusao(indice, nome)));
        }
        return bloco;
    }

    private void editar(int indice) {
        List<KaioConfig.Servidor> servidores = KaioConfig.servidores(this);
        if (indice < 0 || indice >= servidores.size()) return;
        KaioConfig.Servidor servidor = servidores.get(indice);
        editando = indice;
        tituloFormulario.setText("EDITAR REGIÃO");
        campoNome.setText(servidor.nome);
        campoHost.setText(servidor.host);
        campoPorta.setText(String.valueOf(servidor.porta));
        chaveHttps.setChecked(servidor.https);
        chaveUsarAoAbrir.setChecked(servidor.usarAoAbrir);
        botaoCancelarEdicao.setVisibility(View.VISIBLE);
        tituloFormulario.requestRectangleOnScreen(
                new android.graphics.Rect(0, 0, tituloFormulario.getWidth(), tituloFormulario.getHeight()), true);
    }

    private void limparFormulario() {
        editando = -1;
        tituloFormulario.setText("CADASTRAR REGIÃO");
        campoNome.setText("");
        campoHost.setText("");
        campoPorta.setText("22023");
        chaveHttps.setChecked(false);
        chaveUsarAoAbrir.setChecked(true);
        botaoCancelarEdicao.setVisibility(View.GONE);
    }

    private void salvar() {
        String nome = textoDe(campoNome);
        String host = textoDe(campoHost);
        Integer porta = KaioConfig.portaDe(textoDe(campoPorta));
        String problema = porta == null
                ? "A porta tem que ser um número de 1 a 65535."
                : KaioConfig.validar(nome, host, porta);
        if (problema != null) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Confira a região")
                    .setMessage(problema)
                    .setPositiveButton("Entendi", null)
                    .show();
            return;
        }
        KaioConfig.Servidor servidor = new KaioConfig.Servidor(nome.trim(), host.trim(), porta,
                chaveHttps.isChecked(), chaveUsarAoAbrir.isChecked());
        boolean novo = editando < 0;
        KaioConfig.salvarServidor(this, editando, servidor);
        // região recém-cadastrada já fica em uso (foi pra isso que a pessoa cadastrou);
        // editar não muda qual está em uso
        if (novo) {
            KaioConfig.setServidorAtivo(this, KaioConfig.servidores(this).size() - 1);
        }
        Toast.makeText(this, servidor.nome + " salva" + (novo ? " e em uso" : "")
                + ". Vale no próximo JOGAR.", Toast.LENGTH_LONG).show();
        limparFormulario();
        atualizarLista();
    }

    private void confirmarExclusao(int indice, String nome) {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Excluir " + nome + "?")
                .setMessage("A região sai da lista. Se ela estava em uso, o jogo volta pros "
                        + "servidores oficiais.")
                .setPositiveButton("Excluir", (d, w) -> {
                    KaioConfig.excluirServidor(this, indice);
                    if (editando == indice) limparFormulario();
                    Toast.makeText(this, nome + " excluída.", Toast.LENGTH_SHORT).show();
                    atualizarLista();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private static String textoDe(EditText campo) {
        return campo.getText() == null ? "" : campo.getText().toString();
    }
}
