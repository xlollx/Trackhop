---
title: Uma alternativa gratuita e de código aberto ao Soundiiz
description: "Alternativa gratuita e de código aberto ao Soundiiz, sem limite de faixas. O Trackhop transfere playlists entre Spotify, Apple Music e YouTube Music e as mantém sincronizadas."
lang: pt-BR
i18n: soundiiz
---

# Uma alternativa gratuita e de código aberto ao Soundiiz

O [Soundiiz](https://soundiiz.com) é um serviço web para transferir playlists entre
serviços de música. O Trackhop faz a mesma transferência e foi criado para o
que vem depois: **manter as playlists idênticas ao longo do tempo**, em intervalos programados,
sem precisar criar uma conta, sem assinatura e sem limite de faixas ou playlists. Ele roda no seu
próprio celular ou computador, então suas contas de música nunca ficam nas mãos de terceiros.

## Comparação

| | Trackhop | Soundiiz |
|---|---|---|
| Preço | Grátis, com tudo incluído | Plano gratuito com limites; mais recursos nos planos pagos |
| Transferência de playlists | Todas de uma vez ou uma por uma, sem limite de faixas | Plano gratuito: uma playlist por vez, com limite na quantidade de faixas que você pode selecionar; transferências em lote são pagas |
| Manutenção das playlists sincronizadas | Sincronizações agendadas (de hora em hora a semanalmente), com adições e, se você quiser, remoções | Uma sincronização no plano gratuito; mais nos planos pagos |
| Conta | Nenhuma | Uma conta Soundiiz |
| Onde funciona | No seu celular Android, no seu computador ([Windows, macOS, Linux](desktop)) ou no seu próprio servidor ([Docker](docker)) | No navegador ou nos apps para iPhone e Android |
| Quem armazena seus dados de acesso aos serviços de música | Somente seu dispositivo, com criptografia | Você dá ao serviço acesso a cada conta de música |
| Seu próprio servidor de música | Navidrome e outros servidores Subsonic, Jellyfin, Plex | Também na lista: Navidrome e outros servidores Subsonic, Jellyfin, Emby, Plex |
| Código-fonte | Aberto (AGPL-3.0) | Não é mencionado nas páginas dele |

{% include rival-facts.html of="soundiiz" %}

## Quando o Soundiiz é a melhor escolha

- Uma **transferência única pelo navegador**, sem instalar nada.
- Um serviço com o qual o Trackhop não se conecta, como Beatport ou Pandora.

## Quando o Trackhop é mais indicado

- Você usa **dois serviços no dia a dia** (Spotify em casa, YouTube Music no carro, um servidor
  Navidrome para seus próprios arquivos) e quer ter as mesmas playlists em todos eles, sempre
  atualizadas automaticamente.
- Você tem **playlists grandes** ou muitas playlists e não quer transferi-las em partes.
- Você prefere **não entregar suas contas de música a um serviço on-line**.
- Você quer **fazer backup** das suas playlists em arquivos, em intervalos programados.

## Migrando para o Trackhop

1. Instale o [Trackhop](primeiros-passos) no Android ou o [Trackhop Desktop](desktop) em um computador.
2. Conecte os dois serviços em **Contas**.
3. **Sincronizações → Nova sincronização**: escolha a playlist de origem e o destino e defina com que frequência a sincronização
   deve acontecer. Para transferir uma biblioteca inteira de uma vez: **Ferramentas → Transferir várias playlists**. Isso fica no
   app Android; no Desktop e no Docker, abra o serviço em **Playlists**, marque as playlists, escolha o destino e clique em
   **Copiar**.
4. Confira na **revisão** as poucas faixas que o serviço de destino não tem: o Trackhop sugere
   substituições. As correspondências incertas que ele adicionou também aparecem ali, para você conferir.

Guias passo a passo: [Spotify para YouTube Music](transferir-spotify-youtube-music) ·
[Apple Music para Spotify](transferir-apple-music-spotify) · [Spotify para TIDAL](transferir-spotify-tidal) ·
[Spotify para Navidrome, Jellyfin ou Plex](playlists-do-spotify-no-navidrome-jellyfin-plex).

## Perguntas frequentes

**O Trackhop é realmente gratuito?** Sim: é um software livre sob a licença AGPL-3.0, sem plano
pago e sem nenhum recurso bloqueado por pagamento. Nenhuma versão exibe anúncios.

**Funciona no iPhone?** {% include iphone-app.html no="Não há aplicativo para iPhone." %} Em um computador, o [Trackhop Desktop](desktop)
faz o mesmo que o aplicativo para celular; em um
servidor doméstico, o [Docker](docker) executa suas sincronizações 24 horas por dia, e você pode
colocar a página dele na tela de início de um iPhone.
No Desktop e no Docker, o Spotify exige uma chave sua, que ele só dá a contas Premium.
Lá o Apple Music e o Amazon Music estão em prévia, [com um navegador](desktop#sign-in-with-the-browser); no Linux e no Docker, o Amazon Music só funciona depois que você aceita um aviso.

{% include iphone-alpha.html %}

**Posso continuar usando o Soundiiz também?** Claro: o Trackhop trabalha diretamente nas playlists,
independentemente de como elas chegaram lá.

[Todas as páginas do guia](./) · [Uma alternativa ao TuneMyMusic](alternativa-gratuita-tunemymusic)
