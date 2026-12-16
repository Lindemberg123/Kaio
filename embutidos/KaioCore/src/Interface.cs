// Kaio Mods - nucleo (KaioCore), GPL-3.0. Implementacao propria.
// Menu KAIO em IMGUI (so o botao e o painel; o bloco de notas virou
// sprites/TextMeshPro em BlocoDeNotas.cs, adaptado do Mira-NotePad
// original, GPLv3 - ver creditos la).
//
// Desempenho: o OnGUI antigo redesenhava ~30 controles do bloco de notas
// a cada evento de GUI (varios por frame) e o Update vigiava cena/lobby e
// reaplicava FPS/resolucao a cada 2 s relendo a lista de resolucoes.
// Agora: painel fechado = 1 botao (+ contador com texto cacheado);
// vigia de cena/lobby/reuniao a 4 Hz; reaplicacao a cada 5 s e so do que
// mudou (ver Desempenho.cs); notas carregam so na primeira abertura.
using System;
using System.Collections.Generic;
using UnityEngine;
using UnityEngine.SceneManagement;

namespace KaioMods.Core
{
    internal sealed class KaioNucleo : MonoBehaviour
    {
        public KaioNucleo(IntPtr ptr) : base(ptr) { }

        Configuracao _cfg;
        Notas _notas;
        bool _notasCarregadas;
        readonly Desempenho _desempenho = new Desempenho();
        readonly Regiao _regiao = new Regiao();
        readonly BlocoDeNotas _bloco = new BlocoDeNotas();
        bool _pronto;

        // FPS medido (media de 0,5 s), so conta se o contador estiver ligado
        int _quadros;
        float _tempoQuadros;
        string _rotuloFps = "FPS --";

        float _proxVigia, _proxReaplicar, _proxSalvarNotas;
        string _cena = "";
        bool _estavaNoLobby, _limpouNestaEntrada, _estavaEmReuniao;
        float _lobbyDesde = -1f;

        bool _painelAberto;
        Vector2 _rolagemPainel;
        string _textoServidor, _textoMods; // cache do painel, refeito ao abrir

        // 1.2.0: nada pesado na abertura do jogo. O nucleo acorda ~1,2 s depois
        // que o plugin carrega (menu do jogo ja na tela); config/FPS/menu/notas
        // surgem entao, sem travar a tela inicial. Notas continuam lazy de verdade:
        // sprites/texto so na primeira abertura do caderno.
        float _acordarEm = -1f;

        void Start() => _acordarEm = Time.unscaledTime + 1.2f;

        void GarantirPronto()
        {
            if (_pronto) return;
            _pronto = true;
            _cfg = Configuracao.Carregar();
            _notas = new Notas(); // arquivo so le na primeira abertura das notas
            _bloco.Ligar(_notas, MarcarNotasSujas, GarantirNotasCarregadas);
            try { _cena = SceneManager.GetActiveScene().name ?? ""; } catch { }
            _desempenho.CapturarOriginais();
            _desempenho.Aplicar(_cfg, _cena);
            Plugin.Registro?.LogInfo("[kaio] config: fps " + (_cfg.FpsLimite == 0 ? "sem limite" : _cfg.FpsLimite.ToString()) +
                ", mostrarFps " + _cfg.MostrarFps + ", resolucao " + Math.Round(_cfg.EscalaResolucao * 100) + "%" +
                ", qualidade " + _cfg.Qualidade + ", menu " + _cfg.MenuKaio +
                ", servidor " + (_cfg.ServidorAtivo?.Nome ?? "oficial") +
                ", mods [" + string.Join(", ", _cfg.ModsAtivos) + "]");
        }

        void GarantirNotasCarregadas()
        {
            if (_notasCarregadas) return;
            _notasCarregadas = true;
            var lidas = Notas.Carregar();
            _notas.Geral = lidas.Geral;
            _notas.Suspeitos = lidas.Suspeitos;
        }

        void MarcarNotasSujas()
        {
            // salvar com debounce: digitar nao escreve no disco a cada tecla
            _proxSalvarNotas = Time.unscaledTime + 1.5f;
        }

