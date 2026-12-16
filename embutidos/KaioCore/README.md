# KaioCore — Kaio Mods (núcleo)

Plugin BepInEx IL2CPP embutido no launcher, id `br.com.kaio.core`, versão 1.0.0.
Implementação própria em C#, sem Harmony (tudo de `Update`/`OnGUI` num
`MonoBehaviour` `DontDestroyOnLoad`, padrão do CriCriServidor).

## O que faz

- **Config do launcher**: lê `BepInEx/config/kaio-mods.json` ao abrir (parse
  manual tolerante, sem Newtonsoft). Sem arquivo ou campo quebrado = padrão seguro.
- **FPS/resolução/qualidade**: `targetFrameRate` com vSync desligado quando há
  limite (alvo = `min(limite, Hz)` da tela quando a taxa é conhecida; sem limite
  = `-1` e vSync volta ao do jogo), contador de FPS medido (média de 0,5 s),
  escala de resolução sobre o tamanho nativo do painel mantendo a proporção
  (máx. 6 pedidos por alvo/cena, sem loop) e qualidade baixa/média/alta/original.
  Reaplica a cada 2 s porque o jogo pode resetar valores. Sem promessa
  milagrosa: tela/sistema segurando em 60 Hz ou celular quente continuam mandando.
- **Menu KAIO no jogo** (IMGUI, botões grandes de toque, preto/verde neon +
  amarelo): botão flutuante `KAIO` no canto superior esquerdo; painel com
  mostrar FPS, limite (60/90/120/sem limite), resolução (100/85/70/50%),
  qualidade, bloco de notas, mods ativos e servidor atual. Mudança aplica na
  hora e salva de volta no `kaio-mods.json` (preservando servidor e mods;
  campos desconhecidos do launcher são perdidos na reescrita).
- **Bloco de notas**: abas Geral e Suspeitos, botão Editar abre o teclado do
  Android (`TouchScreenKeyboard`) e sincroniza, modelos de um toque
  (`ventou:`, `tava com:`, `sus:`, `inocente:`, `task:`, `morreu:`), fileira
  das 15 cores (com modo SUS/INOCENTE, acrescenta `sus: Vermelho` etc. na aba
  Suspeitos), Limpar aba, limpar automático ao entrar no lobby se
  `notasLimparNoLobby` (o lobby do Among Us não é cena separada — vive na cena
  `OnlineGame`; a entrada é detectada por `LobbyBehaviour` sem `ShipStatus`,
  mais a cena `Lobby` se existir). Persiste em `BepInEx/config/kaio-notas.txt`
  (duas seções). Só o que o jogador digita — nada automático sobre cargo ou
  posição de ninguém.
- **Região/servidor**: se `servidorAtivo` estiver na config, no `MainMenu`
  acrescenta/atualiza a região via `StaticHttpRegionInfo` +
  `AddOrUpdateRegion` (endereço e porta conferidos contra a região salva) e
  seleciona com `SetRegion` se `usarAoAbrir`. As regiões oficiais ficam.

## Config (`kaio-mods.json`)

```json
{
  "fpsLimite": 60,
  "mostrarFps": false,
  "escalaResolucao": 1.0,
  "qualidade": "original",
  "menuKaio": true,
  "notasLimparNoLobby": false,
  "servidorAtivo": null,
  "modsAtivos": []
}
```

- `fpsLimite`: `0` = sem limite, ou `60`/`90`/`120` (outro valor é ajustado p/ o mais perto)
- `escalaResolucao`: `1.0`/`0.85`/`0.7`/`0.5`
- `qualidade`: `"baixa"`/`"media"`/`"alta"`/`"original"` (alta = restaura o do jogo)
- `servidorAtivo`: `null` ou `{ "nome", "host", "porta", "https", "usarAoAbrir" }`

## Compilar

Precisa das refs de um celular com BepInEx IL2CPP (pastas `core/` e `interop/`):

```sh
dotnet build embutidos/KaioCore/KaioCore.csproj -c Release -p:RefsDir=<pasta BepInEx>
```

Sem `-p:RefsDir`, usa as refs do workspace (`metavibora/refs/...`), só para
compilar aqui. A DLL final fica em `embutidos/KaioCore/KaioCore.dll`.

## Créditos e licença

GPL-3.0, como o resto do repositório. Fork do CriCri-Mods / Fusion Core
(GPL-3.0) — padrões de região e FPS seguem o que o CriCriServidor e o
CriCriOtimizacao já provaram no celular. Bloco de notas inspirado nas
funções do [Maxi0fc/Mira-NotePad](https://github.com/Maxi0fc/Mira-NotePad)
(GPLv3): abas e limpar no lobby; implementação própria, nenhum código copiado.

## Disclaimer

Mod não oficial, sem relação com a Innersloth. Não testado no jogo ainda —
compila contra as refs, mas menu, teclado, resolução e região precisam de
teste no celular. Use por sua conta; servidor/região da config é
responsabilidade de quem configurou.
