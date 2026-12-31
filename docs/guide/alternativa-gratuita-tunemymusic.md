---
title: Uma alternativa gratuita e de código aberto ao TuneMyMusic
description: "Gratuito e de código aberto, sem limite de músicas: o Trackhop transfere playlists entre Spotify, Apple Music e YouTube Music e as mantém sincronizadas automaticamente."
lang: pt-BR
i18n: tunemymusic
---

# Uma alternativa gratuita e de código aberto ao TuneMyMusic

O [TuneMyMusic](https://www.tunemymusic.com) é um serviço on-line para transferir playlists
de um serviço de música para outro. O Trackhop faz a mesma transferência e continua trabalhando
depois: ele **mantém as playlists sincronizadas** de forma programada, gratuitamente, sem precisar
de conta e sem limite de músicas. Ele funciona no seu próprio celular ou computador, para que suas
contas de música fiquem só com você.

## Comparativo

| | Trackhop | TuneMyMusic |
|---|---|---|
| Preço | Gratuito, com tudo incluído | Gratuito para experimentar, com limite de músicas na versão gratuita; transferências ilimitadas no Premium |
| Sincronização das playlists | Em todas as sincronizações, de forma programada (de hora em hora a semanalmente), incluindo adições e, se você quiser, remoções | Sincronização automática no Premium |
| Conta | Nenhuma | Seus serviços de música, pelo site dele |
| Onde funciona | No seu celular Android, no seu computador ([Windows, macOS, Linux](desktop)) ou no seu próprio servidor ([Docker](docker)) | No navegador |
| Quem armazena seus acessos aos serviços de música | Somente seu dispositivo, com criptografia | Você dá ao serviço acesso a cada conta de música |
| Seu próprio servidor de música | Navidrome e outros servidores Subsonic, Jellyfin, Plex | Não consta entre os serviços disponíveis |
| Código-fonte | Aberto (AGPL-3.0) | Não é mencionado nas páginas dele |

{% include rival-facts.html of="tunemymusic" %}

## Quando o TuneMyMusic é a melhor opção

- Uma **transferência rápida pelo navegador**, sem instalar nada.
- Um serviço ao qual o Trackhop não se conecta, como KKBOX ou Pandora.

## Quando o Trackhop é a melhor opção

- Você **trocou de serviço, mas manteve o antigo**, ou usa os dois ao mesmo tempo, e quer ter as
  mesmas playlists nos dois, sempre atualizadas automaticamente.
- Você tem **playlists grandes** ou uma biblioteca inteira para transferir, sem limites e sem assinatura.
- Você prefere **não fornecer suas contas de música a um serviço on-line**.
- Você quer usar **Navidrome, Jellyfin ou Plex**: suas próprias músicas, nas mesmas playlists do seu
  serviço de streaming.

## Como migrar para o Trackhop

1. Instale o [Trackhop](primeiros-passos) no Android ou o [Trackhop Desktop](desktop) no computador.
2. Conecte os dois serviços em **Contas**.
3. **Sincronizações → Nova sincronização**: escolha a playlist de origem e a de destino e defina com que frequência a
   sincronização deve ser feita. Para várias playlists de uma vez: **Ferramentas → Transferir várias playlists**. Isso fica no app
   Android; no Desktop e no Docker, abra o serviço em **Playlists**, marque as playlists, escolha o destino e clique em
   **Copiar**.
4. Confira a **revisão** das poucas músicas sem correspondência certa no serviço de destino: o
   Trackhop sugere alternativas. As correspondências incertas que ele adicionou também aparecem ali, para você conferir.

Guias passo a passo: [Do Spotify para o YouTube Music](transferir-spotify-youtube-music) ·
[Do Apple Music para o Spotify](transferir-apple-music-spotify) · [Do Spotify para o TIDAL](transferir-spotify-tidal) ·
[Do Spotify para Navidrome, Jellyfin ou Plex](playlists-do-spotify-no-navidrome-jellyfin-plex).

## Perguntas frequentes

**O Trackhop é realmente gratuito?** Sim: é software livre sob a licença AGPL-3.0, sem plano pago e
sem limite de músicas. Nenhuma versão exibe anúncios.

**Funciona no iPhone?** {% include iphone-app.html no="Não há um app para iPhone." %} No computador, o [Trackhop Desktop](desktop) faz
o mesmo que o app para celular; em um servidor
doméstico, o [Docker](docker) executa suas sincronizações 24 horas por dia, e a página dele pode ser
adicionada à tela de início de um iPhone.
No Desktop e no Docker, o Spotify exige uma chave sua, que ele só dá a contas Premium.
Lá o Apple Music e o Amazon Music estão em prévia, [com um navegador](desktop#sign-in-with-the-browser); no Linux e no Docker, o Amazon Music só funciona depois que você aceita um aviso.

{% include iphone-alpha.html %}

**Ele também transfere músicas curtidas e álbuns?** Músicas curtidas, álbuns salvos e artistas
seguidos podem ser a origem de uma sincronização, assim como as playlists.

[Todas as páginas do guia](./) · [Uma alternativa ao Soundiiz](alternativa-gratuita-soundiiz)
