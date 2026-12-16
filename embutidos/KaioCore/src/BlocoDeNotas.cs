// Kaio Mods - nucleo (KaioCore), GPL-3.0.
// Bloco de notas adaptado do Mira-NotePad original (Maxi0fc/Mira-NotePad,
// GPLv3; autor nos metadados: IdkImNeil / neilmjain/TOUNotepad) para o jogo
// vanilla atual, SEM MiraAPI, SEM Town of Us Mira, SEM Reactor e SEM Harmony.
//
// O que veio do original (adaptado, nao copiado linha a linha):
//  - botao no HUD que abre/fecha, janela central estilo caderno pautado,
//    botao lateral SWITCH com caderninho verde (Geral) / ciano (Suspeitos),
//    titulos "General Notes"/"Role Info" (aqui: "Notas Gerais"/"Suspeitos");
//  - texto num TextMeshPro com a fonte do jogo, janela de 13 linhas,
//    cursor "|" piscando a cada 0,5 s, teclado do Android ao abrir;
//  - colorizacao de nomes (cargos no original) por regex compilada uma vez,
//    so quando o texto muda - aqui tambem cores de crewmate e sus/inocente,
//    que e o uso do Kaio na reuniao;
//  - fechar na reuniao e limpar ao voltar pro lobby/inicio de jogo.
// O que NAO veio (dependia de MiraAPI/TOU): cargos customizados,
// modificadores, auto-log de feedback, botao "Jot Role", labels de chute,
// aba de settings do MiraAPI, AssetBundle do prefab (a janela aqui e
// desenhada com sprites gerados, no mesmo visual de caderno).
//
// Desempenho (o motivo da reescrita): nada de IMGUI. Fechado, os objetos
// ficam inativos e nao desenham nada. Aberto, e um punhado de sprites e
// textos ja criados; o texto so e recolorido/remontado quando muda.
using System;
using System.Collections.Generic;
using System.Text;
using System.Text.RegularExpressions;
using TMPro;
using UnityEngine;

namespace KaioMods.Core
{
    internal sealed class BlocoDeNotas
    {
        public bool Aberto { get; private set; }
        public int Aba { get; private set; } // 0 = Geral, 1 = Suspeitos

        Notas _notas;
        Action _mudou; // avisa o nucleo: notas sujas, salvar com debounce
        Action _antesAbrir; // nucleo carrega o arquivo das notas (preguicoso)

        GameObject _raizBotao;   // botao no HUD (caderninho)
        GameObject _raizJanela;  // janela do caderno
        IntPtr _hudMontado;      // HudManager onde montamos (remonta se trocar)
        TextMeshPro _titulo, _texto;
        SpriteRenderer _papel, _iconeTrocar, _iconeBotao;
        TextMeshPro _rotuloTrocar, _rotuloModo;
        TouchScreenKeyboard _teclado;
        int _tecladoAba;
        float _proxPiscar;
        bool _cursorVisivel = true;
        string _modoCor = "sus";
        float _ultimoAbrir = -10f;

        // cache da colorizacao: so reprocessa quando o texto/aba muda
        string _cacheFonte;
        int _cacheAba = -1;
        string _cacheColorido = "";

        struct BotaoToque
        {
            public Rect Retangulo; // coordenadas locais da janela (ou do botao HUD)
            public Action Acao;
            public SpriteRenderer Fundo;
            public Color CorNormal;
            public bool NaJanela;
        }
        readonly List<BotaoToque> _botoes = new List<BotaoToque>();
        BotaoToque? _pressionado;

        static readonly string[] Modelos = { "ventou: ", "tava com: ", "sus: ", "inocente: ", "task: " };
        static readonly string[] NomesCores =
        {
            "Vermelho", "Azul", "Verde", "Rosa", "Laranja",
            "Amarelo", "Preto", "Branco", "Roxo", "Marrom",
            "Ciano", "Lima", "Cinza", "Banana", "Coral"
        };
        static readonly string[] HexCores =
        {
            "#C51111", "#132ED1", "#117F2D", "#ED54BA", "#EF7D0D",
            "#F5F557", "#3F474E", "#D6E0F0", "#6B2FBB", "#71491E",
            "#38FEDC", "#50EF39", "#8397A2", "#EDE8A0", "#EC7578"
        };

        // ---------- ciclo de vida ----------

        public void Ligar(Notas notas, Action mudou, Action antesAbrir)
        {
            _notas = notas;
            _mudou = mudou;
            _antesAbrir = antesAbrir;
        }

