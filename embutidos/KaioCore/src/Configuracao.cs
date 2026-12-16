// Kaio Mods - nucleo (KaioCore), GPL-3.0. Implementacao propria.
// Creditos: CriCri-Mods / Fusion Core (GPL-3.0) pelo launcher e pelos padroes
// de regiao/FPS; bloco de notas adaptado do Mira-NotePad (GPLv3), ver
// BlocoDeNotas.cs.
using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Text;
using BepInEx;

namespace KaioMods.Core
{
    internal sealed class ServidorConfig
    {
        public string Nome = "";
        public string Host = "";
        public int Porta;
        public bool Https;
        public bool UsarAoAbrir;
    }

    // Config escrita pelo launcher em Paths.ConfigPath/kaio-mods.json antes de
    // lancar o jogo. Parse manual e tolerante (sem Newtonsoft): campo ausente,
    // tipo errado ou arquivo quebrado cai no padrao seguro, nunca derruba o jogo.
    internal sealed class Configuracao
    {
        public int FpsLimite = 60;          // 0 = sem limite; senao 60/90/120
        public bool MostrarFps;
        public double EscalaResolucao = 1.0; // 1.0 / 0.85 / 0.7 / 0.5
        public string Qualidade = "original"; // baixa / media / alta / original
        public bool MenuKaio = true;
        public bool NotasLimparNoLobby = true; // igual ao launcher e ao Mira-NotePad original
        public ServidorConfig ServidorAtivo;  // null = servidor oficial
        public readonly List<string> ModsAtivos = new List<string>();

        public static string Arquivo => Path.Combine(Paths.ConfigPath, "kaio-mods.json");

        public static Configuracao Carregar()
        {
            var cfg = new Configuracao();
            try
            {
                if (!File.Exists(Arquivo)) return cfg;
                string json = File.ReadAllText(Arquivo);
                if (string.IsNullOrWhiteSpace(json)) return cfg;

                if (JsonManual.Numero(json, "fpsLimite", out double fps)) cfg.FpsLimite = NormalizarFps((int)Math.Round(fps));
                if (JsonManual.Booleano(json, "mostrarFps", out bool mf)) cfg.MostrarFps = mf;
                if (JsonManual.Numero(json, "escalaResolucao", out double esc)) cfg.EscalaResolucao = NormalizarEscala(esc);
                if (JsonManual.Texto(json, "qualidade", out string q)) cfg.Qualidade = NormalizarQualidade(q);
                if (JsonManual.Booleano(json, "menuKaio", out bool mk)) cfg.MenuKaio = mk;
                if (JsonManual.Booleano(json, "notasLimparNoLobby", out bool nl)) cfg.NotasLimparNoLobby = nl;

                cfg.ModsAtivos.Clear();
                cfg.ModsAtivos.AddRange(JsonManual.ListaDeTextos(json, "modsAtivos"));

                string servidor = JsonManual.Objeto(json, "servidorAtivo");
                if (servidor != null)
                {
                    var s = new ServidorConfig();
                    if (JsonManual.Texto(servidor, "nome", out string nome)) s.Nome = nome.Trim();
                    if (JsonManual.Texto(servidor, "host", out string host)) s.Host = LimparHost(host);
                    if (JsonManual.Numero(servidor, "porta", out double porta)) s.Porta = (int)Math.Round(porta);
                    if (JsonManual.Booleano(servidor, "https", out bool https)) s.Https = https;
                    if (JsonManual.Booleano(servidor, "usarAoAbrir", out bool usar)) s.UsarAoAbrir = usar;
                    if (s.Host.Length > 0 && s.Porta > 0 && s.Porta <= 65535)
                    {
                        if (s.Nome.Length == 0) s.Nome = "Kaio";
                        cfg.ServidorAtivo = s;
                    }
                }
            }
            catch (Exception e)
            {
                Plugin.Registro?.LogWarning("[kaio] config ilegivel, usando padroes: " + e.Message);
                return new Configuracao();
            }
            return cfg;
        }

