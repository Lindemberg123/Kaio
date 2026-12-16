# KaioCore — Kaio Mods (núcleo)

Plugin BepInEx IL2CPP embutido no launcher, id `br.com.kaio.core`, versão 1.1.0.
Implementação própria em C#, sem Harmony (tudo de `Update`/`OnGUI` num
`MonoBehaviour` `DontDestroyOnLoad`, padrão do CriCriServidor).

## O que faz

- **Config do launcher**: lê `BepInEx/config/kaio-mods.json` ao abrir (parse
  manual tolerante, sem Newtonsoft). Sem arquivo ou campo quebrado = padrão seguro.
- **FPS/resolução/qualidade**: `targetFrameRate` com vSync desligado quando há
  limite (alvo = `min(limite, Hz)` da tela quando a taxa é conhecida; sem limite
  = `-1` e vSync volta ao do jogo), contador de FPS medido (média de 0,5 s, só
  conta com o contador ligado), escala de resolução (85/70/50% pede tamanho
  menor; **100% não força nada — quem escolhe é o jogo**, porque forçar o painel
  inteiro num celular de entrada custava lag e calor) e qualidade
  baixa/média/alta/original. Reaplica a cada 5 s só o que mudou; a lista de
  resoluções da tela é lida uma vez e guardada. Sem promessa milagrosa:
  tela/sistema segurando em 60 Hz ou celular quente continuam mandando.
- **Menu KAIO no jogo** (IMGUI, botões grandes de toque, preto/verde neon +
  amarelo): botão flutuante `KAIO` no canto superior esquerdo; painel com
  mostrar FPS, limite (60/90/120/sem limite), resolução (100/85/70/50%),
  qualidade, bloco de notas, mods ativos e servidor atual. Mudança aplica na
  hora e salva de volta no `kaio-mods.json` (preservando servidor e mods;
  campos desconhecidos do launcher são perdidos na reescrita).
- **Bloco de notas** (adaptado do Mira-NotePad original, ver créditos):
  botão de caderninho no HUD (segunda fileira, abaixo do mapa), janela central
  estilo caderno pautado desenhada com sprites + TextMeshPro com a fonte do
  jogo — **nada de IMGUI**, fechado não desenha nada. Abas Notas Gerais e
  Suspeitos com botão lateral TROCAR (caderninho verde/ciano, como o SWITCH do
  original), teclado do Android ao abrir/tocar no papel, janela de 13 linhas,
  cursor piscando, nomes coloridos ao digitar (cores de crewmate, cargos
  vanilla e `sus`/`inocente`/`ventou`, regex compilada uma vez e só
  reprocessada quando o texto muda), modelos de um toque (`ventou:`,
  `tava com:`, `sus:`, `inocente:`, `task:`), fileira das 15 cores com modo
  SUS/INOCENTE, limpar aba, fecha ao abrir a reunião e limpa ao voltar pro
  lobby se `notasLimparNoLobby` (padrão ligado, como o original; o lobby vive
  na cena `OnlineGame`, detectado por `LobbyBehaviour` sem `ShipStatus`).
  Persiste em `BepInEx/config/kaio-notas.txt` (o original guardava só em
  memória), salva com debounce e o arquivo só é lido na primeira abertura.
  Só o que o jogador digita — nada automático sobre cargo ou posição.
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
CriCriOtimizacao já provaram no celular. O bloco de notas é **adaptado do
[Maxi0fc/Mira-NotePad](https://github.com/Maxi0fc/Mira-NotePad)** (GPLv3;
autor nos metadados: IdkImNeil, fonte neilmjain/TOUNotepad) para o jogo
vanilla atual, sem MiraAPI, sem Town of Us Mira, sem Reactor e sem Harmony:
botão no HUD, janela-caderno, botão lateral de trocar aba, 13 linhas,
cursor piscando, teclado Android, colorização por regex e limpar no lobby
vieram do original; cargos customizados, modificadores, auto-log de
feedback, botão "Jot Role" e o AssetBundle do prefab ficaram de fora
(dependiam de MiraAPI/TOU). Modificações marcadas em `src/BlocoDeNotas.cs`.

## Disclaimer

Mod não oficial, sem relação com a Innersloth. A 1.0.0 foi testada no
realme do Kaio (notepad IMGUI com lag, resolução forçada); a 1.1.0 compila
contra as refs, mas o caderno novo, o teclado e a posição do botão no HUD
precisam do teste dele no celular. Use por sua conta; servidor/região da
config é responsabilidade de quem configurou.
