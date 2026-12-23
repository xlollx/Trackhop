---
title: Transferir playlists do YouTube Music para o Spotify
description: Copie playlists e músicas curtidas do YouTube Music para o Spotify gratuitamente e mantenha tudo sincronizado. Código aberto, no Android, Windows, macOS, Linux e Docker, sem precisar criar uma conta.
lang: pt-BR
i18n: ytm-spotify
faq: transfer
---

# Transferir playlists do YouTube Music para o Spotify

O Trackhop transfere suas playlists e músicas curtidas do YouTube Music para o Spotify e pode **mantê-las sincronizadas**
depois, manualmente ou de forma programada. Gratuito e de código aberto, sem conta do Trackhop: tudo
funciona no seu celular ou computador.

## O que você precisa

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) no Android 8.0 ou mais recente (também no
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), ou [Trackhop Desktop](desktop) para
  Windows, macOS e Linux, ou o [servidor Docker](docker).
- Sua conta do Google para o YouTube Music e uma conta do Spotify.
  Uma conta gratuita do Spotify basta no app Android: o do GitHub ou do F-Droid como está, o do Google
  Play ou da AppGallery com o [Trackhop Bridge](google-play-version), que é gratuito. Caso contrário, você
  precisa de uma chave própria do Spotify, que ele só dá a contas Premium.

## Passo a passo

1. **Conecte o YouTube Music** (*Contas → Adicionar conector → YouTube Music*): faça login na página do Google.
2. **Conecte o Spotify**.
3. **Uma playlist:** *Sincronizações → Nova sincronização*, origem *YouTube Music* e a playlist (ou *Músicas curtidas*),
   destino *Spotify* e *Criar uma nova playlist*. **Várias de uma vez:** *Ferramentas → Transferir várias
   playlists*.
   Isso fica no app Android; no Desktop e no Docker, abra o serviço em *Playlists*, marque as playlists e
   clique em *Copy*.
4. **Veja a prévia**, execute e confira a **revisão** para ver o que o Spotify não tem.

## Bom saber

- O YouTube Music mistura músicas e vídeos: o título de um vídeo é lido como "artista - título" para encontrar a
  música no Spotify, e as correspondências incertas vão para a revisão em vez de serem adicionadas.
- Uma sincronização programada mantém o Spotify atualizado à medida que a playlist do YouTube Music cresce; **espelhar remoções**
  também reflete as exclusões.
- O caminho inverso: [Spotify para o YouTube Music](spotify-to-youtube-music).

[Primeiros passos](primeiros-passos) · [Solução de problemas](troubleshooting) · [Todas as páginas do guia](./)

{% include related-transfers.html %}