        // Chamado do Update do nucleo ja estrangulado (4 Hz) para montar/mostrar
        // o botao do HUD; o toque e o teclado sao sondados por frame so quando
        // o botao esta visivel ou a janela aberta (ver SondarToque).
        public void VigiarHud(bool podeMostrar)
        {
            try
            {
                if (!HudManager.InstanceExists)
                {
                    EsconderTudo();
                    return;
                }
                var hud = HudManager.Instance;
                if (_hudMontado != hud.Pointer)
                {
                    Destruir();
                    Montar(hud);
                    _hudMontado = hud.Pointer;
                }
                bool mostrarBotao = podeMostrar && !Aberto && BotaoMapaVisivel(hud);
                if (_raizBotao != null && _raizBotao.activeSelf != mostrarBotao)
                    _raizBotao.SetActive(mostrarBotao);
                if (mostrarBotao) PosicionarBotao(hud);
            }
            catch (Exception e)
            {
                Plugin.Registro?.LogWarning("[kaio] notas/hud: " + e.GetType().Name + ": " + e.Message);
                Destruir();
            }
        }

        static bool BotaoMapaVisivel(HudManager hud)
        {
            try
            {
                var mapa = hud.MapButton;
                return mapa != null && mapa.gameObject.activeInHierarchy;
            }
            catch { return true; }
        }

        void PosicionarBotao(HudManager hud)
        {
            // Segunda fileira do canto superior direito, como o original:
            // logo abaixo do botao do mapa.
            try
            {
                var mapa = hud.MapButton;
                if (mapa == null) return;
                var p = mapa.transform.localPosition;
                var alvo = new Vector3(p.x, p.y - 0.78f, p.z - 1f);
                if (_raizBotao.transform.localPosition != alvo)
                    _raizBotao.transform.localPosition = alvo;
            }
            catch { }
        }

        public void Alternar()
        {
            if (Aberto) Fechar();
            else Abrir();
        }

        public void Abrir()
        {
            float agora = Time.unscaledTime;
            if (agora - _ultimoAbrir < 0.3f) return; // debounce do original
            _ultimoAbrir = agora;
            if (_raizJanela == null) return;
            _antesAbrir?.Invoke();
            Aberto = true;
            _raizJanela.SetActive(true);
            if (_raizBotao != null) _raizBotao.SetActive(false);
            AtualizarTituloEIcone();
            _cacheFonte = null; // forca remontar o texto
            MostrarTexto();
            AbrirTeclado();
            try { Input.ResetInputAxes(); } catch { }
        }

        public void Fechar()
        {
            if (!Aberto) return;
            Aberto = false;
            FecharTeclado();
            if (_raizJanela != null) _raizJanela.SetActive(false);
            _pressionado = null;
            _mudou?.Invoke();
        }

        public void LimparTudo()
        {
            if (_notas == null) return;
            _notas.Geral = "";
            _notas.Suspeitos = "";
            _notas.Sujo = true;
            _cacheFonte = null;
            if (Aberto) { MostrarTexto(); AbrirTeclado(); }
            _mudou?.Invoke();
        }

        void EsconderTudo()
        {
            if (Aberto) Fechar();
            if (_raizBotao != null && _raizBotao.activeSelf) _raizBotao.SetActive(false);
            _hudMontado = IntPtr.Zero;
        }

        void Destruir()
        {
            FecharTeclado();
            Aberto = false;
            if (_raizBotao != null) UnityEngine.Object.Destroy(_raizBotao);
            if (_raizJanela != null) UnityEngine.Object.Destroy(_raizJanela);
            _raizBotao = null;
            _raizJanela = null;
            _botoes.Clear();
            _pressionado = null;
        }

        // ---------- toque + teclado (por frame, so com algo visivel) ----------

        public void SondarToque()
        {
            if (_raizJanela == null) return;
            bool botaoVisivel = _raizBotao != null && _raizBotao.activeSelf;
            if (!Aberto && !botaoVisivel) return;

            SincronizarTeclado();
            if (Aberto) TravarMovimento();

            // cursor piscando: so remonta a string exibida, sem recolorir
            if (Aberto && Time.unscaledTime >= _proxPiscar)
            {
                _proxPiscar = Time.unscaledTime + 0.5f;
                _cursorVisivel = !_cursorVisivel;
                MostrarTexto();
            }

            Vector2 tela;
            bool desceu, subiu;
            if (!LerPonteiro(out tela, out desceu, out subiu)) return;
            if (!desceu && !subiu) return;

            Vector2 local;
            if (!TelaParaLocal(tela, out local)) return;

            if (desceu)
            {
                if (!Aberto)
                {
                    if (botaoVisivel && DentroDoBotaoHud(local)) Abrir();
                    return;
                }
                for (int i = 0; i < _botoes.Count; i++)
                {
                    var b = _botoes[i];
                    if (!b.NaJanela || !b.Retangulo.Contains(local)) continue;
                    _pressionado = b;
                    if (b.Fundo != null) b.Fundo.color = Escurecer(b.CorNormal);
                    return;
                }
                // tocou no papel: reabre o teclado pra editar
                if (new Rect(-2.3f, -1.95f, 4.6f, 3.9f).Contains(local) && _teclado == null)
                    AbrirTeclado();
            }
            else if (subiu && _pressionado.HasValue)
            {
                var b = _pressionado.Value;
                _pressionado = null;
                if (b.Fundo != null) b.Fundo.color = b.CorNormal;
                if (Aberto && b.Retangulo.Contains(local))
                {
                    try { b.Acao?.Invoke(); }
                    catch (Exception e) { Plugin.Registro?.LogWarning("[kaio] notas/botao: " + e.Message); }
                }
            }
        }

