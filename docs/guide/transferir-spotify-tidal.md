---
title: Transferir playlists do Spotify para o TIDAL grátis
description: Passe playlists, músicas curtidas, álbuns salvos e artistas seguidos do Spotify para o TIDAL, de graça e sem limite de músicas, e mantenha tudo sincronizado.
lang: pt-BR
i18n: spotify-tidal
faq: transfer
questions:
  - q: "Dá para passar minhas playlists do Spotify para o TIDAL de graça?"
    a: "Com o Trackhop, sim: não há plano pago nem limite de músicas. Você precisa de uma conta nos dois serviços e de uma chave de desenvolvedor do TIDAL, que é gratuita e que o app ajuda a criar."
  - q: "As músicas curtidas do Spotify viram favoritas no TIDAL?"
    a: "Sim, se Músicas curtidas for a origem e também o destino: elas vão para as faixas da sua coleção no TIDAL, não para uma playlist comum. Álbuns salvos e artistas seguidos também têm o lugar deles na coleção. No app Android, Transferir várias playlists escolhe esses destinos sozinho, a não ser que você já tenha uma sincronização para eles com o TIDAL: essa mantém o destino dela."
  - q: "Funciona com uma conta gratuita do Spotify?"
    a: "No app Android, sim: o do GitHub ou do F-Droid como está, o do Google Play ou da AppGallery com o app gratuito Trackhop Bridge. O Desktop e o Docker precisam de uma chave de desenvolvedor do Spotify sua, que o Spotify só dá a contas Premium."
---

# Transferir playlists e músicas curtidas do Spotify para o TIDAL

O Trackhop copia para o TIDAL suas **playlists, músicas curtidas, álbuns salvos e artistas seguidos** do Spotify, sem limite de músicas. Você pode parar por aí
ou deixar rodando de forma programada: enquanto usar os dois serviços, o que você adiciona no Spotify continua chegando ao TIDAL. É gratuito e de código aberto,
e não há nenhuma conta do Trackhop para criar.

## O que você precisa

- Trackhop, na versão que combina com você (veja a tabela).
- Uma conta do TIDAL e uma **chave de desenvolvedor do TIDAL, gratuita**. O app abre a página certa e mostra cada passo; você só traz um código de volta.
- Uma conta do Spotify.

| Versão | Spotify | TIDAL |
|---|---|---|
| Android, do [GitHub](https://github.com/xlollx/Trackhop/releases/latest) ou do [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Login na página do Spotify: sem chave, também com conta gratuita | Sua própria chave gratuita |
| Android, do Google Play ou da AppGallery | Com o [Trackhop Bridge](google-play-version), gratuito: login na página do Spotify, sem chave. Sem ele: sua própria chave do Spotify, de uma conta Premium | Sua própria chave gratuita |
| [Desktop](desktop) (Windows, macOS, Linux) e [Docker](docker) | Sua própria chave do Spotify, de uma conta Premium | Sua própria chave gratuita |

Com uma chave sua, o Spotify só mostra ao Trackhop as playlists que você criou ou em que colabora. Para as outras, copie antes as músicas para uma
playlist sua.

O login sem chave passa pelo player web do Spotify, não pela interface oficial: ele pode parar de funcionar quando o Spotify mudar o player. O TIDAL é acessado pela
interface oficial em todas as versões.

## Passar tudo de uma vez

1. **Conecte o Spotify**: *Contas → Adicionar conector → Spotify*.
2. **Conecte o TIDAL** e siga os passos da chave. Marque todas as permissões (*scopes*) que o app lista: numa chave nova o TIDAL as deixa desligadas, e sem elas ele
   recusa as playlists ou a coleção.
3. Abra *Ferramentas → Transferir várias playlists*, com o Spotify de um lado e o TIDAL do outro. Marque as playlists que quiser e, no topo da lista, *Músicas
   curtidas*, *Álbuns salvos* e *Artistas seguidos*.
4. Comece. As playlists são copiadas uma após a outra, cada uma para uma playlist nova do TIDAL com o mesmo
   nome. Músicas curtidas, álbuns e artistas vão para o lugar deles na sua coleção do TIDAL. O que já tem uma
   sincronização com o TIDAL usa essa mesma, com as configurações e o destino dela: se as músicas curtidas já
   vão para uma playlist comum, continuam indo para lá.
5. Abra a **revisão** (toque no status no cartão da sincronização, por exemplo *Não encontradas: 3*, ou no link
   *Review* no Desktop e no Docker). Ali estão, com sugestões, as músicas que o TIDAL não tem e aquelas de que o
   Trackhop não tinha certeza. Sua escolha fica guardada.

*Transferir várias playlists* fica no app Android. No Desktop e no Docker, que são em inglês, abra o Spotify em
*Playlists*, marque as playlists, escolha o TIDAL em *Copy the ticked playlists to*, marque *Keep them in sync
(daily)* se quiser que continue e clique em *Copy*: a cópia começa na hora, sem prévia. Ali, músicas curtidas,
álbuns e artistas precisam de uma sincronização cada: em *New sync*, escolha o mesmo item dos dois lados (*Liked
songs*, *Saved albums* ou *Followed artists*), porque o formulário propõe uma playlist nova. Para uma playlist
só, crie também uma sincronização: *Nova sincronização* (*New sync* no Desktop e no Docker), Spotify como
origem, TIDAL como destino e uma playlist nova. A **prévia** mostra o que vai ser adicionado antes de qualquer
coisa ser gravada.

## Manter o Spotify e o TIDAL sincronizados

Cada transferência fica na sua lista de sincronizações: você pode rodar de novo ou escolher uma frequência, que pode ser a cada hora, a cada 6 horas, todo dia ou toda
semana.

- **Só adicionar** é o padrão: o que você adiciona no Spotify é adicionado no TIDAL.
- **Espelhar remoções** também tira do TIDAL o que você remove no Spotify. Uma sincronização que fosse remover muita coisa de uma vez espera a sua confirmação, a não ser
  que *A origem se renova sozinha* esteja ligada, a opção para uma daylist ou um Blend.
- **Bidirecional** mantém duas playlists iguais, não importa de que lado você mude
  ([como funciona](two-way-sync), em inglês).

Quando você decidir com qual serviço ficar, apague a sincronização. As playlists ficam como estão dos dois lados.

## Como as músicas são encontradas no TIDAL

Toda gravação tem um código, o **ISRC**, e dá para buscar no TIDAL por ele. Com uma chave sua do Spotify, o Spotify fornece o código e a mesma gravação é encontrada, se o
TIDAL tiver. O login sem chave não fornece o código, então o Trackhop o procura no catálogo público do Deezer: sem conta, e você pode desligar isso nas Configurações.
Quando não há código, quem decide são título, artista e duração, e as músicas duvidosas vão para *Revisar*.

## Se uma cópia pequena, uma vez só, já basta

O TIDAL tem uma página própria para isso, `tidal.com/transfer-music`, feita com o TuneMyMusic. Para poucas playlists curtas dá menos trabalho do que criar uma chave; os
limites do momento estão indicados lá. O Trackhop faz sentido para uma biblioteca maior, ou quando os dois serviços precisam continuar iguais.

[Transferir playlists entre todos os serviços](transferir-playlist) · [Do Spotify para o YouTube Music](transferir-spotify-youtube-music) · [Do Spotify para o Apple Music](transferir-spotify-apple-music) · [Do Spotify para o Amazon Music](transferir-spotify-amazon-music) · [Primeiros passos](primeiros-passos) · [Do TIDAL para o Spotify](transferir-tidal-spotify) · [Todas as páginas do guia](./)
