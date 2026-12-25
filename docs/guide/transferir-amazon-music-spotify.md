---
title: "Transferir playlists do Amazon Music para o Spotify, grátis"
description: "Leve suas playlists do Amazon Music para o Spotify, ou o contrário, de graça e sem limites, e mantenha tudo sincronizado com um app Android de código aberto."
lang: pt-BR
i18n: amazon-music-to-spotify
faq: transfer
---

# Transferir playlists do Amazon Music para o Spotify

O Amazon Music não oferece a outros apps um jeito público de ler as suas playlists, por isso a maioria dos serviços de transferência o ignora ou cobra por ele. O Trackhop entra no Amazon Music pela página da própria Amazon e copia as suas playlists para o Spotify, ou o contrário, e pode **mantê-las sincronizadas**. Grátis e de código aberto, no Android.

## Do que você precisa

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) do GitHub ou do [F-Droid](https://f-droid.org/packages/com.xlollx.songport/), no Android 8.0 ou mais novo. Com a versão do Google Play ou da AppGallery, é preciso também o app gratuito [Trackhop Bridge](trackhop-do-google-play).
- A sua conta do Amazon Music (Prime ou Unlimited) e uma conta do Spotify.

## Passo a passo

1. **Conecte o Amazon Music** (*Contas → Adicionar conector → Amazon Music*) e entre na página da Amazon.
2. **Conecte o Spotify**.
3. *Sincronizações → Nova sincronização*: origem *Amazon Music* e a playlist, destino *Spotify* e *Criar uma nova playlist* (ou o contrário). Para várias playlists de uma vez: *Ferramentas → Transferir várias playlists*.
4. Veja a **prévia**, execute a sincronização e abra a **revisão** (toque no status no cartão da sincronização,
   por exemplo *Não encontradas: 3*) para o que pede uma escolha.

## Bom saber

- O Trackhop chega ao Amazon Music pela interface do player web, que não é oficial: hoje funciona, e pode precisar de atualização quando a Amazon mudar o player.
- Só funciona no celular: o [Trackhop Desktop](desktop) e o [Docker](docker) não entram no Amazon Music.
- O Amazon Music não fornece o ISRC (o código da gravação), então valem principalmente título, artista e duração. Uma correspondência duvidosa pode ser adicionada, e depois aparece na revisão.
- Para o Amazon Music vão também as músicas curtidas, os álbuns salvos e os artistas seguidos: veja [do Spotify para o Amazon Music](transferir-spotify-amazon-music).

[Primeiros passos](primeiros-passos) · [Solução de problemas](solucao-de-problemas) · [Todas as páginas do guia](./)

{% include related-transfers.html %}