        void Update()
        {
            try
            {
                if (!_pronto && Time.unscaledTime < _acordarEm) return;
                GarantirPronto();
                float agora = Time.unscaledTime;

                if (_cfg.MostrarFps)
                {
                    _quadros++;
                    _tempoQuadros += Time.unscaledDeltaTime;
                    if (_tempoQuadros >= 0.5f)
                    {
                        _rotuloFps = "FPS " + Math.Round(_quadros / _tempoQuadros);
                        _quadros = 0;
                        _tempoQuadros = 0f;
                    }
                }

                // toque/teclado das notas: por frame, mas sai na primeira
                // linha se nada estiver visivel
                _bloco.SondarToque();

                if (agora >= _proxVigia)
                {
                    _proxVigia = agora + 0.25f; // 4 Hz, como os mods do CriCri
                    VigiarCenaELobby(agora);
                    _bloco.VigiarHud(_cfg.MenuKaio);
                }

                _regiao.Atualizar(_cfg, agora);

                if (agora >= _proxReaplicar)
                {
                    _proxReaplicar = agora + 5f;
                    _desempenho.Aplicar(_cfg, _cena);
                }
                if (_notas.Sujo && agora >= _proxSalvarNotas)
                {
                    _proxSalvarNotas = agora + 1.5f;
                    _notas.Salvar();
                }
            }
            catch (Exception e)
            {
                Plugin.Registro?.LogWarning("[kaio] update: " + e.GetType().Name + ": " + e.Message);
            }
        }

        // O lobby do Among Us nao e uma cena separada: ele vive na cena
        // OnlineGame (LobbyBehaviour presente e sem ShipStatus). A entrada
        // no lobby e detectada por essa transicao (vale ao entrar na sala
        // e ao voltar da partida); reuniao fecha o bloco, como o original.
        void VigiarCenaELobby(float agora)
        {
            string cena = "";
            try { cena = SceneManager.GetActiveScene().name ?? ""; } catch { }
            if (cena != _cena)
            {
                _cena = cena;
                if (cena == "Lobby") LimparNotasSePedido("cena Lobby");
            }

            bool emReuniao = false;
            try { emReuniao = MeetingHud.Instance != null; } catch { }
            if (emReuniao && !_estavaEmReuniao && _bloco.Aberto) _bloco.Fechar();
            _estavaEmReuniao = emReuniao;

            bool noLobby = false;
            try { noLobby = LobbyBehaviour.Instance != null && ShipStatus.Instance == null; } catch { }
            if (noLobby && !_estavaNoLobby)
            {
                _lobbyDesde = agora;
                _limpouNestaEntrada = false;
            }
            if (!noLobby) _lobbyDesde = -1f;
            // 0,5 s estavel no lobby antes de limpar (sem limpar por piscada).
            if (noLobby && !_limpouNestaEntrada && _lobbyDesde >= 0f && agora - _lobbyDesde >= 0.5f)
            {
                _limpouNestaEntrada = true;
                LimparNotasSePedido("entrou no lobby");
            }
            _estavaNoLobby = noLobby;
        }

        void LimparNotasSePedido(string motivo)
        {
            if (!_cfg.NotasLimparNoLobby) return;
            GarantirNotasCarregadas();
            if (_notas.Geral.Length == 0 && _notas.Suspeitos.Length == 0) return;
            _bloco.LimparTudo();
            _notas.Salvar();
            Plugin.Registro?.LogInfo("[kaio] notas limpas (" + motivo + ")");
        }

        // --- Mudancas do painel: aplica na hora e salva no kaio-mods.json ---
        void Mudou()
        {
            _cfg.Salvar();
            _desempenho.EsquecerTentativas();
            _desempenho.Aplicar(_cfg, _cena);
            _textoServidor = null; // painel remonta os textos na proxima abertura
        }

        void CiclarLimite()
        {
            _cfg.FpsLimite = _cfg.FpsLimite == 60 ? 90 : _cfg.FpsLimite == 90 ? 120 : _cfg.FpsLimite == 120 ? 0 : 60;
            Mudou();
        }

