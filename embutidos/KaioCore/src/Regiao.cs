// Kaio Mods - nucleo (KaioCore), GPL-3.0. Implementacao propria seguindo o
// padrao provado do CriCriServidor: StaticHttpRegionInfo + AddOrUpdateRegion
// no MainMenu, so acrescenta a regiao (as oficiais ficam).
using System;
using Il2CppInterop.Runtime.InteropTypes.Arrays;
using UnityEngine.SceneManagement;

namespace KaioMods.Core
{
    internal sealed class Regiao
    {
        bool _feito;
        float _proxTentativa;

        // Chamado do Update. Tenta de 1 em 1 segundo ate o MainMenu estar
        // pronto e a regiao entrar; depois nao mexe mais nesta abertura.
        public void Atualizar(Configuracao cfg, float agora)
        {
            if (_feito || cfg.ServidorAtivo == null) return;
            if (agora < _proxTentativa) return;
            _proxTentativa = agora + 1f;
            try { Garantir(cfg.ServidorAtivo); }
            catch (Exception e)
            {
                Plugin.Registro?.LogWarning("[kaio] regiao: " + e.GetType().Name + ": " + e.Message);
                _feito = true; // nao ficar tentando/logando para sempre
            }
        }

        void Garantir(ServidorConfig servidor)
        {
            if (SceneManager.GetActiveScene().name != "MainMenu") return;
            if (!DestroyableSingleton<ServerManager>.InstanceExists) return;
            var servidores = DestroyableSingleton<ServerManager>.Instance;
            string endereco = (servidor.Https ? "https://" : "http://") + servidor.Host;

            // Ja existe com este nome? So aceita se endereco e porta forem os
            // da config; senao atualiza (regiao salva antiga nao pode mandar
            // o login para outro lugar).
            var regioes = servidores.AvailableRegions;
            if (regioes != null)
                for (int i = 0; i < regioes.Length; i++)
                {
                    var existente = regioes[i];
                    if (existente == null || existente.Name != servidor.Nome) continue;
                    var salvos = existente.Servers;
                    bool certa = salvos != null && salvos.Length > 0 && salvos[0] != null
                        && salvos[0].Port == servidor.Porta
                        && salvos[0].Ip != null
                        && string.Equals(salvos[0].Ip.TrimEnd('/'), endereco, StringComparison.OrdinalIgnoreCase);
                    if (certa)
                    {
                        if (servidor.UsarAoAbrir &&
                            (servidores.CurrentRegion == null || servidores.CurrentRegion.Name != servidor.Nome))
                            servidores.SetRegion(existente);
                        _feito = true;
                        return;
                    }
                    break;
                }

            bool estavaNela = servidores.CurrentRegion != null && servidores.CurrentRegion.Name == servidor.Nome;
            var lista = new Il2CppReferenceArray<ServerInfo>(new[]
            {
                new ServerInfo("http-1", endereco, (ushort)servidor.Porta, false)
            });
            var regiao = new StaticHttpRegionInfo(servidor.Nome, StringNames.NoTranslation, servidor.Host, lista, null);
            servidores.AddOrUpdateRegion(regiao.Cast<IRegionInfo>());
            if (servidor.UsarAoAbrir || estavaNela) servidores.SetRegion(regiao.Cast<IRegionInfo>());
            _feito = true;
            Plugin.Registro?.LogInfo("[kaio] regiao \"" + servidor.Nome + "\" (" + endereco + ":" + servidor.Porta + ") na lista" +
                (servidor.UsarAoAbrir ? " e selecionada" : ""));
        }
    }
}