        static bool LerPonteiro(out Vector2 tela, out bool desceu, out bool subiu)
        {
            tela = Vector2.zero;
            desceu = subiu = false;
            try
            {
                if (Input.touchCount > 0)
                {
                    var toque = Input.GetTouch(0);
                    tela = toque.position;
                    desceu = toque.phase == TouchPhase.Began;
                    subiu = toque.phase == TouchPhase.Ended || toque.phase == TouchPhase.Canceled;
                    return desceu || subiu;
                }
                tela = Input.mousePosition;
                desceu = Input.GetMouseButtonDown(0);
                subiu = Input.GetMouseButtonUp(0);
                return desceu || subiu;
            }
            catch { return false; }
        }

        bool TelaParaLocal(Vector2 tela, out Vector2 local)
        {
            local = Vector2.zero;
            try
            {
                if (!HudManager.InstanceExists) return false;
                var cam = HudManager.Instance.UICamera;
                if (cam == null) return false;
                Vector3 mundo = cam.ScreenToWorldPoint(new Vector3(tela.x, tela.y, 10f));
                // janela e filha do HudManager: converte pro espaco dela
                Vector3 l = _raizJanela.transform.parent.InverseTransformPoint(mundo);
                local = new Vector2(l.x, l.y);
                return true;
            }
            catch { return false; }
        }

        bool DentroDoBotaoHud(Vector2 local)
        {
            if (_raizBotao == null) return false;
            var p = _raizBotao.transform.localPosition;
            return Math.Abs(local.x - p.x) <= 0.36f && Math.Abs(local.y - p.y) <= 0.36f;
        }

        static void TravarMovimento()
        {
            // Sem Harmony nao da pra bloquear o joystick; zerar a velocidade
            // todo frame com a janela aberta e a mitigacao (como no plano).
            try
            {
                var eu = PlayerControl.LocalPlayer;
                var corpo = eu != null && eu.MyPhysics != null ? eu.MyPhysics.body : null;
                if (corpo != null) corpo.velocity = Vector2.zero;
            }
            catch { }
        }

        // ---------- teclado do Android ----------

        void AbrirTeclado()
        {
            try
            {
                _tecladoAba = Aba;
                _teclado = TouchScreenKeyboard.Open(TextoDaAba(Aba), TouchScreenKeyboardType.Default,
                    false, true, false, false, "Notepad");
            }
            catch (Exception e)
            {
                Plugin.Registro?.LogWarning("[kaio] notas/teclado: " + e.Message);
                _teclado = null;
            }
        }

        void FecharTeclado()
        {
            try { if (_teclado != null) _teclado.active = false; } catch { }
            _teclado = null;
        }

