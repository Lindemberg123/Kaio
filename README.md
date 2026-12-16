# Kaio Mods

Launcher de mods de Among Us para Android, do Kaio. Ele abre o Among Us que você já
instalou da Play Store (`com.innersloth.spacemafia`) com os mods carregados — o jogo
em si nunca é alterado nem copiado.

É um fork do [CriCri Mods](https://github.com/Cricri124/CriCri-Mods) (do CriCri),
que por sua vez é um fork do [Fusion Core](https://github.com/All-Of-Us-Mods/FusionCore)
(da All Of Us). Licença GNU GPL v3, igual aos originais (veja `LICENSE`).
Projeto de fã, sem afiliação com a Innersloth LLC nem com o CriCri/CRICRI BR.

## O que tem dentro

| Peça | Onde | O que faz |
|---|---|---|
| Kaio Otimização + Menu + Notas | `embutidos/KaioCore` | FPS, menu KAIO no jogo, bloco de notas e região/servidor |
| Metavíbola | DLL embutida (vem desligada) | Cargo de impostor: Metamorfo + Víbora, pra sala privada com amigos |
| Meus mods | tela no app | Importar seus próprios arquivos `.dll` |
| Servidores | tela no app | Cadastrar regiões/servidores personalizados |
| Otimização | tela no app | Configurar FPS, resolução e qualidade |

## Como usar

1. Instale o Among Us da Play Store e depois o APK do Kaio Mods.
2. Abra o Kaio Mods: ele já começa a **preparar os mods em segundo plano**
   (aparece "Preparando mods… X%" acima do botão) enquanto você navega em
   Meus mods/Servidores/Otimização. Aperte **JOGAR** quando quiser: se já
   preparou, entra direto; se ainda está preparando, a tela de carregamento
   mostra o progresso e o jogo abre sozinho quando ficar pronto. Enquanto
   prepara, também dá pra tocar em **Jogar sem mods agora** e entrar no
   Among Us puro — mas os mods só entram fechando o jogo e abrindo pelo
   Kaio Mods (veja abaixo por quê).
3. Dentro do jogo, o botão **KAIO** no canto superior esquerdo abre o painel:
   FPS, resolução, qualidade, bloco de notas, mods ativos e servidor atual.

### Por que a primeira vez demora?

Na primeira abertura, o BepInEx precisa gerar os arquivos de ligação com o
jogo (o "interop") a partir do Among Us instalado — isso leva uns **2 minutos**,
uma vez só, e a tela avisa. Não feche o app durante essa primeira vez: se
fechar no meio, a geração recomeça na próxima abertura. Quando o Among Us
atualiza, a geração acontece de novo (também uma vez só). Nas aberturas
seguintes os arquivos já estão prontos e o jogo abre em segundos.

Tudo o que dá pra preparar antes (copiar os dados do jogo, descompactar as
peças, baixar o que falta, instalar os mods e conferir os arquivos) o app já
faz **em segundo plano assim que abre**, sem você precisar apertar JOGAR e
ficar olhando a tela. Só a geração do interop da primeira vez não tem como
adiantar: ela acontece dentro do processo do jogo, na abertura dele.

### Por que não dá pra ligar os mods no meio da partida?

Porque, sem root, o Android não deixa um app mexer dentro de outro app que já
está rodando. Os mods precisam nascer junto com o jogo: é o Kaio Mods que abre
o Among Us já com tudo carregado. Se você entrou no jogo puro (sem mods), não
tem como "injetar" depois sem fechar o jogo — e fechar no meio da partida
perde a partida. Por isso o caminho é: preparar em segundo plano no launcher,
apertar JOGAR e entrar uma vez só, já com as funções.

### Colocar uma .dll sua (Meus mods)

- Tela **Meus mods → IMPORTAR DLL** e escolha o arquivo no seletor do Android.
- A DLL entra ativada; dá pra desligar ou excluir na mesma tela. No próximo JOGAR
  ela é copiada para `BepInEx/plugins` junto dos mods embutidos.
- **DLL é código**: ela roda dentro do jogo com acesso ao celular. Só importe de
  quem você confia. O app confere só o formato (extensão, cabeçalho MZ, até 50 MB),
  não a segurança. Nada é baixado automaticamente.
- Se o nome colidir com um mod embutido, o embutido vence e a sua é ignorada.
- DLLs importadas ficam em `Android/data/br.com.kaio.mods/files/meus-mods/` e
  somem se você desinstalar o app.

### Adicionar um servidor/região (Servidores)

- Tela **Servidores → adicionar**: nome, host/IP, porta, HTTPS sim/não e se quer
  entrar nele ao abrir o jogo. Escolha qual região fica ativa (ou "oficiais").
- No próximo JOGAR, o mod KaioCore escreve essa região na lista do jogo
  (`StaticHttpRegionInfo` + `AddOrUpdateRegion`); as regiões oficiais continuam lá.
- O servidor precisa ser compatível com o Among Us (por exemplo um servidor
  privado seu). Nenhum servidor de terceiros vem pré-cadastrado.
- A config vai para `BepInEx/config/kaio-mods.json`, escrita pelo launcher antes
  de lançar o jogo; o mod lê ao abrir.

### Otimização de FPS (sem milagre)

- **Limite de FPS** 60/90/120/sem limite: o mod desliga o vSync e pede o alvo ao
  jogo, respeitando os Hz da tela. FPS acima dos Hz do painel não aparece.
- **Contador de FPS**: só mostra o número medido; não muda o desempenho.
- **Escala de resolução** 100/85/70/50%: menor = mais FPS e imagem mais borrada.
  100% não força nada (quem escolhe é o jogo) — forçar o painel inteiro custava
  lag num celular de entrada.
- **Qualidade** baixa/média/alta/original: anti-aliasing, textura (mipmap),
  sombras e luzes. Among Us é leve, então a diferença costuma ser pequena.
- Dá pra mudar tudo na tela **Otimização** do app ou no menu KAIO dentro do jogo.

### Bloco de notas

Adaptado do [Mira-NotePad](https://github.com/Maxi0fc/Mira-NotePad) original
(GPLv3) pra versão atual do jogo, sem MiraAPI e sem Town of Us: botão de
caderninho no HUD, janela estilo caderno pautado, abas **Notas Gerais** e
**Suspeitos** com botão de trocar, teclado do celular, nomes coloridos ao
digitar (cores, cargos, sus/inocente), modelos de um toque, cores pra marcar
sus/inocente rápido e limpeza automática ao voltar pro lobby (configurável).
É só o que você digita — nada é revelado automaticamente sobre cargo ou
posição de ninguém.

## Compilar no GitHub (jeito fácil)

1. Suba este projeto para um repositório seu no GitHub.
2. Abra a aba **Actions** do repositório. A compilação roda sozinha a cada
   push na `main`/`master`, ou aperte **Run workflow** em
   "Compilar APK Kaio Mods" para compilar na hora.
3. Quando terminar (sinal verde), abra a execução e baixe o artifact
   **kaio-mods-apk** — dentro dele está o `fusionApp-debug.apk`.
4. Passe o APK pro celular e instale (é APK debug, assinado com chave de teste).
5. Se você criar uma tag tipo `v1.0.0`, o APK também sai numa **Release**.

O workflow instala JDK, Android SDK (platform 37, cmake, NDK) e .NET, e compila
com downloads em runtime liberados. O mod `KaioCore.dll` já vai compilado
(guardado em base64, veja a pasta `binarios/` abaixo), porque recompilar ele
precisa dos assemblies interop do celular.

### Por que existe a pasta `binarios/`?

Este repositório só guarda arquivos de texto (UTF-8) — o push é feito por uma
ferramenta que não aceita binários. Então os arquivos binários do projeto
ficam assim:

- **Grandes e idênticos ao upstream** (os zips do .NET/BepInEx, as bibliotecas
  nativas `.so`, o `gradle-wrapper.jar` e as imagens de login, ~48 MB no
  total): **não sobem** neste repo. No build, o script
  `ferramentas/restaurar-binarios.sh` baixa cada um do repositório
  [Cricri124/CriCri-Mods](https://github.com/Cricri124/CriCri-Mods) num commit
  fixado (`799ab53dab9d4d93469ddde17ae4b88c14a93cae`). A lista está em
  `binarios/upstream.txt`.
- **Pequenos e próprios do Kaio** (`KaioCore.dll`, `Metavibora.dll`, ícone do
  app e mockups): guardados como texto base64 em `binarios/<caminho>.b64`
  (por exemplo `binarios/fusionApp/src/main/assets/mods/KaioCore.dll.b64`) e
  decodificados para o caminho original antes do build.

Nos dois casos, o SHA-256 de cada arquivo restaurado é conferido contra
`binarios/hashes.txt`; se algo não bater, o build para. Pra compilar na mão
fora do GitHub, rode `bash ferramentas/restaurar-binarios.sh` uma vez depois
de clonar (precisa de rede pros arquivos do upstream) — o `compilar-apk.sh`
já chama ele sozinho se os binários estiverem faltando.

Se você recompilar o KaioCore ou trocar o ícone, regenere o `.b64`
correspondente (`base64 -w 76 arquivo > binarios/<caminho>.b64`) e atualize o
hash dele em `binarios/hashes.txt` (e em `assets/mods/mods.json`, no caso da
DLL).

## Compilar no seu computador

APK (precisa de JDK 17, Android SDK platform 37 + build-tools 37 + cmake 3.22.1
+ NDK 27, e rede na primeira vez para o Gradle baixar as dependências):

```
./compilar-apk.sh
# ou: gradlew :fusionApp:assembleDebug -PkaioPermitirDownloads=true
```

`-PkaioPermitirDownloads=true` libera o download em runtime da libunity sem cortes
e das bibliotecas Unity do `FusionCore.UnityDependencies`, como no Fusion Core
original. Sem isso nada é baixado e alguns mods podem não funcionar.

Mod KaioCore (C#, contra os assemblies interop que o BepInEx gera no celular):

```
dotnet build embutidos/KaioCore/KaioCore.csproj -c Release -p:RefsDir=<pasta BepInEx>
```

Depois de recompilar o mod, copie a DLL para `fusionApp/src/main/assets/mods/`,
atualize o `sha256` dela em `assets/mods/mods.json` — o app recusa mod embutido
cujo hash não bate com o catálogo — e regenere o `.b64` e o hash em
`binarios/` (veja "Por que existe a pasta `binarios/`?" acima).

Antes de distribuir o APK, preencha o endereço do código-fonte (GPL):
`-PkaioSourceUrl=https://...` na compilação.

## Créditos

- [Fusion Core](https://github.com/All-Of-Us-Mods/FusionCore) e BepInExFusion — All Of Us
- [CriCri Mods](https://github.com/Cricri124/CriCri-Mods) — CriCri (base deste fork;
  servidor, chave de conta e catálogo remoto do CriCri foram removidos)
- [Mira-NotePad](https://github.com/Maxi0fc/Mira-NotePad) — Maxi0fc / IdkImNeil (bloco de notas adaptado dele, GPLv3)
- BepInEx, Il2CppInterop, HarmonyX e demais peças: veja `assets/legal/TERCEIROS.txt`

Este projeto não é afiliado ao Among Us nem à Innersloth LLC, e o conteúdo dele
não é endossado nem patrocinado pela Innersloth LLC. Partes dos materiais aqui
são propriedade da Innersloth LLC. © Innersloth LLC.
