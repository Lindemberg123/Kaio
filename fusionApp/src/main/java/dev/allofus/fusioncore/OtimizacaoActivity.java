package dev.allofus.fusioncore;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;

import java.util.HashMap;
import java.util.Map;

import dev.allofus.fusioncore.tools.KaioConfig;

/**
 * Kaio Mods: "Otimização" — FPS, resolução, qualidade e as chaves do menu KAIO e das notas.
 *
 * O launcher guarda as escolhas (SharedPreferences) e, a cada JOGAR, escreve tudo no
 * BepInEx/config/kaio-mods.json pro mod dentro do jogo aplicar. Ou seja: vale na próxima abertura
 * do jogo, e quem faz o efeito é o mod — sem o mod de otimização no jogo, nada muda.
 * Cada opção diz honestamente o que faz e o que não faz.
 */
public class OtimizacaoActivity extends TelaBase {
    private TextView salvo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        montarTela("Otimização",
                "Vale na próxima vez que você tocar em JOGAR. Quem aplica é o mod dentro do jogo; "
                        + "o launcher só guarda a escolha e entrega pra ele.");

        conteudo.addView(secao("Limite de FPS"));
        conteudo.addView(grupoDeOpcoes(
                new String[]{"60", "90", "120", "SEM LIMITE"},
                new String[]{"60", "90", "120", "0"},
                String.valueOf(KaioConfig.fpsLimite(this)),
                valor -> KaioConfig.setFpsLimite(this, Integer.parseInt(valor))));
        conteudo.addView(nota("FPS é quantas imagens o jogo desenha por segundo. Mais FPS = movimento "
                + "mais liso, mas gasta mais bateria e esquenta mais. FPS acima dos Hz da sua tela "
                + "não aparece: numa tela de 60 Hz, 90 ou 120 FPS continuam parecendo 60. "
                + "\"Sem limite\" deixa o jogo desenhar o máximo que conseguir."));

        conteudo.addView(secao("Contador de FPS"));
        conteudo.addView(linhaChave("Mostrar contador de FPS no jogo", KaioConfig.mostrarFps(this),
                (botao, ligado) -> {
                    KaioConfig.setMostrarFps(this, ligado);
                    avisarSalvo();
                }));
        conteudo.addView(nota("Um número no canto da tela mostrando o FPS de verdade. Serve pra "
                + "conferir se uma opção ajudou; não muda o desempenho."));

        conteudo.addView(secao("Escala de resolução"));
        conteudo.addView(grupoDeOpcoes(
                new String[]{"100%", "85%", "70%", "50%"},
                new String[]{"100", "85", "70", "50"},
                String.valueOf(KaioConfig.escalaResolucao(this)),
                valor -> KaioConfig.setEscalaResolucao(this, Integer.parseInt(valor))));
        conteudo.addView(nota("O jogo desenha numa imagem menor e estica pra tela. Resolução menor = "
                + "mais FPS e menos bateria, mas a imagem fica mais borrada. 100% é a imagem normal. "
                + "Se o jogo já roda liso, não precisa baixar."));

        conteudo.addView(secao("Qualidade"));
        conteudo.addView(grupoDeOpcoes(
                new String[]{"ORIGINAL", "BAIXA", "MÉDIA", "ALTA"},
                new String[]{"original", "baixa", "media", "alta"},
                KaioConfig.qualidade(this),
                valor -> KaioConfig.setQualidade(this, valor)));
        conteudo.addView(nota("\"Original\" não mexe em nada: é a qualidade do próprio jogo. \"Baixa\" "
                + "corta efeitos pra ganhar FPS em celular fraco; \"Alta\" capricha nos efeitos e pode "
                + "pesar. O Among Us é um jogo leve: em celular bom, a diferença é pequena."));

        conteudo.addView(secao("Menu KAIO"));
        conteudo.addView(linhaChave("Menu KAIO dentro do jogo", KaioConfig.menuKaio(this),
                (botao, ligado) -> {
                    KaioConfig.setMenuKaio(this, ligado);
                    avisarSalvo();
                }));
        conteudo.addView(nota("O menu do Kaio Mods dentro da partida. Desligado, o menu some — os "
                + "outros mods continuam funcionando."));

        conteudo.addView(secao("Notas"));
        conteudo.addView(linhaChave("Limpar notas ao voltar pro lobby", KaioConfig.notasLimparNoLobby(this),
                (botao, ligado) -> {
                    KaioConfig.setNotasLimparNoLobby(this, ligado);
                    avisarSalvo();
                }));
        conteudo.addView(nota("Apaga suas anotações da partida quando você volta pro lobby, pra "
                + "começar a próxima limpo. Desligado, as notas ficam guardadas."));

        salvo = nota("");
        salvo.setPadding(0, dp(24), 0, 0);
        conteudo.addView(salvo);
    }

    private interface AoEscolher {
        void escolheu(String valor);
    }

    /** Botões grandes de escolha única (um fica marcado), em letra de forma. */
    private MaterialButtonToggleGroup grupoDeOpcoes(String[] rotulos, String[] valores,
                                                    String valorAtual, AoEscolher aoEscolher) {
        MaterialButtonToggleGroup grupo = new MaterialButtonToggleGroup(this);
        grupo.setSingleSelection(true);
        grupo.setSelectionRequired(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        grupo.setLayoutParams(params);
        Map<Integer, String> valorPorBotao = new HashMap<>();
        for (int i = 0; i < rotulos.length; i++) {
            MaterialButton botao = new MaterialButton(this);
            botao.setId(View.generateViewId());
            botao.setText(rotulos[i]);
            botao.setTextSize(16);
            botao.setMinHeight(dp(56));
            botao.setCheckable(true);
            valorPorBotao.put(botao.getId(), valores[i]);
            LinearLayout.LayoutParams botaoParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            grupo.addView(botao, botaoParams);
            if (valores[i].equals(valorAtual)) grupo.check(botao.getId());
        }
        grupo.addOnButtonCheckedListener((g, id, marcado) -> {
            if (!marcado) return;
            String valor = valorPorBotao.get(id);
            if (valor != null) {
                aoEscolher.escolheu(valor);
                avisarSalvo();
            }
        });
        return grupo;
    }

    private void avisarSalvo() {
        if (salvo != null) salvo.setText("Salvo. Vale no próximo JOGAR.");
    }
}
