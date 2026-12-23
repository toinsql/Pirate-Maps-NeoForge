# Pirate Maps

Mod de cartografia para Minecraft Java 1.21.1 com NeoForge 21.1.248 e Java 21. [Plano aprovado](https://chatgpt.com/space/page_163493d057e48191b97bd8a4a69fffe8)

Para jogar, coloque `pirate_maps-1.1.11.jar` na pasta `mods` da instância, substituindo qualquer versão anterior do Pirate Maps. Em multijogador, instale a mesma versão no servidor e nos clientes. Sable, Create Aeronautics, Corpse e Open Parties and Claims são integrações opcionais.

[Baixar a versão 1.1.10](https://github.com/toinsql/Pirate-Maps-NeoForge/releases/tag/v1.1.10) · [Ver o litoral](docs/litoral.png)

[Ver os seis ícones em duas escalas](docs/icones.png)

[Contornos das regiões](docs/regioes.png) · [Carta de tesouro de teste em modo de leitura](docs/tesouro.png)

![Carta nas duas mãos](docs/maos.png)

[Carta inclinada](docs/inclinada.png) · [Carta na parede](docs/parede.png) · [Carta sobre lajes](docs/lajes.png)

![Florestas e relevo no Minecraft](docs/floresta.png)

## Anotar uma carta

Escolha a pena na lateral e clique onde o nome deve começar. Arraste a inscrição para reposicioná-la. A roda do mouse ou os botões **−** e **+** alternam entre seis tamanhos e redesenham a prévia na grade do mapa. **Enter** confirma e **Esc** cancela. Use **Shift + clique** para editar um nome existente.

![Escrita diretamente na carta](docs/escrita.png)

A ponta do alfinete marca a posição exata. Na carta sobre uma superfície, a haste e a cabeça colorida ficam em relevo.

![Alfinete em uma carta na parede](docs/alfinete.png)

## Compilar com Java 21

Para compilar sem depender da unidade F, rode o Gradle Wrapper na raiz do projeto com uma pasta de trabalho local.

```powershell
New-Item -ItemType Directory -Force build/local/tmp
.\gradlew.bat "-PpirateTestRoot=$PWD/build/local" build
```

No Linux ou macOS, use `mkdir -p build/local/tmp && ./gradlew -PpirateTestRoot="$PWD/build/local" build`. O JAR fica em `build/local/build/libs/`.

## Cartas da versão 1.1.4

O chão usa dez famílias de texturas em dois tons claros de sépia. Mato, flores, folhas, agulhas, samambaias, brejo, capim seco, areia, pedrinhas e neve variam conforme o bioma. Os detalhes aparecem abaixo das escarpas, das árvores e das casas. A densidade diminui ao afastar a carta.

![Amostras do chão por bioma](docs/solo.png)

O pergaminho usa gravuras em sépia, com copas arredondadas e escarpas calculadas a partir da altitude observada, ondas espaçadas e um segundo traço nas águas rasas. A prévia em primeira pessoa usa as mesmas gravuras da carta aberta e da colocada. Com a mão secundária livre, o jogador segura a carta pelas duas laterais. Olhe para baixo para ler. A seta acompanha sua posição e direção na dimensão da carta. Fora da área mapeada, ela fica junto à margem. A ponta de cada alfinete indica o ponto marcado, mesmo quando outra pessoa edita a carta. Com outro item na mão secundária, a carta fica de lado. As bordas rasgadas contornam a folha inteira, inclusive quando ela atravessa vários chunks na parede ou no chão. Cada quadrante tem 16 × 16 pixels na escala de detalhe. Na primeira abertura, cada pixel da carta ocupa 2 × 2 pixels da tela. Home enquadra a folha inteira. As margens combinam a célula central com as oito vizinhas para formar curvas. O traçado acompanha as coordenadas do mundo, inclusive na junção de folhas. As gravuras usam coordenadas do mundo e podem atravessar as divisões entre quadrantes. Cada espécie usa uma só gravura em tamanho nativo, inclusive nas árvores isoladas. Os carvalhos medem 9 × 9 pixels, os pinheiros 9 × 11 e as palmeiras 10 × 10. O encaixe segue a silhueta de cada espécie, com clareiras entre os grupos. Casas e estruturas têm prioridade sobre a vegetação, que tem prioridade sobre o terreno. Dentro de cada categoria, a gravura mais abaixo na carta tem preferência. Se houver conflito de posição ou de pixels visíveis, a gravura de prioridade menor fica de fora. As anotações do jogador permanecem sobre o mapa. A visão distante usa desenhos menores e, nas escalas mais afastadas, áreas de cor. As cartas já salvas ganham a arte nova quando o servidor as desenha novamente. O território, os textos e os recortes mantêm as coordenadas originais.

## Testes no Windows

```powershell
.\test-on-f.ps1 runClient
.\test-on-f.ps1 build
.\test-on-f.ps1 build -PpirateQa runGameTestServer
.\test-on-f.ps1 build -PpirateQa '-PpirateSableJar=C:\Projetos\Mod\PiratesWorldGen\run\mods\sable-neoforge-1.21.1-2.0.5.jar' runGameTestServer
.\test-on-f.ps1 build -PpirateQa '-PpirateCorpseJar=C:\Projetos\Mod\PiratesWorldGen\run\mods\corpse-neoforge-1.21.1-1.1.23.jar' runGameTestServer
```

`runClient` abre uma janela normal do Minecraft com o mod. `runGameTestServer` executa os testes automáticos sem abrir uma janela. O script direciona o Gradle, os arquivos temporários e os mundos de teste para `F:\PirateMaps-Test`. Use `-RunRoot F:\PirateMaps-Test\server-validation` para testar um build separado enquanto o cliente está aberto. Os relatórios ficam em `build\reports` e o log do servidor em `gametest\logs\latest.log`, sob a pasta de execução.

O teste visual usa um mundo descartável na pasta `client\saves` do perfil de teste. Passe o nome da pasta desse mundo para `pirateVisualQa`. O cliente abre cartas, desenha pela interface, importa um marcador, verifica a folha inteira nas lajes e na parede e compara formatos entre 1×1 e 360×180. As capturas ficam em `client\screenshots`. O log registra o tempo de abertura e carregamento, o FPS no momento da captura, o tamanho comprimido da carta, os bytes dos pacotes cartográficos antes da compressão da rede e o tamanho de uma cópia RGBA das texturas carregadas. O cliente fecha depois que todas as capturas forem gravadas.

```powershell
.\test-on-f.ps1 -RunRoot 'F:\PirateMaps-Test\server-validation' '-PpirateVisualQa=Pirate Visual QA' runClient
```

O teste `pirateScaleQa` compara 128, 256 e 512 blocos de terreno por bloco de papel na mesma costa, nos formatos 1×1, 2×7 e 4×2. Use um mundo descartável em `client-scale\saves`. As nove capturas ficam em `client-scale\screenshots` e o cliente fecha após gravá-las.

```powershell
.\test-on-f.ps1 -RunRoot 'F:\PirateMaps-Test\scale-validation' '-PpirateScaleQa=Costa Fixa QA' runClient
```

O teste `pirateLongMountQa` usa um mundo descartável em `client-long-mount\saves`. Execute o comando duas vezes no mesmo mundo. A primeira abertura monta a carta de 208×4, clica na ponta com o chunk de origem descarregado e salva. A segunda reabre a carta, retira o pergaminho pela ponta e confere o item devolvido e a limpeza do chunk de origem. As capturas ficam em `client-long-mount\screenshots`.

```powershell
.\test-on-f.ps1 -RunRoot 'F:\PirateMaps-Test\long-mount-validation' '-PpirateLongMountQa=Carta Longa Natural QA' runClient
```

Para testar a descoberta de estruturas e as tags dos biomas, selecione os JARs dos mods do cenário e suas dependências. Inclua Oh The Biomes We've Gone e Regions Unexplored para validar as gravuras dos dois. O comando abaixo seleciona a amostra básica de Alex’s Caves, Biomes O’ Plenty, Moog’s Voyager Structures, YUNG’s Better Ocean Monuments e as ruínas subaquáticas de Hopo.

```powershell
$worldgen = Get-ChildItem -LiteralPath 'C:\Projetos\Mod\PiratesWorldGen\run\mods' -File |
    Where-Object Name -Match '^(alexscaves-|citadel-|BiomesOPlenty-|GlitchCore-|TerraBlender-|MoogsVoyagerStructures-|MoogsStructureLib-|YungsApi-|YungsBetterOceanMonuments-|HopoBetterUnderwaterRuins-)'
.\test-on-f.ps1 -RunRoot 'F:\PirateMaps-Test\server-validation' -PpirateQa "-PpirateWorldgenJars=$($worldgen.FullName -join ';')" runGameTestServer
```

O teste de edição simultânea abre dois clientes NeoForge. Execute o primeiro comando e aguarde `multiplayer QA LISTEN` em `client-mp-host\logs\latest.log`. Execute o segundo em outro terminal. O roteiro confere os traços dos dois jogadores, o desfazer individual, a revogação ao vivo e a reabertura da carta após reiniciar o servidor. Cada cliente salva capturas na própria pasta `screenshots` e fecha ao concluir a sua etapa.

```powershell
.\test-on-f.ps1 -RunRoot 'F:\PirateMaps-Test\server-validation' -PpirateMultiplayerQa=host runClient
.\test-on-f.ps1 -RunRoot 'F:\PirateMaps-Test\biome-validation' -PpirateMultiplayerQa=guest runClient
```

Para verificar a integração no cliente, passe em `pirateWorldgenJars` os JARs do cenário e suas dependências, separados por `;`. No teste de terreno use os mods de biomas e estruturas. No de navios inclua Sable e Create Aeronautics com Create. O mundo descartável fica em `client\saves` sob `-RunRoot`.

Para testar só a montagem e desmontagem de navios no servidor, passe o JAR do Sable em `pirateSableJar` e os JARs de Create e Create Aeronautics em `pirateAeronauticsJars`. O teste coloca a carta antes de montar o navio, gira a embarcação e confere a posição da carta na desmontagem e após ler seus dados salvos.

No cliente, `pirateShipQa` seleciona um mundo descartável em `client-ship\saves`. A mira e o botão direito do Minecraft abrem a carta enquanto a embarcação se desloca e gira. O roteiro confere se o servidor associou a carta aberta ao pergaminho colocado, grava as capturas em `client-ship\screenshots` e fecha o cliente.

```powershell
$mods = 'C:\Projetos\Mod\PiratesWorldGen\run\mods'
$aeronautics = "$mods\create-1.21.1-6.0.10.jar;$mods\create-aeronautics-bundled-1.21.1-1.3.1.jar"
.\test-on-f.ps1 -RunRoot 'F:\PirateMaps-Test\sable-validation' "-PpirateSableJar=$mods\sable-neoforge-1.21.1-2.0.5.jar" "-PpirateAeronauticsJars=$aeronautics" '-PpirateShipQa=Carta de Bordo QA' runClient
```

O teste `pirateClaimsQa` seleciona um mundo descartável em `client-claims\saves`. O cliente verifica a colocação e a retirada de uma carta que atravessa o limite de um terreno do Open Parties and Claims, inclusive a tentativa de soltar a carta pelo bloco de apoio. O cliente salva o mundo e fecha ao concluir.

```powershell
.\test-on-f.ps1 -RunRoot 'F:\PirateMaps-Test\claims-validation' "-PpirateClaimsJar=$mods\open-parties-and-claims-neoforge-1.21.1-0.30.3.jar" '-PpirateClaimsQa=Carta e Territorio QA' runClient
```

```powershell
.\test-on-f.ps1 -RunRoot 'F:\PirateMaps-Test\biome-validation' "-PpirateWorldgenJars=$($worldgen.FullName -join ';')" '-PpirateVisualQa=Pirate Visual QA' runClient
```

## Como jogar

- Cerque uma bússola com oito papéis para criar uma carta náutica. A receita com papel, bússola e tinta também funciona. Leve tinta para registrar as regiões em sobrevivência. Mapas vanilla vazios e preenchidos viram cartas ao entrar no inventário. Isso inclui mapas encontrados em baús ou comprados de aldeões. Para pilhas, selecione o item com um espaço livre. A conversão guarda uma cópia da imagem original, da escala, da dimensão e dos destinos. Cada carta segue independente das outras cópias vanilla. Abra na mão com o botão direito ou use `M` enquanto carrega uma carta. Use `Home` para enquadrar a folha inteira.
- Fabrique o estojo com quatro couros e um lingote de cobre. Use o botão direito com o estojo na mão para guardar até nove cartas. Retire uma carta para usá-la.
- A carta começa a registrar o caminho ao ser carregada no inventário, mesmo antes de ser aberta. Cada quadrante cobre um chunk de 16×16 blocos. Uma bolsa de tinta revela 12 quadrantes novos. O caminho percorrido sem tinta fica pendente e aparece após reabastecer. Revisitar um quadrante revelado é gratuito. Os trajetos descobertos têm contorno nas bordas expostas.
- As tags dos biomas definem as gravuras da superfície. Por exemplo, os pântanos usam juncos, enquanto biomas de selva montanhosa misturam picos e palmeiras. Estruturas registradas são marcadas quando a linha de visão alcança uma peça.
- Mergulhar em água aberta continua registrando a superfície e permite descobrir naufrágios e ruínas visíveis. Cavernas inundadas seguem fora da cartografia.
- Com uma carta na mão, interaja com a mesa de cartografia. Arraste um canto para ampliar. Use `C` para copiar um retângulo, `X` para marcar os cantos do recorte com a tesoura ou `F` para preencher uma região. A prévia do corte mostra os degraus da grade e cada quadrante de 16×16 blocos passa inteiro para um dos pedaços. Use `Enter` para aplicar a seleção. Para unir pedaços, segure um em cada mão, abra a carta principal na mesa e pressione `J` com uma bola de slime no inventário.
- Agache e clique numa superfície plana para colocar a carta. Clique com o botão direito para abrir a carta colocada. Donos e editores podem retirá-la. A carta exibe o terreno da superfície com a mesma arte na mão, no chão e na parede.
- Cada trecho da carta colocada acompanha o chunk que o contém. A parte ao alcance pode ser aberta mesmo quando o chunk de origem está descarregado. Retirar a carta devolve um único item com todo seu conteúdo.
- Com Open Parties and Claims, a colocação e a retirada também respeitam a proteção de todos os chunks cobertos pela carta.
- Agache e clique com a carta em outro jogador para entregá-la e transferir a propriedade. Quem pegar uma carta dropada inicia uma posse temporária.
- Abra **Editores** no topo da carta para autorizar um jogador conectado ou revogar um editor. Quem controla a carta durante a posse temporária pode editar a lista. Guardar, colocar ou largar a carta antes do prazo devolve o controle e os editores ao dono original. Carregar a carta por mais de cinco minutos consolida a posse e as alterações na lista. Sair do servidor com a carta no inventário pausa a contagem.
- Use **Mostrar posição** com a carta na mão ou colocada ao alcance. Para autorizar a carta que outro jogador está segurando, interaja com ele de mão vazia. Pressione `H` para revogar de longe. Cópias e recortes precisam de novas autorizações.
- Com Sable instalado, a carta mostra os navios à vista de quem a consulta. O servidor verifica a dimensão, a área da carta e se há uma linha de visão livre até o casco, a até 96 blocos e 45° do centro da mira. A visão é recalculada periodicamente para cada jogador. Em cascos grandes, o servidor verifica uma amostra de pontos e pode deixar de detectar uma ponta muito pequena. A carta pode ser colocada no convés.
- Ao renascer, o jogador recebe uma bússola para a última morte. Com um corpo compatível, ela desaparece ao interagir com ele. Sem corpo, desaparece ao chegar perto do local. As marcas de morte ficam nos mapas que o jogador carregava e podem ser apagadas com o botão direito na tela.
- Use os ícones na lateral da carta para escolher alfinete, pincel ou pena. Leve a ferramenta no inventário e escolha a cor do alfinete ou do pincel na paleta. Um alfinete é usado por marca. A tinta da pena e o corante do pincel rendem várias ações. Use botão direito para apagar, Shift+clique para editar uma marca ou texto e Ctrl+Z/Y para desfazer ou refazer seus traços.
- Com a pena e tinta no inventário, use o carimbo para aplicar âncora, rosa dos ventos ou ondas. Use o ícone de X para marcar um tesouro e escrever a pista. Com as ferramentas recolhidas, qualquer leitor da carta pode clicar no X para ler a pista. Um recorte leva a pista com o quadrante que contém o centro do X.
- Com as ferramentas recolhidas, use **Importar marcador** e cole um código compartilhado pelo Xaero no formato `xaero-waypoint:…`. A posição precisa cair na folha e na dimensão certa. A cor vira o corante mais próximo da paleta de alfinetes. Cada importação usa um alfinete e tinta para escrever o nome em sobrevivência.

## Materiais em sobrevivência

Cada novo bloco de folha custa um papel. Uma bola de slime cola até quatro blocos adicionados na mesma operação. Copiar usa um papel por bloco de folha e uma bolsa de tinta para até quatro blocos. Reunir dois pedaços gasta uma bola de slime.

| Formato | Ampliar a partir de 1×1 | Copiar a folha inteira |
| --- | --- | --- |
| 2×7 | 13 papéis e 4 bolas de slime | 14 papéis e 4 bolsas de tinta |
| 4×2 | 7 papéis e 2 bolas de slime | 8 papéis e 2 bolsas de tinta |

Mapas travados, cartas com destinos especiais, cores personalizadas ou nome de item especial são de leitura. Você pode abrir e montar essas cartas, mas não desenhar, marcar, recortar ou juntar. Uma renomeação simples na bigorna não trava um mapa comum.

Em sobrevivência, a pena e os nomes dos alfinetes compartilham um saldo de 72 caracteres por bolsa de tinta. Cada carimbo custa seis unidades. O corante do pincel dura mais em traços curtos e finos. Renomear um alfinete conserva a cor escolhida e retirar a marca devolve o alfinete.

## Pacotes de recursos

Para personalizar o tom do pergaminho e da gravura, coloque uma imagem PNG RGBA de 256×1 em `assets/pirate_maps/textures/gui/chart_palette.png`. Cada coluna representa um nível de luminosidade do original, do preto à esquerda até o branco à direita. O RGB determina a nova cor. Use transparência para conservar a cor original ou opacidade parcial para dosar a mudança. A paleta age nos tons neutros e preserva as cores dos corantes. O mesmo ajuste é aplicado à carta aberta e à carta colocada, sem alterar o arquivo do mapa.

Cada bloco físico de papel representa 256×256 blocos de terreno. Essa escala mantém o marcador da vila legível na carta 1×1 e mostra parte da ilha e da rota costeira na 4×2 ao enquadrar a folha. A arte é carregada em porções visíveis. Use `Home` para enquadrar uma folha grande. A visão geral agrupa as porções da carta conforme o zoom. Ao aproximar na interface ou chegar perto da carta colocada, voltam os detalhes de cada quadrante. O cliente consulta o nome do bioma no quadrante apontado pelo cursor. Uma alteração distante pode atualizar a revisão de porções detalhadas sem reenviar o PNG. A edição, a revogação e a reabertura da carta foram verificadas com dois clientes locais. Os testes de compatibilidade usam a seleção de mods do cenário e suas dependências.
