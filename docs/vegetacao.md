# Vegetação da carta

A revisão de 22 de dezembro de 2026 consultou os 226 JARs em run/mods, os recursos do Minecraft 1.21.1, as definições e o preset SMP de PiratesWorldGen. O inventário contém 279 perfis, incluindo biomas aquáticos, biomas sem árvores e exceções de outras dimensões usadas nas ilhas. O preset tem 190 entradas com 109 biomas preferenciais distintos. Configurações, pesos, sementes e alterações de geração podem impedir que um bioma registrado apareça.

## Como ler as tabelas

- [Biomas](biomas.csv) relaciona o ID ao perfil usado quando faltam amostras. As duas últimas colunas registram referências a copas encontradas nas cadeias de geração e nos modificadores de bioma. Uma referência não garante geração. Árvores de estruturas e de código Java também podem aparecer.
- [Ilhas](ilhas.csv) lista o bioma preferencial e o de reserva para cada entrada do catálogo SMP. Os códigos dense e open significam mata agrupada e vegetação esparsa. O código none deixa a área sem árvore presumida. Todos admitem uma copa detectada no local.
- A tabela de blocos contém IDs de folhas, frutos, bambu, galhos e chapéus de fungos. O nome da variante corresponde à gravura, e espécies aparentadas compartilham silhuetas. Os desenhos usam a paleta de sépia e preservam a escala das gravuras de carvalho, pinheiro e palmeira.
- Na descoberta, frutos da Croptopia têm preferência sobre as folhas genéricas de carvalho. Plantas decorativas e construções de folhas podem entrar na amostra. A carta não atualiza automaticamente quadrantes já descobertos.

## Origem das árvores

| Fonte | Aplicação |
|---|---|
| Minecraft | Bétulas, acácias, carvalhos escuros, cerejeiras, pinheiros, selva, azaleias, mangues, bambus e fungos. |
| Biomes O’ Plenty | Jacarandás, abetos, sequoias, salgueiros, bordos, árvores de origem e bosques mágicos. |
| Oh The Biomes We've Gone e Oh The Trees You'll Grow | Copas dos modelos de árvore, entre elas araucárias, baobás, jacarandás, eucaliptos e sakuras. |
| Regions Unexplored | Ciprestes, lariços, magnólias, glicínias, árvores de Josué e outras árvores de clima seco. |
| Luminous Overworld, Luminous Nether, Alex’s Caves | Bosque outonal, cinzas e exceções do catálogo de ilhas. |
| Hybrid Aquatic | Biomas de rios, recifes e águas profundas. Águas continuam com ondas. |
| PiratesWorldGen | As 20 definições incluem ilhas, mares e oito ambientes SMP sem árvore fixa. A Ilha dos Gatos usa bétulas. A praia pode usar palmeiras e a árvore colossal combina azaleias, folhas floridas e folhagem de maçã do Obese Crops. |
| Croptopia, Quark, Upgrade Aquatic e outros complementos | Plantas frutíferas, árvores floridas e copas ribeirinhas reconhecidas por ID. |

A análise dos arquivos é estática. A validação em jogo usa um mundo descartável de NeoForge, uma copa real de bétula e cartas de teste com identificadores de bioma. Não representa uma visita a cada ilha.

## Galeria

![Gravuras 1](trees-1.png)

![Gravuras 2](trees-2.png)

![Gravuras 3](trees-3.png)

![Gravuras 4](trees-4.png)

![Gravuras 5](trees-5.png)

![Gravuras 6](trees-6.png)

![Gravuras 7](trees-7.png)
