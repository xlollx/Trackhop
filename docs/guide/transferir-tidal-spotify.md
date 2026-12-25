---
title: "Transferir playlists do TIDAL para o Spotify, grátis"
description: "Leve playlists, músicas favoritas, álbuns salvos e artistas seguidos do TIDAL para o Spotify, de graça e sem limite de músicas, e mantenha tudo sincronizado."
lang: pt-BR
i18n: tidal-to-spotify
faq: transfer
---

# Transferir playlists do TIDAL para o Spotify

O Trackhop leva para o Spotify as suas playlists do TIDAL, as músicas favoritas, os álbuns salvos e os artistas seguidos, e depois pode **manter tudo sincronizado**. É grátis e de código aberto, sem conta no Trackhop e sem limite de músicas.

## O que você precisa

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) no Android 8.0 ou mais recente (também no
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), ou [Trackhop Desktop](desktop) /
  o [servidor Docker](docker).
- Sua conta do TIDAL e uma conta do Spotify.
  Uma conta gratuita do Spotify basta no app Android: o do GitHub ou do F-Droid como está, o do Google
  Play ou da AppGallery com o [Trackhop Bridge](trackhop-do-google-play), que é gratuito. Caso contrário, você
  precisa de uma chave própria do Spotify, que ele só dá a contas Premium.
- Uma chave de desenvolvedor do TIDAL, gratuita: o app abre a página certa e mostra cada passo.

## Passo a passo

1. **Conecte o TIDAL** (*Contas → Adicionar conector → TIDAL*): o app mostra cada passo.
2. **Conecte o Spotify**.
3. *Sincronizações → Nova sincronização*: origem *TIDAL* e uma playlist, destino *Spotify* e *Criar uma nova playlist*. Para as músicas favoritas, escolha *Músicas curtidas* dos dois lados; álbuns salvos e artistas seguidos têm uma sincronização cada.
4. Abra a **Prévia** e execute a sincronização. Para o que o Spotify não tem, toque no status no cartão da
   sincronização, por exemplo *Não encontradas: 3*; no Desktop e no Docker, que são em inglês, o cartão tem o
   link *Review*.

**Várias playlists de uma vez**: no app Android, *Ferramentas → Transferir várias playlists*. No Desktop e no Docker, abra o TIDAL em *Playlists*, marque as playlists, escolha o Spotify em *Copy the ticked playlists to*, marque *Keep them in sync (daily)* se quiser que continue e clique em *Copy*: a cópia começa na hora, sem prévia.

## Bom saber

- Com uma chave própria do Spotify, as músicas são buscadas pelo ISRC, o código da gravação, que o TIDAL fornece: se o Spotify tem aquela gravação, é ela que aparece. O login sem chave não consegue buscar por esse código, então valem título, artista e duração.
- No sentido contrário: [do Spotify para o TIDAL](transferir-spotify-tidal).

[Primeiros passos](primeiros-passos) · [Solução de problemas](solucao-de-problemas) · [Todas as páginas do guia](./)

{% include related-transfers.html %}
