---
title: Transferir playlists do Deezer para o Spotify
description: Transfira playlists e músicas favoritas do Deezer para o Spotify gratuitamente e mantenha tudo sincronizado. Código aberto, no Android, Windows, macOS, Linux e Docker.
lang: pt-BR
i18n: deezer-spotify
faq: transfer
---

# Transferir playlists do Deezer para o Spotify

O Trackhop copia suas playlists e músicas favoritas do Deezer para o Spotify e pode **mantê-las sincronizadas**.
Gratuito e de código aberto, sem conta no Trackhop e sem limite no número de músicas.

## O que você precisa

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) no Android 8.0 ou mais recente (também no
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)), ou [Trackhop Desktop](desktop) /
  o [servidor Docker](docker).
- Sua conta do Deezer e uma conta do Spotify.
  Uma conta gratuita do Spotify basta no app Android: o do GitHub ou do F-Droid como está, o do Google
  Play ou da AppGallery com o [Trackhop Bridge](google-play-version), que é gratuito. Caso contrário, você
  precisa de uma chave própria do Spotify, que ele só dá a contas Premium.

## Passo a passo

1. **Conecte o Deezer** (*Contas → Adicionar conector → Deezer*) e faça login na página do Deezer. O Trackhop não tem um aplicativo próprio do Deezer, então o login oficial do Deezer não é oferecido a novos usuários (*Por que não há Deezer?* no aplicativo explica); este método está disponível nas versões do GitHub, F-Droid, Desktop e Docker.
2. **Conecte o Spotify**.
3. *Sincronizações → Nova sincronização*: origem *Deezer* e uma playlist, destino *Spotify* e *Criar uma nova
   playlist*. Para as músicas favoritas, escolha *Músicas curtidas* dos dois lados. Álbuns salvos e artistas
   seguidos só passam pela API oficial do Deezer (veja abaixo), não com este login.
4. Abra a **Prévia** e execute a sincronização. Para o que o Spotify não tem, toque no status no cartão da
   sincronização, por exemplo *Não encontradas: 3*; no Desktop e no Docker, que são em inglês, o cartão tem o
   link *Review*.

**Várias playlists de uma vez**: no app Android, *Ferramentas → Transferir várias playlists*. No Desktop e no Docker, abra o Deezer em *Playlists*, marque as playlists, escolha o Spotify em *Copy the ticked playlists to*, marque *Keep them in sync (daily)* se quiser que continue e clique em *Copy*: a cópia começa na hora, sem prévia.

## Bom saber

- Em um plano Deezer Família, escolha o perfil cujas playlists você deseja usar (o aplicativo pergunta após o
  login; depois, acesse *Contas → ⋮ → Perfil do Deezer*).
- Por meio da API oficial do Deezer (somente para quem já tem um ID de aplicativo: o Trackhop não tem um próprio e o Deezer não cria mais
  novos), as playlists não trazem o código ISRC, então a correspondência das músicas é feita por título,
  artista, álbum e duração; o login rápido também lê o ISRC. Uma correspondência incerta pode ser
  adicionada: depois ela aparece na revisão, para você conferir.
- Uma playlist pública do Deezer pode ser sincronizada apenas com o link, sem fazer login no Deezer.
- O mesmo funciona para o YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin e
  Plex.

[Primeiros passos](primeiros-passos) · [Solução de problemas](troubleshooting) · [Todas as páginas do guia](./)

{% include related-transfers.html %}