        // Reescreve o JSON inteiro a partir do modelo (o menu usa isto ao mudar
        // FPS/resolucao/qualidade). Servidor e mods sao preservados porque vivem
        // no modelo; campos desconhecidos que o launcher tenha posto sao perdidos.
        public void Salvar()
        {
            try
            {
                var sb = new StringBuilder();
                sb.Append("{\n");
                sb.Append("  \"fpsLimite\": ").Append(FpsLimite).Append(",\n");
                sb.Append("  \"mostrarFps\": ").Append(MostrarFps ? "true" : "false").Append(",\n");
                sb.Append("  \"escalaResolucao\": ").Append(EscalaResolucao.ToString("0.##", CultureInfo.InvariantCulture)).Append(",\n");
                sb.Append("  \"qualidade\": ").Append(JsonManual.Citar(Qualidade)).Append(",\n");
                sb.Append("  \"menuKaio\": ").Append(MenuKaio ? "true" : "false").Append(",\n");
                sb.Append("  \"notasLimparNoLobby\": ").Append(NotasLimparNoLobby ? "true" : "false").Append(",\n");
                if (ServidorAtivo == null)
                {
                    sb.Append("  \"servidorAtivo\": null,\n");
                }
                else
                {
                    sb.Append("  \"servidorAtivo\": {\n");
                    sb.Append("    \"nome\": ").Append(JsonManual.Citar(ServidorAtivo.Nome)).Append(",\n");
                    sb.Append("    \"host\": ").Append(JsonManual.Citar(ServidorAtivo.Host)).Append(",\n");
                    sb.Append("    \"porta\": ").Append(ServidorAtivo.Porta).Append(",\n");
                    sb.Append("    \"https\": ").Append(ServidorAtivo.Https ? "true" : "false").Append(",\n");
                    sb.Append("    \"usarAoAbrir\": ").Append(ServidorAtivo.UsarAoAbrir ? "true" : "false").Append('\n');
                    sb.Append("  },\n");
                }
                sb.Append("  \"modsAtivos\": [");
                for (int i = 0; i < ModsAtivos.Count; i++)
                {
                    if (i > 0) sb.Append(", ");
                    sb.Append(JsonManual.Citar(ModsAtivos[i]));
                }
                sb.Append("]\n}\n");

                Directory.CreateDirectory(Paths.ConfigPath);
                string tmp = Arquivo + ".tmp";
                File.WriteAllText(tmp, sb.ToString());
                File.Move(tmp, Arquivo, true);
            }
            catch (Exception e)
            {
                Plugin.Registro?.LogWarning("[kaio] nao consegui salvar a config: " + e.Message);
            }
        }

        public static int NormalizarFps(int fps)
        {
            if (fps <= 0) return 0;
            if (fps < 75) return 60;
            if (fps < 105) return 90;
            return 120;
        }

        public static double NormalizarEscala(double escala)
        {
            double[] opcoes = { 1.0, 0.85, 0.7, 0.5 };
            double melhor = 1.0, distancia = double.MaxValue;
            foreach (double o in opcoes)
            {
                double d = Math.Abs(o - escala);
                if (d < distancia) { distancia = d; melhor = o; }
            }
            return melhor;
        }

        public static string NormalizarQualidade(string qualidade)
        {
            string q = (qualidade ?? "").Trim().ToLowerInvariant()
                .Replace("á", "a").Replace("é", "e").Replace("í", "i");
            return q == "baixa" || q == "media" || q == "alta" ? q : "original";
        }

        static string LimparHost(string host)
        {
            string h = (host ?? "").Trim();
            if (h.StartsWith("https://", StringComparison.OrdinalIgnoreCase)) h = h.Substring(8);
            else if (h.StartsWith("http://", StringComparison.OrdinalIgnoreCase)) h = h.Substring(7);
            return h.TrimEnd('/');
        }
    }

    // Leitor JSON minimo: acha "chave": valor e interpreta so o tipo pedido.
    // Nao e um parser completo - e tolerante de proposito para esta config.
    internal static class JsonManual
    {
        static int InicioDoValor(string json, string chave)
        {
            string alvo = "\"" + chave + "\"";
            int i = json.IndexOf(alvo, StringComparison.Ordinal);
            if (i < 0) return -1;
            i += alvo.Length;
            while (i < json.Length && char.IsWhiteSpace(json[i])) i++;
            if (i >= json.Length || json[i] != ':') return -1;
            i++;
            while (i < json.Length && char.IsWhiteSpace(json[i])) i++;
            return i < json.Length ? i : -1;
        }