        void SincronizarTeclado()
        {
            if (_teclado == null || !Aberto) return;
            try
            {
                string texto = _teclado.text ?? "";
                if (texto != TextoDaAba(_tecladoAba))
                {
                    DefinirTextoDaAba(_tecladoAba, texto);
                    _notas.Sujo = true;
                    if (_tecladoAba == Aba) MostrarTexto();
                    _mudou?.Invoke();
                }
                var estado = _teclado.status;
                if (estado == TouchScreenKeyboard.Status.Done ||
                    estado == TouchScreenKeyboard.Status.Canceled ||
                    estado == TouchScreenKeyboard.Status.LostFocus)
                {
                    _teclado = null;
                    _mudou?.Invoke();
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

        void TrocarAba()
        {
            Aba = Aba == 0 ? 1 : 0;
            AtualizarTituloEIcone();
            _cacheFonte = null;
            MostrarTexto();
            // o original tinha o bug de o teclado sobrescrever a aba nova;
            // aqui reabre o teclado ja com o texto da aba nova
            if (_teclado != null) AbrirTeclado();
        }

        void AtualizarTituloEIcone()
        {
            if (_titulo != null) _titulo.text = Aba == 0 ? "Notas Gerais" : "Suspeitos";
            var cor = Aba == 0 ? new Color(0.325f, 0.506f, 0.380f) : new Color(0.314f, 0.490f, 0.510f);
            if (_rotuloTrocar != null) _rotuloTrocar.color = cor;
            if (_iconeTrocar != null)
                _iconeTrocar.sprite = Aba == 0 ? IconeCadernoVerde : IconeCadernoCiano;
            if (_papel != null)
                _papel.color = Aba == 0 ? Color.white : new Color(0.93f, 0.98f, 1f);
        }

        // ---------- texto exibido (13 linhas, colorido, com cache) ----------

        void MostrarTexto()
        {
            if (_texto == null || _notas == null) return;
            string fonte = TextoDaAba(Aba);
            if (fonte != _cacheFonte || Aba != _cacheAba)
            {
                _cacheFonte = fonte;
                _cacheAba = Aba;
                _cacheColorido = Colorir(UltimasLinhas(fonte, 13));
            }
            string exibido = _cacheColorido + (_cursorVisivel ? "|" : " ");
            if (_texto.text != exibido) _texto.text = exibido;
        }

        static string UltimasLinhas(string texto, int maximo)
        {
            if (string.IsNullOrEmpty(texto)) return "";
            int linhas = 1;
            for (int i = texto.Length - 1; i >= 0; i--)
            {
                if (texto[i] != '\n') continue;
                linhas++;
                if (linhas > maximo) return texto.Substring(i + 1);
            }
            return texto;
        }

        static Regex _regexNomes;
        static Dictionary<string, string> _corDoNome;

        static void GarantirColorizador()
        {
            if (_regexNomes != null) return;
            _corDoNome = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
            void Registrar(string nome, string hex) { if (!_corDoNome.ContainsKey(nome)) _corDoNome[nome] = hex; }

            // cores de crewmate (pt + en), na cor do jogo
            string[] coresEn = { "Red", "Blue", "Green", "Pink", "Orange", "Yellow", "Black", "White",
                "Purple", "Brown", "Cyan", "Lime", "Gray", "Grey", "Banana", "Coral" };
            for (int i = 0; i < NomesCores.Length; i++) Registrar(NomesCores[i], HexCores[i]);
            for (int i = 0; i < coresEn.Length; i++)
                Registrar(coresEn[i], HexCores[Math.Min(i, HexCores.Length - 1)]);

            // cargos vanilla (pt + en): tripulante azul, impostor vermelho
            foreach (var n in new[] { "Tripulante", "Crewmate", "Engenheiro", "Engineer", "Cientista",
                "Scientist", "Anjo da Guarda", "Guardian Angel", "Rastreador", "Tracker",
                "Barulhento", "Noisemaker", "Detetive", "Detective" })
                Registrar(n, "#8CFFFF");
            foreach (var n in new[] { "Impostor", "Metamorfo", "Shapeshifter", "Víbora", "Vibora",
                "Viper", "Fantasma", "Phantom" })
                Registrar(n, "#FF1919");

            Registrar("sus", "#FF1919");
            Registrar("inocente", "#50EF39");
            Registrar("ventou", "#FFA500");
            Registrar("morreu", "#8397A2");

            var nomes = new List<string>(_corDoNome.Keys);
            nomes.Sort((a, b) => b.Length.CompareTo(a.Length)); // match mais longo vence
            var sb = new StringBuilder("(?i)(?<![A-Za-z0-9À-ÿ])(");
            for (int i = 0; i < nomes.Count; i++)
            {
                if (i > 0) sb.Append('|');
                sb.Append(Regex.Escape(nomes[i]));
            }
            sb.Append(")(?![A-Za-z0-9À-ÿ])");
            _regexNomes = new Regex(sb.ToString(), RegexOptions.Compiled);
        }

        static string Colorir(string texto)
        {
            if (string.IsNullOrEmpty(texto)) return "";
            GarantirColorizador();
            // o que a pessoa digita nao vira tag: < > viram sinais parecidos
            string seguro = texto.Replace('<', '‹').Replace('>', '›');
            return _regexNomes.Replace(seguro, m =>
            {
                string hex;
                return _corDoNome.TryGetValue(m.Value, out hex)
                    ? "<b><color=" + hex + ">" + m.Value + "</color></b>"
                    : m.Value;
            });
        }

        // ---------- montagem (uma vez por HudManager) ----------

        void Montar(HudManager hud)
        {
            var pai = hud.transform;
            int camada = hud.gameObject.layer;
            var modelo = ModeloTexto(hud);
            float fator = FatorFonte(modelo != null ? modelo.font : null);

            // botao do HUD: caderninho verde, como o do original
            _raizBotao = new GameObject("KaioNotasBotao");
            _raizBotao.layer = camada;
            _raizBotao.transform.SetParent(pai, false);
            _raizBotao.transform.localPosition = new Vector3(0f, 0f, -50f);
            _iconeBotao = NovoSprite(_raizBotao.transform, "Icone", IconeCadernoVerde, Color.white,
                new Vector2(0.62f, 0.62f), Vector3.zero, camada, 1000);
            _raizBotao.SetActive(false);

            // janela central, filha do HudManager em z=-50 (como o original)
            _raizJanela = new GameObject("KaioNotasJanela");
            _raizJanela.layer = camada;
            _raizJanela.transform.SetParent(pai, false);
            _raizJanela.transform.localPosition = new Vector3(0f, 0f, -50f);

            _papel = NovoSprite(_raizJanela.transform, "Papel", PapelPautado, Color.white,
                new Vector2(4.6f, 3.9f), Vector3.zero, camada, 1000);

            _titulo = NovoTexto(_raizJanela.transform, "Titulo", modelo, fator, "Notas Gerais",
                0.34f, new Color(0.16f, 0.16f, 0.16f), TextAlignmentOptions.Center,
                new Vector2(0f, 1.62f), new Vector2(3.6f, 0.45f), camada, 1002);

            // fechar (X vermelho, canto superior direito)
            NovoBotao(new Rect(1.92f, 1.42f, 0.42f, 0.42f), new Color(0.85f, 0.15f, 0.15f),
                "X", 0.3f, Color.white, modelo, fator, camada, () => Fechar());

            // limpar a aba (canto superior esquerdo, discreto)
            NovoBotao(new Rect(-2.22f, 1.42f, 0.78f, 0.42f), new Color(0.92f, 0.88f, 0.78f),
                "limpar", 0.2f, new Color(0.35f, 0.3f, 0.2f), modelo, fator, camada, () =>
                {
                    DefinirTextoDaAba(Aba, "");
                    _notas.Sujo = true;
                    _cacheFonte = null;
                    MostrarTexto();
                    if (_teclado != null) AbrirTeclado();
                    _mudou?.Invoke();
                });

            // SWITCH lateral esquerdo, como o original
            _iconeTrocar = NovoSprite(_raizJanela.transform, "TrocarIcone", IconeCadernoVerde, Color.white,
                new Vector2(0.72f, 0.72f), new Vector3(-2.72f, 1.05f, -0.2f), camada, 1003);
            _rotuloTrocar = NovoTexto(_raizJanela.transform, "TrocarRotulo", modelo, fator, "TROCAR",
                0.2f, new Color(0.325f, 0.506f, 0.380f), TextAlignmentOptions.Center,
                new Vector2(-2.72f, 0.58f), new Vector2(1.1f, 0.3f), camada, 1004);
            _botoes.Add(new BotaoToque
            {
                Retangulo = new Rect(-3.12f, 0.42f, 0.8f, 1.05f),
                Acao = TrocarAba,
                Fundo = null,
                CorNormal = Color.white,
                NaJanela = true
            });

            // area de texto: 13 linhas sobre o papel pautado
            _texto = NovoTexto(_raizJanela.transform, "Texto", modelo, fator, "",
                0.21f, new Color(0.08f, 0.08f, 0.08f), TextAlignmentOptions.TopLeft,
                new Vector2(0f, 0.28f), new Vector2(4.05f, 2.35f), camada, 1002);
            _texto.enableWordWrapping = true;
            _texto.overflowMode = TextOverflowModes.Overflow;
            _texto.lineSpacing = 8f;

            // modelos de um toque (fileira de baixo do papel)
            float modeloW = 0.86f, modeloGap = 0.06f;
            float modelosX = -(Modelos.Length * modeloW + (Modelos.Length - 1) * modeloGap) / 2f;
            for (int i = 0; i < Modelos.Length; i++)
            {
                string modeloTexto = Modelos[i];
                NovoBotao(new Rect(modelosX + i * (modeloW + modeloGap), -1.28f, modeloW, 0.34f),
                    new Color(0.95f, 0.92f, 0.82f), modeloTexto.Trim(), 0.19f,
                    new Color(0.2f, 0.2f, 0.2f), modelo, fator, camada, () =>
                    {
                        DefinirTextoDaAba(Aba, Notas.Acrescentar(TextoDaAba(Aba), modeloTexto));
                        _notas.Sujo = true;
                        MostrarTexto();
                        if (_teclado != null) AbrirTeclado();
                        _mudou?.Invoke();
                    });
            }

            // modo sus/inocente + cores de crewmate
            _rotuloModo = null;
            NovoBotao(new Rect(-2.24f, -1.78f, 0.78f, 0.36f), new Color(0.85f, 0.15f, 0.15f),
                "SUS", 0.2f, Color.white, modelo, fator, camada, () =>
                {
                    _modoCor = _modoCor == "sus" ? "inocente" : "sus";
                    AtualizarBotaoModo();
                }, rotulo => _rotuloModo = rotulo);
            float chipW = 0.21f, chipGap = 0.035f;
            float chipsX = -1.38f;
            for (int i = 0; i < NomesCores.Length; i++)
            {
                string nomeCor = NomesCores[i];
                Color cor = CorHex(HexCores[i]);
                NovoBotao(new Rect(chipsX + i * (chipW + chipGap), -1.78f, chipW, 0.36f),
                    cor, "", 0.1f, Color.white, modelo, fator, camada, () =>
                    {
                        _notas.Suspeitos = Notas.Acrescentar(_notas.Suspeitos, _modoCor + ": " + nomeCor + "\n");
                        _notas.Sujo = true;
                        if (Aba != 1) TrocarAba(); else MostrarTexto();
                        _mudou?.Invoke();
                    });
            }

            _raizJanela.SetActive(false);
            Plugin.Registro?.LogInfo("[kaio] bloco de notas montado (caderno, sem IMGUI)");
        }

        void AtualizarBotaoModo()
        {
            if (_rotuloModo == null) return;
            _rotuloModo.text = _modoCor == "sus" ? "SUS" : "INOC";
            // o fundo do botao de modo e o primeiro da fileira de cores
            for (int i = 0; i < _botoes.Count; i++)
            {
                var b = _botoes[i];
                if (b.Retangulo.x < -2.2f && b.Retangulo.y < -1.7f && b.Fundo != null)
                {
                    b.CorNormal = _modoCor == "sus" ? new Color(0.85f, 0.15f, 0.15f) : new Color(0.15f, 0.65f, 0.2f);
                    b.Fundo.color = b.CorNormal;
                    _botoes[i] = b;
                    break;
                }
            }
        }

        void NovoBotao(Rect retangulo, Color cor, string rotulo, float alturaLetra, Color corLetra,
            TextMeshPro modelo, float fator, int camada, Action acao, Action<TextMeshPro> guardarRotulo = null)
        {
            var fundo = NovoSprite(_raizJanela.transform, "Botao", QuadradoArredondado, cor,
                new Vector2(retangulo.width, retangulo.height),
                new Vector3(retangulo.center.x, retangulo.center.y, -0.1f), camada, 1001);
            TextMeshPro texto = null;
            if (!string.IsNullOrEmpty(rotulo))
            {
                texto = NovoTexto(_raizJanela.transform, "BotaoTexto", modelo, fator, rotulo,
                    alturaLetra, corLetra, TextAlignmentOptions.Center,
                    retangulo.center, new Vector2(retangulo.width, retangulo.height), camada, 1002);
                texto.transform.localPosition = new Vector3(retangulo.center.x, retangulo.center.y, -0.2f);
            }
            guardarRotulo?.Invoke(texto);
            _botoes.Add(new BotaoToque
            {
                Retangulo = retangulo,
                Acao = acao,
                Fundo = fundo,
                CorNormal = cor,
                NaJanela = true
            });
        }

        static SpriteRenderer NovoSprite(Transform pai, string nome, Sprite sprite, Color cor,
            Vector2 tamanho, Vector3 posicao, int camada, int ordem)
        {
            var go = new GameObject(nome);
            go.layer = camada;
            go.transform.SetParent(pai, false);
            go.transform.localPosition = posicao;
            var sr = go.AddComponent<SpriteRenderer>();
            sr.sprite = sprite;
            sr.drawMode = SpriteDrawMode.Sliced;
            sr.size = tamanho;
            sr.color = cor;
            sr.sortingOrder = ordem;
            return sr;
        }

        static TextMeshPro NovoTexto(Transform pai, string nome, TextMeshPro modelo, float fator,
            string texto, float alturaLetra, Color cor, TextAlignmentOptions alinhamento,
            Vector2 centro, Vector2 tamanho, int camada, int ordem)
        {
            // criado ativo na raiz e so depois pendurado: sob pai inativo o
            // Awake do TMP nao roda e por a fonte lanca (licao do CriCriMenu)
            var go = new GameObject(nome);
            go.layer = camada;
            var t = go.AddComponent<TextMeshPro>();
            if (modelo != null && modelo.font != null)
            {
                t.font = modelo.font;
                try
                {
                    var mat = modelo.font.material;
                    if (mat != null) t.fontSharedMaterial = mat;
                    mat = t.fontSharedMaterial;
                    if (mat != null && mat.HasProperty("_StencilComp") && mat.GetFloat("_StencilComp") != 8f)
                    {
                        mat = t.fontMaterial;
                        mat.SetFloat("_StencilComp", 8f);
                        if (mat.HasProperty("_Stencil")) mat.SetFloat("_Stencil", 0f);
                        if (mat.HasProperty("_FaceColor")) mat.SetColor("_FaceColor", Color.white);
                    }
                }
                catch { }
            }
            t.richText = true;
            t.enableWordWrapping = false;
            t.alignment = alinhamento;
            t.color = cor;
            t.fontSize = alturaLetra * fator;
            t.rectTransform.sizeDelta = tamanho;
            t.text = texto;
            try
            {
                var mr = go.GetComponent<MeshRenderer>();
                if (mr != null) mr.sortingOrder = ordem;
            }
            catch { }
            go.transform.SetParent(pai, false);
            go.transform.localPosition = new Vector3(centro.x, centro.y, -0.2f);
            return t;
        }

        static TextMeshPro ModeloTexto(HudManager hud)
        {
            try
            {
                if (hud.roomTracker != null && hud.roomTracker.text != null && hud.roomTracker.text.font != null)
                    return hud.roomTracker.text;
                foreach (var t in hud.GetComponentsInChildren<TextMeshPro>(true))
                    if (t != null && t.font != null) return t;
            }
            catch { }
            return null;
        }

        static float FatorFonte(TMP_FontAsset fonte)
        {
            // pontos de fonte por unidade de mundo (mesma medida do CriCri)
            if (fonte == null) return 10f;
            GameObject go = null;
            try
            {
                go = new GameObject("KaioNotasMedida");
                var t = go.AddComponent<TextMeshPro>();
                t.font = fonte;
                t.enableWordWrapping = false;
                t.fontSize = 100f;
                var tam = t.GetPreferredValues("Hg");
                if (tam.y > 0.0001f) return 100f / (tam.y * 0.8f);
            }
            catch { }
            finally { if (go != null) UnityEngine.Object.Destroy(go); }
            return 10f;
        }

        static Color CorHex(string hex)
        {
            int r = Convert.ToInt32(hex.Substring(1, 2), 16);
            int g = Convert.ToInt32(hex.Substring(3, 2), 16);
            int b = Convert.ToInt32(hex.Substring(5, 2), 16);
            return new Color(r / 255f, g / 255f, b / 255f, 1f);
        }

        static Color Escurecer(Color c) => new Color(c.r * 0.7f, c.g * 0.7f, c.b * 0.7f, c.a);

        // ---------- sprites gerados (uma vez, reaproveitados) ----------

        static Sprite _papelSprite, _quadrado, _cadernoVerde, _cadernoCiano;
        static Sprite PapelPautado => _papelSprite ?? (_papelSprite = FazerPapel());
        static Sprite QuadradoArredondado => _quadrado ?? (_quadrado = FazerArredondado());
        static Sprite IconeCadernoVerde => _cadernoVerde ?? (_cadernoVerde = FazerCaderno(new Color32(46, 139, 87, 255)));
        static Sprite IconeCadernoCiano => _cadernoCiano ?? (_cadernoCiano = FazerCaderno(new Color32(0, 150, 170, 255)));

        static Sprite FazerPapel()
        {
            // caderno pautado: fundo creme, linhas azuis, margem vermelha,
            // furos de espiral a esquerda e borda marrom
            const int L = 460, A = 390;
            var tex = new Texture2D(L, A, TextureFormat.RGBA32, false)
            { filterMode = FilterMode.Bilinear, wrapMode = TextureWrapMode.Clamp };
            var px = new Color32[L * A];
            var creme = new Color32(255, 248, 231, 255);
            var linha = new Color32(170, 200, 235, 255);
            var margem = new Color32(240, 150, 150, 255);
            var borda = new Color32(140, 105, 70, 255);
            var furo = new Color32(210, 195, 170, 255);
            for (int y = 0; y < A; y++)
                for (int x = 0; x < L; x++)
                {
                    Color32 c = creme;
                    if (x < 4 || x >= L - 4 || y < 4 || y >= A - 4) c = borda;
                    else if (x == 42) c = margem;
                    else if (y > 40 && y < A - 95 && (y - 40) % 24 == 0) c = linha;
                    // furos do espiral
                    int fy = y % 39;
                    if (x >= 10 && x <= 22 && fy >= 14 && fy <= 25)
                    {
                        int dx = x - 16, dy = fy - 19;
                        if (dx * dx + dy * dy <= 30) c = furo;
                    }
                    px[y * L + x] = c;
                }
            tex.SetPixels32(px);
            tex.Apply(false, false);
            tex.hideFlags = HideFlags.HideAndDontSave;
            var s = Sprite.Create(tex, new Rect(0, 0, L, A), new Vector2(0.5f, 0.5f), 100f, 0,
                SpriteMeshType.FullRect, new Vector4(6, 6, 6, 6));
            s.hideFlags = HideFlags.HideAndDontSave;
            return s;
        }

        static Sprite FazerCaderno(Color32 capa)
        {
            // caderninho espiral: capa colorida, paginas brancas a direita,
            // aneis do espiral a esquerda e linhas no papel
            const int L = 128;
            var tex = new Texture2D(L, L, TextureFormat.RGBA32, false)
            { filterMode = FilterMode.Bilinear, wrapMode = TextureWrapMode.Clamp };
            var px = new Color32[L * L];
            var papel = new Color32(255, 252, 240, 255);
            var linha = new Color32(170, 200, 235, 255);
            var anel = new Color32(90, 90, 100, 255);
            var transparente = new Color32(0, 0, 0, 0);
            for (int y = 0; y < L; y++)
                for (int x = 0; x < L; x++)
                {
                    Color32 c = transparente;
                    bool dentro = x >= 14 && x < 118 && y >= 8 && y < 120;
                    if (dentro)
                    {
                        c = x < 34 ? capa : papel;
                        if (x >= 44 && x < 108 && y > 24 && y < 108 && (y - 24) % 14 == 0) c = linha;
                        if (x == 14 || x == 117 || y == 8 || y == 119) c = anel;
                    }
                    // aneis do espiral
                    int fy = y % 16;
                    if (x >= 6 && x <= 26 && fy >= 5 && fy <= 10 && y >= 12 && y < 118)
                    {
                        int dx = x - 16, dy = fy - 7;
                        int d2 = dx * dx + dy * dy;
                        if (d2 >= 14 && d2 <= 42) c = anel;
                    }
                    px[y * L + x] = c;
                }
            tex.SetPixels32(px);
            tex.Apply(false, false);
            tex.hideFlags = HideFlags.HideAndDontSave;
            var s = Sprite.Create(tex, new Rect(0, 0, L, L), new Vector2(0.5f, 0.5f), 100f, 0,
                SpriteMeshType.FullRect, new Vector4(2, 2, 2, 2));
            s.hideFlags = HideFlags.HideAndDontSave;
            return s;
        }

        static Sprite FazerArredondado()
        {
            const int L = 64;
            const float RAIO = 14f, PPU = 80f;
            var tex = new Texture2D(L, L, TextureFormat.RGBA32, false)
            { filterMode = FilterMode.Bilinear, wrapMode = TextureWrapMode.Clamp };
            var px = new Color32[L * L];
            for (int y = 0; y < L; y++)
                for (int x = 0; x < L; x++)
                {
                    float fx = x + 0.5f, fy = y + 0.5f;
                    bool canto = (fx < RAIO || fx > L - RAIO) && (fy < RAIO || fy > L - RAIO);
                    float dentro;
                    if (canto)
                    {
                        float cx = Mathf.Clamp(fx, RAIO, L - RAIO), cy = Mathf.Clamp(fy, RAIO, L - RAIO);
                        float dx = fx - cx, dy = fy - cy;
                        dentro = RAIO - Mathf.Sqrt(dx * dx + dy * dy);
                    }
                    else dentro = Math.Min(Math.Min(fx, L - fx), Math.Min(fy, L - fy));
                    byte a = (byte)Mathf.RoundToInt(Mathf.Clamp01(dentro + 0.5f) * 255f);
                    px[y * L + x] = new Color32(255, 255, 255, a);
                }
            tex.SetPixels32(px);
            tex.Apply(false, false);
            tex.hideFlags = HideFlags.HideAndDontSave;
            var s = Sprite.Create(tex, new Rect(0, 0, L, L), new Vector2(0.5f, 0.5f), PPU, 0,
                SpriteMeshType.FullRect, new Vector4(RAIO + 2f, RAIO + 2f, RAIO + 2f, RAIO + 2f));
            s.hideFlags = HideFlags.HideAndDontSave;
            return s;
        }
    }
}
