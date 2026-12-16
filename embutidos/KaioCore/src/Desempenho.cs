// Kaio Mods - nucleo (KaioCore), GPL-3.0. Implementacao propria, inspirada nos
// padroes ja provados no celular pelo CriCriOtimizacao (targetFrameRate com
// vSync desligado, Screen.SetResolution com RefreshRate so no tamanho nativo).
//
// Sem promessa milagrosa: isto so pede teto de FPS, tamanho de desenho e
// qualidade ao Unity. Se a tela/sistema segurar o app em 60 Hz ou o celular
// esquentar, o FPS real continua sendo o que o aparelho aguentar.
using System;
using UnityEngine;

namespace KaioMods.Core
{
    internal sealed class Desempenho
    {
        // Valores do jogo capturados antes de mexer (para "alta"/"original").
        bool _capturou;
        int _fpsOriginal, _vSyncOriginal, _aaOriginal, _mipmapOriginal, _luzesOriginal;
        ShadowQuality _sombrasOriginal;
        AnisotropicFiltering _anisoOriginal;

        // Resolucao: tamanho nativo do painel e controle anti-loop de pedidos.
        int _nativaL, _nativaA;
        int _pedidoL, _pedidoA, _tentativas;
        string _cenaDasTentativas = "";

        public void CapturarOriginais()
        {
            if (_capturou) return;
            _capturou = true;
            try { _fpsOriginal = Application.targetFrameRate; } catch { }
            try { _vSyncOriginal = QualitySettings.vSyncCount; } catch { }
            try { _aaOriginal = QualitySettings.antiAliasing; } catch { }
            try { _mipmapOriginal = QualitySettings.globalTextureMipmapLimit; } catch { }
            try { _sombrasOriginal = QualitySettings.shadows; } catch { }
            try { _luzesOriginal = QualitySettings.pixelLightCount; } catch { }
            try { _anisoOriginal = QualitySettings.anisotropicFiltering; } catch { }
            try
            {
                // Among Us roda deitado: lado maior = largura.
                int a = Display.main.systemWidth, b = Display.main.systemHeight;
                _nativaL = Math.Max(a, b);
                _nativaA = Math.Min(a, b);
            }
            catch { }
            if (_nativaL <= 0 || _nativaA <= 0)
            {
                _nativaL = Screen.width;
                _nativaA = Screen.height;
            }
        }

        // Chamado ao abrir e de tempos em tempos (o jogo pode resetar valores
        // ao trocar de cena). Cada parte isolada: erro numa nao para as outras.
        public void Aplicar(Configuracao cfg, string cena)
        {
            CapturarOriginais();
            try { AplicarFps(cfg); } catch (Exception e) { Avisar("fps", e); }
            try { AplicarResolucao(cfg, cena); } catch (Exception e) { Avisar("resolucao", e); }
            try { AplicarQualidade(cfg); } catch (Exception e) { Avisar("qualidade", e); }
        }

        // O menu mudou a escolha: zera o contador de pedidos de resolucao.
        public void EsquecerTentativas() { _tentativas = 0; _pedidoL = 0; _pedidoA = 0; }

        // --- FPS ---
        // Regra documentada: com limite, alvo = min(limite, Hz da tela) quando a
        // taxa e conhecida - pedir 120 numa tela de 60 so gera calor. "Hz da
        // tela" aqui e a maior taxa que o Unity lista para o painel (capacidade),
        // nao a atual: senao um painel 120 Hz que comeca em 60 nunca subiria.
        // Sem limite (0): targetFrameRate = -1 e o vSync volta ao do jogo.
        void AplicarFps(Configuracao cfg)
        {
            if (cfg.FpsLimite <= 0)
            {
                if (Application.targetFrameRate != -1) Application.targetFrameRate = -1;
                if (QualitySettings.vSyncCount != _vSyncOriginal) QualitySettings.vSyncCount = _vSyncOriginal;
                return;
            }
            // targetFrameRate so manda com vSync desligado.
            if (QualitySettings.vSyncCount != 0) QualitySettings.vSyncCount = 0;
            int hz = MaiorHzListado();
            int alvo = hz >= 30 ? Math.Min(cfg.FpsLimite, hz) : cfg.FpsLimite;
            if (Application.targetFrameRate != alvo) Application.targetFrameRate = alvo;
        }

        // Screen.resolutions aloca um array novo a cada leitura: le uma vez
        // e guarda (a lista do painel nao muda com o jogo aberto).
        static Resolution[] _resolucoes;
        static int _maiorHz = -1;

        static Resolution[] Resolucoes()
        {
            if (_resolucoes == null)
            {
                try { _resolucoes = Screen.resolutions; } catch { _resolucoes = new Resolution[0]; }
            }
            return _resolucoes;
        }

        static int MaiorHzListado()
        {
            if (_maiorHz >= 0) return _maiorHz;
            int maior = 0;
            var lista = Resolucoes();
            for (int i = 0; i < lista.Length; i++)
                maior = Math.Max(maior, (int)Math.Round(lista[i].refreshRateRatio.value));
            if (maior <= 0)
            {
                try { maior = (int)Math.Round(Screen.currentResolution.refreshRateRatio.value); } catch { }
            }
            _maiorHz = maior;
            return maior;
        }

