---
title: Transferir playlists do Spotify para o Amazon Music grátis
description: Passe playlists, músicas curtidas, álbuns e artistas do Spotify para o Amazon Music, de graça e sem limite, e mantenha tudo sincronizado. App para Android.
lang: pt-BR
i18n: spotify-amazon
faq: transfer
questions:
  - q: "As músicas curtidas do Spotify podem ir para as músicas curtidas do Amazon Music?"
    a: "Sim, desde o Trackhop 2.4.6. Escolha Músicas curtidas do Spotify como origem e, no Amazon Music, a playlist com o coração como destino. As músicas são curtidas uma de cada vez, então uma lista longa demora um pouco."
  - q: "Álbuns salvos e artistas seguidos também passam para o Amazon Music?"
    a: "Sim, cada um com a sua sincronização: Álbuns salvos para Álbuns salvos, Artistas seguidos para Artistas seguidos. O que o Amazon Music não tem aparece numa lista no final."
  - q: "Funciona com o Trackhop do Google Play, ou no computador?"
    a: "O Trackhop do Google Play ou da AppGallery não tem o Amazon Music sozinho: ele precisa do app separado Trackhop Bridge, a partir da 1.11.0 para álbuns e artistas e da 1.15.6 para as músicas curtidas. No Desktop e no Docker, o Amazon Music está em prévia, com um navegador; no Linux e no Docker só funciona depois que você aceita um aviso."
---

# Do Spotify para o Amazon Music: playlists, músicas curtidas, álbuns e artistas

O Trackhop copia suas playlists do Spotify para o Amazon Music e, desde a versão 2.4.6, coloca as suas **músicas curtidas** entre as músicas curtidas do Amazon Music, não só numa
playlist. **Álbuns salvos** e **artistas seguidos** também passam. É gratuito e de código aberto, não tem limite de músicas e pode manter os dois serviços sincronizados.

## Antes de começar

A Amazon não tem uma interface aberta para apps como este. O Trackhop faz login na própria página da Amazon e depois usa a **interface do player web**. Não é um caminho oficial: hoje
funciona, e pode parar quando a Amazon mudar o player. O app avisa isso antes do primeiro login.

| Versão | Amazon Music |
|---|---|
| Android, do [GitHub](https://github.com/xlollx/Trackhop/releases/latest) ou do [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Já incluído. Músicas curtidas a partir da 2.4.6; o F-Droid publica as versões novas mais tarde, então veja qual está lá |
| Android, do Google Play ou da AppGallery | Não no próprio app: só com o [Trackhop Bridge](google-play-version), um app à parte, a partir da 1.11.0 para álbuns e artistas e da 1.15.6 para as músicas curtidas |
| Desktop e Docker | Em prévia, [com um navegador](desktop#sign-in-with-the-browser); no Linux e no Docker, só depois que você aceita um aviso |

Você também precisa da sua conta do Spotify e de uma conta do Amazon Music (Prime ou Unlimited). A Amazon deixou algumas poucas contas, na Europa, no player antigo: com elas, álbuns
salvos e artistas seguidos não funcionam.

## Passar as playlists do Spotify para o Amazon Music

1. **Conecte o Spotify** e depois o **Amazon Music**: *Contas → Adicionar conector*. Na Amazon, escolha a loja à qual a sua conta pertence e faça login na página da Amazon.
2. *Ferramentas → Transferir várias playlists*: o Spotify de um lado, o Amazon Music do outro. Marque as playlists e, se quiser, *Álbuns salvos* e *Artistas seguidos*.
3. Comece e depois abra a **revisão** (toque no status no cartão da sincronização, por exemplo *Não encontradas:
   3*): ali está, com sugestões, o que o Amazon Music não tem ou de que o Trackhop não tinha certeza.

## Passar as músicas curtidas

As músicas curtidas têm uma sincronização só para elas:

1. *Sincronizações → Nova sincronização*, com *Spotify* e *Músicas curtidas* como origem.
2. Como destino, escolha *Amazon Music* e a playlist **com o coração**, no topo da lista. O nome dela está no idioma da sua conta.
3. Veja a **prévia** e execute.

A Amazon aceita as curtidas uma de cada vez, cerca de meio segundo cada: mil músicas levam mais ou menos oito minutos, em segundo plano. Se a Amazon pedir para ir mais devagar, o
Trackhop para ali, e a próxima execução continua com o resto. Se você prefere uma playlist normal, escolha *Criar uma nova playlist* como destino.

## Manter o Spotify e o Amazon Music sincronizados

Escolha uma frequência para qualquer uma dessas sincronizações (a cada hora, a cada 6 horas, todo dia ou toda semana), e o que você adiciona no Spotify chega sozinho ao Amazon Music.

- **Espelhar remoções** acompanha também o que você remove no Spotify. Cuidado com as músicas curtidas: isso tira a curtida de **todas** as músicas do Amazon Music que você não curtiu
  no Spotify. Deixe desligado se você já tinha curtidas lá.
- As músicas são associadas por título, artista e duração. Quando o Trackhop não tem certeza, ele pergunta em *Revisar* e guarda a resposta.

## O caminho inverso: do Amazon Music para o Spotify

Tudo isso também funciona do Amazon Music para o Spotify: veja [Do Amazon Music para o Spotify](transferir-amazon-music-spotify).

[Transferir playlists entre todos os serviços](transferir-playlist) · [Do Spotify para o TIDAL](transferir-spotify-tidal) · [Do Spotify para o YouTube Music](transferir-spotify-youtube-music) · [Primeiros passos](primeiros-passos) · [Todas as páginas do guia](./)