        void CiclarResolucao()
        {
            double e = _cfg.EscalaResolucao;
            _cfg.EscalaResolucao = e > 0.92 ? 0.85 : e > 0.77 ? 0.7 : e > 0.6 ? 0.5 : 1.0;
            Mudou();
        }

        void CiclarQualidade()
        {
            _cfg.Qualidade = _cfg.Qualidade == "original" ? "baixa"
                : _cfg.Qualidade == "baixa" ? "media"
                : _cfg.Qualidade == "media" ? "alta" : "original";
            Mudou();
        }

        // ================= IMGUI (so menu KAIO) =================
        float _escalaEstilos = -1f;
        GUIStyle _fundo, _titulo, _rotulo, _botao, _botaoDestaque, _contador;
        static readonly Dictionary<int, Texture2D> Texturas = new Dictionary<int, Texture2D>();

        static Texture2D Textura(Color cor)
        {
            int chave = ((int)(cor.r * 255) << 24) | ((int)(cor.g * 255) << 16) | ((int)(cor.b * 255) << 8) | (int)(cor.a * 255);
            if (Texturas.TryGetValue(chave, out Texture2D t) && t != null) return t;
            t = new Texture2D(1, 1);
            t.SetPixel(0, 0, cor);
            t.Apply();
            t.hideFlags = HideFlags.HideAndDontSave;
            Texturas[chave] = t;
            return t;
        }

        static GUIStyle Estilo(Color fundo, Color texto, int fonte, bool negrito, TextAnchor alinhamento)
        {
            var estilo = new GUIStyle
            {
                fontSize = fonte,
                fontStyle = negrito ? FontStyle.Bold : FontStyle.Normal,
                alignment = alinhamento,
                wordWrap = true,
                padding = new RectOffset { left = 8, right = 8, top = 4, bottom = 4 }
            };
            estilo.normal.background = Textura(fundo);
            estilo.normal.textColor = texto;
            estilo.hover.background = Textura(fundo);
            estilo.hover.textColor = texto;
            estilo.active.background = Textura(new Color(1f, 0.85f, 0f, 0.95f));
            estilo.active.textColor = Color.black;
            estilo.focused.background = Textura(fundo);
            estilo.focused.textColor = texto;
            return estilo;
        }

        void GarantirEstilos(float s)
        {
            if (_fundo != null && Math.Abs(s - _escalaEstilos) < 0.02f) return;
            _escalaEstilos = s;
            var preto = new Color(0f, 0f, 0f, 0.88f);
            var verde = new Color(0.22f, 1f, 0.08f, 1f);
            var amarelo = new Color(1f, 0.85f, 0f, 1f);
            var cinzaBotao = new Color(0.08f, 0.12f, 0.08f, 0.95f);
            int fonte = Math.Max(12, (int)Math.Round(19 * s));
            int fontePequena = Math.Max(11, (int)Math.Round(16 * s));

            _fundo = Estilo(preto, verde, fonte, false, TextAnchor.UpperLeft);
            _titulo = Estilo(preto, amarelo, Math.Max(14, (int)Math.Round(24 * s)), true, TextAnchor.MiddleCenter);
            _rotulo = Estilo(preto, Color.white, fontePequena, false, TextAnchor.UpperLeft);
            _botao = Estilo(cinzaBotao, verde, fonte, true, TextAnchor.MiddleCenter);
            _botaoDestaque = Estilo(new Color(0.05f, 0.35f, 0.05f, 0.98f), amarelo, fonte, true, TextAnchor.MiddleCenter);
            _contador = Estilo(preto, amarelo, fonte, true, TextAnchor.MiddleCenter);
        }

        void OnGUI()
        {
            try
            {
                if (!_pronto) return; // menu KAIO so depois que o jogo assentou
                if (!_cfg.MenuKaio && !_cfg.MostrarFps) return;
                float s = Mathf.Clamp(Screen.height / 720f, 0.5f, 1.6f);
                GarantirEstilos(s);
                GUI.depth = -100;

                if (_cfg.MostrarFps)
                {
                    float w = 118f * s, h = 40f * s;
                    GUI.Box(new Rect(Screen.width - w - 10f * s, 10f * s, w, h), _rotuloFps, _contador);
                }

                if (!_cfg.MenuKaio) return;

                float margem = 10f * s;
                if (GUI.Button(new Rect(margem, margem, 96f * s, 50f * s), "KAIO", _botaoDestaque))
                {
                    _painelAberto = !_painelAberto;
                    if (_painelAberto)
                    {
                        _bloco.Fechar();
                        _textoServidor = null;
                    }
                }

                if (_painelAberto) DesenharPainel(s, margem);
            }
            catch (Exception e)
            {
                Plugin.Registro?.LogWarning("[kaio] interface: " + e.GetType().Name + ": " + e.Message);
            }
        }