        // Maior RefreshRate listado que nao passa do limite (para pedir junto
        // com o tamanho nativo; em tamanho menor o Unity costuma ignorar).
        static bool TaxaPara(int limite, out RefreshRate taxa)
        {
            taxa = default;
            bool achou = false;
            double melhor = 0;
            var lista = Resolucoes();
            for (int i = 0; i < lista.Length; i++)
            {
                var rr = lista[i].refreshRateRatio;
                if (rr.value <= limite + 0.5 && rr.value > melhor) { melhor = rr.value; taxa = rr; achou = true; }
            }
            return achou;
        }

        // --- Resolucao ---
        // Escala sobre o tamanho nativo do painel, mantendo a proporcao.
        // 100% = NAO forcar nada: quem escolhe e o jogo. Antes o padrao
        // forcava o painel inteiro (o jogo sozinho desenha menor), o que
        // num celular de entrada e mais fill-rate, calor e lag - e cada
        // SetResolution pode dar um engasgo. So escala menor que 100%
        // pede tamanho novo, no maximo 3 pedidos por alvo (sem zerar a
        // contagem a cada troca de cena).
        void AplicarResolucao(Configuracao cfg, string cena)
        {
            if (cfg.EscalaResolucao >= 0.99)
            {
                // so garante a taxa da tela se o limite passar de 60
                if (cfg.FpsLimite > 60) GarantirTaxa(cfg.FpsLimite);
                return;
            }
            if (_nativaL <= 0 || _nativaA <= 0) return;
            int largura = Math.Max(320, (int)Math.Round(_nativaL * cfg.EscalaResolucao));
            int altura = Math.Max(180, (int)Math.Round(_nativaA * cfg.EscalaResolucao));

            if (largura != _pedidoL || altura != _pedidoA)
            {
                _pedidoL = largura;
                _pedidoA = altura;
                _cenaDasTentativas = cena;
                _tentativas = 0;
            }
            if (Screen.width == largura && Screen.height == altura)
            {
                _tentativas = 0;
                // No tamanho nativo com limite acima de 60, garante a taxa da
                // tela pedindo o modo certo (a Unity pode achar que a tela e 60).
                if (cfg.FpsLimite > 60) GarantirTaxa(cfg.FpsLimite);
                return;
            }
            if (_tentativas >= 3) return;
            _tentativas++;

            bool nativa = largura == _nativaL && altura == _nativaA;
            if (nativa && cfg.FpsLimite > 60 && TaxaPara(cfg.FpsLimite, out RefreshRate taxa))
                Screen.SetResolution(largura, altura, FullScreenMode.FullScreenWindow, taxa);
            else
                Screen.SetResolution(largura, altura, FullScreenMode.FullScreenWindow);

            if (_tentativas == 3)
                Plugin.Registro?.LogWarning("[kaio] resolucao " + largura + "x" + altura +
                    " nao pegou em 3 pedidos; paro ate trocar a opcao");
        }

        int _trocasDeTaxa;
        void GarantirTaxa(int limite)
        {
            if (_trocasDeTaxa >= 3) return;
            double atual;
            try { atual = Screen.currentResolution.refreshRateRatio.value; } catch { return; }
            if (atual + 0.5 >= limite) return;
            if (!TaxaPara(limite, out RefreshRate taxa) || taxa.value <= atual + 0.5) return;
            _trocasDeTaxa++;
            Screen.SetResolution(Screen.width, Screen.height, FullScreenMode.FullScreenWindow, taxa);
        }

        // --- Qualidade ---
        void AplicarQualidade(Configuracao cfg)
        {
            switch (cfg.Qualidade)
            {
                case "baixa":
                    DefinirAa(0);
                    DefinirMipmap(1);
                    DefinirSombras(ShadowQuality.Disable);
                    DefinirLuzes(0);
                    DefinirAniso(AnisotropicFiltering.Disable);
                    break;
                case "media":
                    DefinirAa(0);
                    DefinirMipmap(0);
                    DefinirSombras(ShadowQuality.HardOnly);
                    DefinirLuzes(_luzesOriginal);
                    DefinirAniso(AnisotropicFiltering.Enable);
                    break;
                default: // "alta" e "original": volta ao que o jogo tinha
                    DefinirAa(_aaOriginal);
                    DefinirMipmap(_mipmapOriginal);
                    DefinirSombras(_sombrasOriginal);
                    DefinirLuzes(_luzesOriginal);
                    DefinirAniso(_anisoOriginal);
                    break;
            }
        }

        static void DefinirAa(int v) { if (QualitySettings.antiAliasing != v) QualitySettings.antiAliasing = v; }
        static void DefinirMipmap(int v) { if (QualitySettings.globalTextureMipmapLimit != v) QualitySettings.globalTextureMipmapLimit = v; }
        static void DefinirSombras(ShadowQuality v) { if (QualitySettings.shadows != v) QualitySettings.shadows = v; }
        static void DefinirLuzes(int v) { if (QualitySettings.pixelLightCount != v) QualitySettings.pixelLightCount = v; }
        static void DefinirAniso(AnisotropicFiltering v) { if (QualitySettings.anisotropicFiltering != v) QualitySettings.anisotropicFiltering = v; }

        readonly System.Collections.Generic.HashSet<string> _avisos = new System.Collections.Generic.HashSet<string>();
        void Avisar(string oque, Exception e)
        {
            if (_avisos.Add(oque + e.GetType().Name))
                Plugin.Registro?.LogWarning("[kaio] " + oque + ": " + e.GetType().Name + ": " + e.Message);
        }
    }
}