        public static bool Numero(string json, string chave, out double valor)
        {
            valor = 0;
            int i = InicioDoValor(json, chave);
            if (i < 0) return false;
            int fim = i;
            while (fim < json.Length && (char.IsDigit(json[fim]) || json[fim] == '-' || json[fim] == '+' || json[fim] == '.' || json[fim] == 'e' || json[fim] == 'E')) fim++;
            if (fim == i) return false;
            return double.TryParse(json.Substring(i, fim - i), NumberStyles.Float, CultureInfo.InvariantCulture, out valor);
        }

        public static bool Booleano(string json, string chave, out bool valor)
        {
            valor = false;
            int i = InicioDoValor(json, chave);
            if (i < 0) return false;
            if (string.Compare(json, i, "true", 0, 4, StringComparison.OrdinalIgnoreCase) == 0) { valor = true; return true; }
            if (string.Compare(json, i, "false", 0, 5, StringComparison.OrdinalIgnoreCase) == 0) { valor = false; return true; }
            return false;
        }

        public static bool Texto(string json, string chave, out string valor)
        {
            valor = null;
            int i = InicioDoValor(json, chave);
            if (i < 0 || json[i] != '"') return false;
            valor = LerTexto(json, ref i);
            return valor != null;
        }

        // Sub-objeto { ... } da chave, ou null se for null/ausente.
        public static string Objeto(string json, string chave)
        {
            int i = InicioDoValor(json, chave);
            if (i < 0 || json[i] != '{') return null;
            int fim = FimBalanceado(json, i, '{', '}');
            return fim < 0 ? null : json.Substring(i, fim - i + 1);
        }

        public static List<string> ListaDeTextos(string json, string chave)
        {
            var lista = new List<string>();
            int i = InicioDoValor(json, chave);
            if (i < 0 || json[i] != '[') return lista;
            int fim = FimBalanceado(json, i, '[', ']');
            if (fim < 0) return lista;
            i++;
            while (i < fim)
            {
                if (json[i] == '"')
                {
                    string s = LerTexto(json, ref i);
                    if (s != null && s.Trim().Length > 0) lista.Add(s.Trim());
                }
                else i++;
            }
            return lista;
        }

        static int FimBalanceado(string json, int inicio, char abre, char fecha)
        {
            int nivel = 0;
            bool emTexto = false;
            for (int i = inicio; i < json.Length; i++)
            {
                char c = json[i];
                if (emTexto)
                {
                    if (c == '\\') i++;
                    else if (c == '"') emTexto = false;
                }
                else if (c == '"') emTexto = true;
                else if (c == abre) nivel++;
                else if (c == fecha && --nivel == 0) return i;
            }
            return -1;
        }

        // Le uma string JSON a partir da aspa inicial; avanca i para depois dela.
        static string LerTexto(string json, ref int i)
        {
            if (i >= json.Length || json[i] != '"') return null;
            i++;
            var sb = new StringBuilder();
            while (i < json.Length)
            {
                char c = json[i++];
                if (c == '"') return sb.ToString();
                if (c == '\\' && i < json.Length)
                {
                    char e = json[i++];
                    switch (e)
                    {
                        case 'n': sb.Append('\n'); break;
                        case 'r': sb.Append('\r'); break;
                        case 't': sb.Append('\t'); break;
                        case 'b': sb.Append('\b'); break;
                        case 'f': sb.Append('\f'); break;
                        case 'u':
                            if (i + 4 <= json.Length &&
                                int.TryParse(json.Substring(i, 4), NumberStyles.HexNumber, CultureInfo.InvariantCulture, out int codigo))
                            {
                                sb.Append((char)codigo);
                                i += 4;
                            }
                            break;
                        default: sb.Append(e); break; // \" \\ \/ e o resto
                    }
                }
                else sb.Append(c);
            }
            return null; // aspa nao fechada
        }

        public static string Citar(string texto)
        {
            var sb = new StringBuilder("\"");
            foreach (char c in texto ?? "")
            {
                switch (c)
                {
                    case '"': sb.Append("\\\""); break;
                    case '\\': sb.Append("\\\\"); break;
                    case '\n': sb.Append("\\n"); break;
                    case '\r': sb.Append("\\r"); break;
                    case '\t': sb.Append("\\t"); break;
                    default:
                        if (c < ' ') sb.Append("\\u").Append(((int)c).ToString("x4", CultureInfo.InvariantCulture));
                        else sb.Append(c);
                        break;
                }
            }
            return sb.Append('"').ToString();
        }
    }
}
