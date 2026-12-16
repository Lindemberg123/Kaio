package dev.allofus.fusioncore;

import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;

/**
 * Kaio Mods: a base das telas novas do launcher (Meus mods, Servidores, Otimização), montadas em
 * código, sem layout XML. Letra de forma nos títulos e botões (caixa alta, grande), texto corrido
 * em caixa normal pra ler sem esforço, botões grandes (56dp+) fáceis de acertar com o dedo.
 */
abstract class TelaBase extends AppCompatActivity {
    protected LinearLayout conteudo;

    /** Monta a tela: título grande, explicação curta e a coluna rolável onde a tela põe o resto. */
    protected void montarTela(String titulo, String explicacao) {
        ScrollView rolagem = new ScrollView(this);
        rolagem.setFillViewport(true);
        conteudo = new LinearLayout(this);
        conteudo.setOrientation(LinearLayout.VERTICAL);
        int margem = dp(20);
        conteudo.setPadding(margem, dp(16), margem, dp(28));
        rolagem.addView(conteudo, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(rolagem);

        TextView tituloView = texto(titulo.toUpperCase(), 24, true);
        tituloView.setAccessibilityHeading(true);
        conteudo.addView(tituloView);
        if (explicacao != null && !explicacao.isEmpty()) {
            TextView explicacaoView = texto(explicacao, 15, false);
            explicacaoView.setTextColor(corSecundaria());
            explicacaoView.setPadding(0, dp(6), 0, 0);
            conteudo.addView(explicacaoView);
        }
    }

    protected int dp(int valor) {
        return Math.round(valor * getResources().getDisplayMetrics().density);
    }

    protected TextView texto(String texto, int tamanhoSp, boolean negrito) {
        TextView view = new TextView(this);
        view.setText(texto);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, tamanhoSp);
        view.setTextColor(corPrimaria());
        view.setLineSpacing(0, 1.15f);
        if (negrito) view.setTypeface(view.getTypeface(), Typeface.BOLD);
        return view;
    }

    /** Título de uma parte da tela, em letra de forma. */
    protected TextView secao(String titulo) {
        TextView view = texto(titulo.toUpperCase(), 15, true);
        view.setTextColor(corSecundaria());
        view.setAccessibilityHeading(true);
        view.setPadding(0, dp(26), 0, dp(4));
        return view;
    }

    /** Explicação honesta de uma opção, em letra menor. */
    protected TextView nota(String texto) {
        TextView view = texto(texto, 14, false);
        view.setTextColor(corSecundaria());
        view.setPadding(0, dp(4), 0, 0);
        return view;
    }

    /** Botão grande de largura toda. */
    protected MaterialButton botaoGrande(String rotulo, View.OnClickListener aoTocar) {
        MaterialButton botao = new MaterialButton(this);
        botao.setText(rotulo.toUpperCase());
        botao.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        botao.setTypeface(botao.getTypeface(), Typeface.BOLD);
        botao.setMinHeight(dp(56));
        botao.setCornerRadius(dp(14));
        botao.setOnClickListener(aoTocar);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(12);
        botao.setLayoutParams(params);
        return botao;
    }

    /** Botão grande, mas quieto (sem a cor principal): editar, excluir, cancelar. */
    protected MaterialButton botaoQuieto(String rotulo, View.OnClickListener aoTocar) {
        MaterialButton botao = botaoGrande(rotulo, aoTocar);
        botao.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.cricri_tile)));
        botao.setTextColor(corPrimaria());
        return botao;
    }

    /** Uma linha "rótulo ......... chave", com a chave grande e o rótulo tocável também. */
    protected LinearLayout linhaChave(String rotulo, boolean ligado,
                                      android.widget.CompoundButton.OnCheckedChangeListener aoMudar) {
        LinearLayout linha = new LinearLayout(this);
        linha.setOrientation(LinearLayout.HORIZONTAL);
        linha.setGravity(Gravity.CENTER_VERTICAL);
        linha.setMinimumHeight(dp(56));
        TextView texto = texto(rotulo, 17, false);
        linha.addView(texto, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        MaterialSwitch chave = new MaterialSwitch(this);
        chave.setChecked(ligado);
        chave.setContentDescription(rotulo);
        chave.setOnCheckedChangeListener(aoMudar);
        linha.addView(chave);
        linha.setOnClickListener(v -> chave.toggle());
        return linha;
    }

    protected int corPrimaria() {
        TypedValue valor = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.textColorPrimary, valor, true);
        return valor.resourceId != 0 ? ContextCompat.getColor(this, valor.resourceId) : valor.data;
    }

    protected int corSecundaria() {
        TypedValue valor = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.textColorSecondary, valor, true);
        return valor.resourceId != 0 ? ContextCompat.getColor(this, valor.resourceId) : valor.data;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
    }
}
