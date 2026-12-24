---
title: Transferir playlists do Apple Music para o Spotify
description: Transfira suas playlists e sua biblioteca do Apple Music para o Spotify ou mantenha tudo sincronizado com um app Android gratuito e de código aberto. Sem precisar de Mac ou iPhone.
lang: pt-BR
i18n: apple-spotify
faq: transfer
---

# Transferir playlists do Apple Music para o Spotify

Vai deixar o Apple Music ou usar os dois? O Trackhop transfere suas playlists do Apple Music para o Spotify e, se você
quiser, **mantém tudo sincronizado** depois. Ele funciona em um celular Android: sem Mac, sem iPhone e sem serviço pago
de transferência. (O login no Apple Music é feito em uma página da web dentro do app, então essa opção só funciona no
celular: o Trackhop Desktop e o Docker não têm acesso ao Apple Music.)

## O que você precisa

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) no Android 8.0 ou mais recente.
- Uma assinatura do Apple Music e uma conta do Spotify.
  Uma conta gratuita do Spotify basta no app Android: o do GitHub ou do F-Droid como está, o do Google
  Play ou da AppGallery com o [Trackhop Bridge](google-play-version), que é gratuito. Caso contrário, você
  precisa de uma chave própria do Spotify, que ele só dá a contas Premium.

## Passo a passo

1. **Conecte o Apple Music.** *Contas → Adicionar conector → Apple Music.* No caminho rápido, você entra
   com seu Apple ID na própria página da Apple; não há mais nada para configurar.
2. **Conecte o Spotify**, pelo caminho rápido ou com sua própria chave de desenvolvedor gratuita.
3. **Uma playlist:** *Sincronizações → Nova sincronização*, origem *Apple Music* e a playlist, destino *Spotify* e
   *Criar uma nova playlist*. **Várias de uma vez:** *Ferramentas → Transferir várias playlists* envia toda a
   seleção de uma só vez.
4. **Confira a prévia**, execute a transferência e veja a tela de **revisão** para confirmar as poucas músicas com correspondência incerta.

## Bom saber

- A correspondência usa o código ISRC da gravação quando os dois serviços têm esse código, então a maioria das músicas é
  identificada com precisão; as demais são comparadas por título, artistas e duração.
- Sua **biblioteca** (músicas adicionadas ao Apple Music, fora de uma playlist) também pode ser a origem, assim como
  seus álbuns salvos.
- Deixe a sincronização programada e as novas músicas adicionadas ao Apple Music serão transferidas automaticamente para o Spotify.

## Outras direções

A transferência do Spotify para o Apple Music funciona da mesma forma, assim como com YouTube Music, TIDAL, Deezer,
Amazon Music e seu próprio servidor Navidrome, Jellyfin ou Plex: de qualquer origem para qualquer destino.

[Primeiros passos](primeiros-passos) · [Solução de problemas](troubleshooting) · [Todas as páginas do guia](./)

{% include related-transfers.html %}
