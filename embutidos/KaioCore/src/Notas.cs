// Kaio Mods - nucleo (KaioCore), GPL-3.0. Implementacao propria.
// Persistencia das notas (o original guardava so em memoria; aqui fica em
// arquivo). Janela adaptada do Mira-NotePad (GPLv3): ver BlocoDeNotas.cs.
// So guarda o que o jogador digita - nada automatico sobre cargo, posicao
// ou qualquer informacao de outro jogador.
using System;
using System.IO;
using BepInEx;

namespace KaioMods.Core
{
    internal sealed class Notas
    {
        public string Geral = "";
        public string Suspeitos = "";
        public bool Sujo; // mudou e ainda nao salvou

        const string MarcaGeral = "===KAIO-GERAL===";
        const string MarcaSuspeitos = "===KAIO-SUSPEITOS===";

        public static string Arquivo => Path.Combine(Paths.ConfigPath, "kaio-notas.txt");

        public static Notas Carregar()
        {
            var notas = new Notas();
            try
            {
                if (!File.Exists(Arquivo)) return notas;
                string texto = File.ReadAllText(Arquivo).Replace("\r\n", "\n");
                int iSus = texto.IndexOf("\n" + MarcaSuspeitos, StringComparison.Ordinal);
                if (iSus < 0)
                {
                    // Arquivo sem marcas (editado na mao): tudo vai para Geral.
                    notas.Geral = texto.StartsWith(MarcaGeral + "\n", StringComparison.Ordinal)
                        ? texto.Substring(MarcaGeral.Length + 1) : texto;
                    return notas;
                }
                string parteGeral = texto.Substring(0, iSus);
                notas.Geral = parteGeral.StartsWith(MarcaGeral + "\n", StringComparison.Ordinal)
                    ? parteGeral.Substring(MarcaGeral.Length + 1) : parteGeral;
                string resto = texto.Substring(iSus + 1 + MarcaSuspeitos.Length);
                notas.Suspeitos = resto.StartsWith("\n", StringComparison.Ordinal) ? resto.Substring(1) : resto;
            }
            catch (Exception e)
            {
                Plugin.Registro?.LogWarning("[kaio] notas ilegiveis, comecando vazio: " + e.Message);
            }
            return notas;
        }

        public void Salvar()
        {
            try
            {
                Directory.CreateDirectory(Paths.ConfigPath);
                File.WriteAllText(Arquivo,
                    MarcaGeral + "\n" + (Geral ?? "") + "\n" + MarcaSuspeitos + "\n" + (Suspeitos ?? ""));
                Sujo = false;
            }
            catch (Exception e)
            {
                Plugin.Registro?.LogWarning("[kaio] nao consegui salvar as notas: " + e.Message);
            }
        }

        public void LimparTudo()
        {
            Geral = "";
            Suspeitos = "";
            Sujo = true;
            Salvar();
        }

        // Acrescenta comecando linha nova se precisar (modelos e cores).
        public static string Acrescentar(string atual, string trecho)
        {
            atual = atual ?? "";
            if (atual.Length > 0 && !atual.EndsWith("\n", StringComparison.Ordinal)) atual += "\n";
            return atual + trecho;
        }
    }
}
