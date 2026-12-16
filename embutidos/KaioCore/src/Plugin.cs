// Kaio Mods - nucleo (KaioCore) 1.0.0, GPL-3.0.
// Plugin BepInEx IL2CPP embutido no launcher (fork do CriCri-Mods/Fusion Core).
// Faz: config do launcher (kaio-mods.json), FPS/resolucao/qualidade, menu KAIO
// no jogo, bloco de notas manual e regiao/servidor da config.
// Sem Harmony: tudo roda de Update/OnGUI de um MonoBehaviour DontDestroyOnLoad,
// padrao do CriCriServidor (no Android, mensagem Unity sempre dispara).
// Creditos GPL: CriCri-Mods/Fusion Core; Maxi0fc/Mira-NotePad (GPLv3) so pela
// ideia das funcoes do bloco de notas - implementacao propria, nada copiado.
using System;
using BepInEx;
using BepInEx.Unity.IL2CPP;
using Il2CppInterop.Runtime.Injection;
using UnityEngine;

namespace KaioMods.Core
{
    [BepInPlugin(Id, "Kaio Mods - núcleo", Versao)]
    public sealed class Plugin : BasePlugin
    {
        public const string Id = "br.com.kaio.core";
        public const string Versao = "1.0.0";
        internal static BepInEx.Logging.ManualLogSource Registro;

        public override void Load()
        {
            Registro = Log;
            try
            {
                ClassInjector.RegisterTypeInIl2Cpp<KaioNucleo>();
                var objeto = new GameObject("KaioCore");
                UnityEngine.Object.DontDestroyOnLoad(objeto);
                objeto.hideFlags = HideFlags.HideAndDontSave;
                objeto.AddComponent<KaioNucleo>();
                Log.LogInfo("Kaio Mods - nucleo " + Versao + " carregado");
            }
            catch (Exception e)
            {
                Log.LogError("[kaio] nao consegui iniciar: " + e.GetType().Name + ": " + e.Message);
            }
        }
    }
}
