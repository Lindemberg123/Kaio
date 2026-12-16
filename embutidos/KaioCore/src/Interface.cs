// Kaio Mods - nucleo (KaioCore), GPL-3.0. Implementacao propria.
// Menu KAIO + bloco de notas em IMGUI (OnGUI), botoes grandes de toque,
// preto/verde neon + amarelo, escala pela altura da tela.
// Bloco de notas inspirado nas funcoes do Maxi0fc/Mira-NotePad (GPLv3);
// so guarda o que o jogador digita, nada automatico sobre ninguem.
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
        readonly Desempenho _desempenho = new Desempenho();
        readonly Regiao _regiao = new Regiao();
        bool _pronto;

        // FPS medido (media de 0,5 s)
        int _quadros;
        float _tempoQuadros, _fpsMedido;

        float _proxReaplicar, _proxSalvarNotas;
        string _cena = "";
        bool _estavaNoLobby, _limpouNestaEntrada;
        float _lobbyDesde = -1f;

        // Interface
        bool _painelAberto, _notasAberto;
        int _aba; // 0 = Geral, 1 = Suspeitos
        string _modoCor = "sus"; // "sus" ou "inocente"
        Vector2 _rolagemPainel;
        TouchScreenKeyboard _teclado;
        int _tecladoAba;

        static readonly string[] Modelos = { "ventou: ", "tava com: ", "sus: ", "inocente: ", "task: ", "morreu: " };
        static readonly string[] NomesCores =
        {
            "Vermelho", "Azul", "Verde", "Rosa", "Laranja",
            "Amarelo", "Preto", "Branco", "Roxo", "Marrom",
            "Ciano", "Lima", "Cinza", "Banana", "Coral"
        };
        static readonly Color[] Cores =
        {
            Cor(0xC5, 0x11, 0x11), Cor(0x13, 0x2E, 0xD1), Cor(0x11, 0x7F, 0x2D), Cor(0xED, 0x54, 0xBA), Cor(0xEF, 0x7D, 0x0D),
            Cor(0xF5, 0xF5, 0x57), Cor(0x3F, 0x47, 0x4E), Cor(0xD6, 0xE0, 0xF0), Cor(0x6B, 0x2F, 0xBB), Cor(0x71, 0x49, 0x1E),
            Cor(0x38, 0xFE, 0xDC), Cor(0x50, 0xEF, 0x39), Cor(0x83, 0x97, 0xA2), Cor(0xED, 0xE8, 0xA0), Cor(0xEC, 0x75, 0x78)
        };
        static Color Cor(int r, int g, int b) => new Color(r / 255f, g / 255f, b / 255f, 1f);

        void Start() => GarantirPronto();

        void GarantirPronto()
        {
            if (_pronto) return;
            _pronto = true;
            _cfg = Configuracao.Carregar();
            _notas = Notas.Carregar();
            try { _cena = SceneManager.GetActiveScene().name ?? ""; } catch { }
            _desempenho.CapturarOriginais();
            _desempenho.Aplicar(_cfg, _cena);
            Plugin.Registro?.LogInfo("[kaio] config: fps " + (_cfg.FpsLimite == 0 ? "sem limite" : _cfg.FpsLimite.ToString()) +
                ", mostrarFps " + _cfg.MostrarFps + ", resolucao " + Math.Round(_cfg.EscalaResolucao * 100) + "%" +
                ", qualidade " + _cfg.Qualidade + ", menu " + _cfg.MenuKaio +
                ", servidor " + (_cfg.ServidorAtivo?.Nome ?? "oficial") +
                ", mods [" + string.Join(", ", _cfg.ModsAtivos) + "]");
        }

        void Update()
        {
            try
            {
                GarantirPronto();
                float agora = Time.unscaledTime;

                _quadros++;
                _tempoQuadros += Time.unscaledDeltaTime;
                if (_tempoQuadros >= 0.5f)
                {
                    _fpsMedido = _quadros / _tempoQuadros;
                    _quadros = 0;
                    _tempoQuadros = 0f;
                }

                VigiarCenaELobby(agora);
                _regiao.Atualizar(_cfg, agora);
                SincronizarTeclado();

                if (agora >= _proxReaplicar)
                {
                    _proxReaplicar = agora + 2f;
                    _desempenho.Aplicar(_cfg, _cena);
                }
                if (_notas.Sujo && agora >= _proxSalvarNotas)
                {
                    _proxSalvarNotas = agora + 1f;
                    _notas.Salvar();
                }
            }
            catch (Exception e)
            {
                Plugin.Registro?.LogWarning("[kaio] update: " + e.GetType().Name + ": " + e.Message);
            }
        }

        // O lobby do Among Us nao e uma cena separada: ele vive na cena
        // OnlineGame (LobbyBehaviour presente e sem ShipStatus). Entao alem
        // da cena "Lobby" (se um dia existir), a entrada no lobby e detectada
        // por essa transicao - vale ao entrar na sala e ao voltar da partida.
        void VigiarCenaELobby(float agora)
        {
            string cena = "";
            try { cena = SceneManager.GetActiveScene().name ?? ""; } catch { }
            if (cena != _cena)
            {
                _cena = cena;
                _desempenho.EsquecerTentativas();
                if (cena == "Lobby") LimparNotasSePedido("cena Lobby");
            }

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
            if (_notas.Geral.Length == 0 && _notas.Suspeitos.Length == 0) return;
            _notas.LimparTudo();
            Plugin.Registro?.LogInfo("[kaio] notas limpas (" + motivo + ")");
        }

        // --- Teclado do Android ---
        void AbrirTeclado()
        {
            try
            {
                _tecladoAba = _aba;
                _teclado = TouchScreenKeyboard.Open(TextoDaAba(_aba), TouchScreenKeyboardType.Default,
                    false, true, false, false, "Escreva suas notas");
            }
            catch (Exception e)
            {
                Plugin.Registro?.LogWarning("[kaio] teclado: " + e.Message);
                _teclado = null;
            }
        }

        void SincronizarTeclado()
        {
            if (_teclado == null) return;
            try
            {
                string texto = _teclado.text ?? "";
                if (texto != TextoDaAba(_tecladoAba))
                {
                    DefinirTextoDaAba(_tecladoAba, texto);
                    _notas.Sujo = true;
                }
                var estado = _teclado.status;
                if (estado == TouchScreenKeyboard.Status.Done ||
                    estado == TouchScreenKeyboard.Status.Canceled ||
                    estado == TouchScreenKeyboard.Status.LostFocus)
                {
                    _teclado = null;
                    _notas.Salvar();
                }
            }
            catch { _teclado = null; }
        }

        string TextoDaAba(int aba) => aba == 0 ? _notas.Geral : _notas.Suspeitos;

        void DefinirTextoDaAba(int aba, string texto)
        {
            if (aba == 0) _notas.Geral = texto ?? "";
            else _notas.Suspeitos = texto ?? "";
        }

        // --- Mudancas do painel: aplica na hora e salva no kaio-mods.json ---
        void Mudou()
        {
            _cfg.Salvar();
            _desempenho.EsquecerTentativas();
            _desempenho.Aplicar(_cfg, _cena);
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

        // ================= IMGUI =================
        float _escalaEstilos = -1f;
        GUIStyle _fundo, _titulo, _rotulo, _botao, _botaoDestaque, _areaTexto, _contador;
        GUIStyle[] _botoesCor;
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
            _areaTexto = Estilo(new Color(0.05f, 0.05f, 0.05f, 0.97f), Color.white, fonte, false, TextAnchor.UpperLeft);

            _botoesCor = new GUIStyle[Cores.Length];
            for (int i = 0; i < Cores.Length; i++)
            {
                Color c = Cores[i];
                float brilho = 0.299f * c.r + 0.587f * c.g + 0.114f * c.b;
                _botoesCor[i] = Estilo(c, brilho > 0.55f ? Color.black : Color.white, fontePequena, true, TextAnchor.MiddleCenter);
            }
        }

        void OnGUI()
        {
            try
            {
                GarantirPronto();
                float s = Mathf.Clamp(Screen.height / 720f, 0.5f, 1.6f);
                GarantirEstilos(s);
                GUI.depth = -100;

                if (_cfg.MostrarFps)
                {
                    float w = 118f * s, h = 40f * s;
                    GUI.Box(new Rect(Screen.width - w - 10f * s, 10f * s, w, h),
                        "FPS " + Math.Round(_fpsMedido), _contador);
                }

                if (!_cfg.MenuKaio) return;

                float margem = 10f * s;
                if (GUI.Button(new Rect(margem, margem, 96f * s, 50f * s), "KAIO", _botaoDestaque))
                {
                    _painelAberto = !_painelAberto;
                    if (_painelAberto) _notasAberto = false;
                }

                if (_painelAberto) DesenharPainel(s, margem);
                if (_notasAberto) DesenharNotas(s);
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

            string mods = _cfg.ModsAtivos.Count == 0 ? "nenhum" : string.Join(", ", _cfg.ModsAtivos);
            if (mods.Length > 220) mods = mods.Substring(0, 220) + "...";
            string servidor = _cfg.ServidorAtivo == null
                ? "Servidor: Oficial"
                : "Servidor: " + _cfg.ServidorAtivo.Nome + " (" + _cfg.ServidorAtivo.Host + ":" + _cfg.ServidorAtivo.Porta + ")";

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
                _notasAberto = true;
                _painelAberto = false;
            }
            y += linha + espaco;

            GUI.Label(new Rect(x, y, w, 44f * s), servidor, _rotulo);
            y += 44f * s + espaco;
            GUI.Label(new Rect(x, y, w, 72f * s), "Mods ativos: " + mods, _rotulo);
            y += 72f * s + espaco;

            if (GUI.Button(new Rect(x, y, w, linha), "Fechar", _botao))
                _painelAberto = false;

            GUI.EndScrollView();
        }

        void DesenharNotas(float s)
        {
            float margem = 8f * s;
            float largura = Math.Min(660f * s, Screen.width - 2f * margem);
            float altura = Math.Min(610f * s, Screen.height - 2f * margem);
            float x0 = Screen.width - largura - margem;
            float y0 = margem;
            GUI.Box(new Rect(x0, y0, largura, altura), "", _fundo);

            float pad = 12f * s, espaco = 6f * s;
            float x = x0 + pad, w = largura - 2 * pad, y = y0 + pad;

            // Titulo + fechar
            GUI.Label(new Rect(x, y, w - 120f * s, 40f * s), "BLOCO DE NOTAS", _titulo);
            if (GUI.Button(new Rect(x + w - 112f * s, y, 112f * s, 42f * s), "Fechar", _botao))
            {
                _notasAberto = false;
                _notas.Salvar();
            }
            y += 42f * s + espaco;

            // Abas
            float abaW = (w - espaco) / 2f;
            if (GUI.Button(new Rect(x, y, abaW, 44f * s), "Geral", _aba == 0 ? _botaoDestaque : _botao)) _aba = 0;
            if (GUI.Button(new Rect(x + abaW + espaco, y, abaW, 44f * s), "Suspeitos", _aba == 1 ? _botaoDestaque : _botao)) _aba = 1;
            y += 44f * s + espaco;

            // Altura do texto = o que sobra depois das fileiras fixas de baixo.
            float fixoBaixo = 2 * 40f * s + espaco          // modelos (2 fileiras)
                + espaco + 42f * s                          // modo sus/inocente
                + espaco + 3 * 40f * s + 2 * espaco         // cores (3 fileiras)
                + espaco + 48f * s                          // editar/limpar
                + pad;
            float alturaTexto = Math.Max(70f * s, y0 + altura - y - fixoBaixo - espaco);
            string atual = TextoDaAba(_aba);
            string editado = GUI.TextArea(new Rect(x, y, w, alturaTexto), atual, _areaTexto);
            if (_teclado == null && editado != atual)
            {
                DefinirTextoDaAba(_aba, editado);
                _notas.Sujo = true;
            }
            y += alturaTexto + espaco;

            // Modelos de um toque (acrescentam na aba atual)
            float modeloW = (w - 2 * espaco) / 3f;
            for (int i = 0; i < Modelos.Length; i++)
            {
                float mx = x + (i % 3) * (modeloW + espaco);
                float my = y + (i / 3) * (40f * s + espaco);
                if (GUI.Button(new Rect(mx, my, modeloW, 40f * s), Modelos[i].Trim(), _botao))
                {
                    DefinirTextoDaAba(_aba, Notas.Acrescentar(TextoDaAba(_aba), Modelos[i]));
                    _notas.Salvar();
                }
            }
            y += 2 * 40f * s + 2 * espaco;

            // Modo para as cores
            float modoW = (w - 90f * s - 2 * espaco) / 2f;
            GUI.Label(new Rect(x, y, 90f * s, 42f * s), "Cor:", _rotulo);
            if (GUI.Button(new Rect(x + 90f * s + espaco, y, modoW, 42f * s), "SUS",
                    _modoCor == "sus" ? _botaoDestaque : _botao)) _modoCor = "sus";
            if (GUI.Button(new Rect(x + 90f * s + 2 * espaco + modoW, y, modoW, 42f * s), "INOCENTE",
                    _modoCor == "inocente" ? _botaoDestaque : _botao)) _modoCor = "inocente";
            y += 42f * s + espaco;

            // Cores: tocar acrescenta "sus: Vermelho" (ou inocente) em Suspeitos
            float corW = (w - 4 * espaco) / 5f;
            for (int i = 0; i < NomesCores.Length; i++)
            {
                float cx = x + (i % 5) * (corW + espaco);
                float cy = y + (i / 5) * (40f * s + espaco);
                if (GUI.Button(new Rect(cx, cy, corW, 40f * s), NomesCores[i], _botoesCor[i]))
                {
                    _notas.Suspeitos = Notas.Acrescentar(_notas.Suspeitos, _modoCor + ": " + NomesCores[i] + "\n");
                    _aba = 1;
                    _notas.Salvar();
                }
            }
            y += 3 * 40f * s + 3 * espaco;

            // Editar (teclado do Android) + limpar a aba atual
            float acaoW = (w - espaco) / 2f;
            if (GUI.Button(new Rect(x, y, acaoW, 48f * s), "Editar", _botaoDestaque)) AbrirTeclado();
            if (GUI.Button(new Rect(x + acaoW + espaco, y, acaoW, 48f * s), "Limpar aba", _botao))
            {
                DefinirTextoDaAba(_aba, "");
                _notas.Salvar();
            }
        }
    }
}