        void DesenharPainel(float s, float margem)
        {
            float largura = Math.Min(370f * s, Screen.width - 2f * margem);
            float y0 = margem + 58f * s;
            float alturaMax = Screen.height - y0 - margem;
            float linha = 48f * s, espaco = 7f * s, pad = 12f * s;

            if (_textoServidor == null)
            {
                string mods = _cfg.ModsAtivos.Count == 0 ? "nenhum" : string.Join(", ", _cfg.ModsAtivos);
                if (mods.Length > 220) mods = mods.Substring(0, 220) + "...";
                _textoMods = "Mods ativos: " + mods;
                _textoServidor = _cfg.ServidorAtivo == null
                    ? "Servidor: Oficial"
                    : "Servidor: " + _cfg.ServidorAtivo.Nome + " (" + _cfg.ServidorAtivo.Host + ":" + _cfg.ServidorAtivo.Porta + ")";
            }

            // titulo + 5 botoes + servidor + mods + fechar
            float conteudo = pad * 2 + 38f * s + espaco + 5 * (linha + espaco)
                + 44f * s + espaco + 72f * s + espaco + linha;
            float altura = Math.Min(conteudo, alturaMax);
            var retangulo = new Rect(margem, y0, largura, altura);
            GUI.Box(retangulo, "", _fundo);

            bool rola = conteudo > altura;
            float larguraInterna = largura - (rola ? 22f * s : 0f);
            _rolagemPainel = GUI.BeginScrollView(
                new Rect(retangulo.x, retangulo.y, largura, altura),
                _rolagemPainel,
                new Rect(0, 0, larguraInterna, conteudo));

            float x = pad, w = larguraInterna - 2 * pad, y = pad;
            GUI.Label(new Rect(x, y, w, 38f * s), "KAIO MODS", _titulo);
            y += 38f * s + espaco;

            if (GUI.Button(new Rect(x, y, w, linha),
                    "Mostrar FPS: " + (_cfg.MostrarFps ? "LIGADO" : "DESLIGADO"), _botao))
            {
                _cfg.MostrarFps = !_cfg.MostrarFps;
                Mudou();
            }
            y += linha + espaco;

            if (GUI.Button(new Rect(x, y, w, linha),
                    "Limite de FPS: " + (_cfg.FpsLimite == 0 ? "SEM LIMITE" : _cfg.FpsLimite.ToString()), _botao))
                CiclarLimite();
            y += linha + espaco;

            if (GUI.Button(new Rect(x, y, w, linha),
                    "Resolucao: " + Math.Round(_cfg.EscalaResolucao * 100) + "%", _botao))
                CiclarResolucao();
            y += linha + espaco;

            if (GUI.Button(new Rect(x, y, w, linha),
                    "Qualidade: " + _cfg.Qualidade.ToUpperInvariant(), _botao))
                CiclarQualidade();
            y += linha + espaco;

            if (GUI.Button(new Rect(x, y, w, linha), "Bloco de notas", _botaoDestaque))
            {
                GarantirNotasCarregadas();
                _painelAberto = false;
                _bloco.Abrir();
            }
            y += linha + espaco;

            GUI.Label(new Rect(x, y, w, 44f * s), _textoServidor, _rotulo);
            y += 44f * s + espaco;
            GUI.Label(new Rect(x, y, w, 72f * s), _textoMods, _rotulo);
            y += 72f * s + espaco;

            if (GUI.Button(new Rect(x, y, w, linha), "Fechar", _botao))
                _painelAberto = false;

            GUI.EndScrollView();
        }
    }
}
