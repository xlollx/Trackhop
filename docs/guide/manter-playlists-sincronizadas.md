---
title: "Manter playlists sincronizadas: como funciona"
description: "Como funciona uma sincronização agendada no Trackhop: origem e destino, de quanto em quanto tempo roda, o que adiciona e remove, e os pares mais usados."
lang: pt-BR
i18n: sync-playlists
---

# Manter as playlists sincronizadas, no automático

Copiar uma playlist uma vez é fácil; manter duas cópias iguais é a parte chata. Uma **sincronização** do Trackhop lembra uma playlist de origem e uma de destino e atualiza o destino quando você quiser ou com hora marcada: as músicas novas entram e, com **Espelhar remoções**, as apagadas também saem.

## O que uma sincronização faz

- **Origem e destino**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Qobuz, Navidrome/Subsonic, Jellyfin, Emby, Plex, Lyrion, Mopidy; músicas curtidas e álbuns salvos também.
- **Quando**: a cada hora, a cada 6 horas, todo dia, toda semana no dia que você escolher, ou em dias específicos. No celular, no [Trackhop Desktop](desktop) (enquanto o computador estiver ligado) ou em um [servidor Docker](docker) sempre ligado. Uma sincronização criada no celular pode ser [entregue ao seu servidor](phone-and-server). (Estas três páginas estão em inglês.)
- **Cuidadosa por padrão**: a prévia mostra o que mudaria antes de gravar qualquer coisa; remoções grandes esperam a sua confirmação, a não ser que *A origem se renova sozinha* esteja ligado na sincronização; se não conseguiu ler tudo, ela não remove nada.
- **Quando a origem muda**: só adicionar músicas novas (o padrão), **copiar a versão mais recente** (com as remoções) ou **guardar todas as faixas** (um arquivo: nada sai, e o que é novo vai para o fim). O arquivo é para playlists que mudam sozinhas, como Discover Weekly, Release Radar, um daylist ou uma parada: com essas origens, as duas opções aparecem logo abaixo, e as páginas do Desktop e do Docker têm as mesmas três.
- **Um serviço basta**: origem e destino podem ser duas playlists da mesma conta (Discover Weekly em uma playlist sua, no mesmo Spotify), e quando você tem só um serviço o app sugere ideias prontas.
- **Ordem**: se quiser, o destino mantém a ordem da origem, no Spotify, TIDAL, YouTube Music, Deezer, Jellyfin e Navidrome (não em um arquivo).
- **Bidirecional**: uma chave adiciona a sincronização inversa, então o que você adiciona de um lado chega ao outro; com **Remoções também**, o que você tira de um lado sai do outro. Mais detalhes: [two-way playlist sync](two-way-sync) (em inglês).
- **Organizada**: marque as favoritas com uma estrela, dê nome às cores, adicione etiquetas e use tudo isso para buscar e filtrar ([como](organise-syncs), em inglês). As [notificações](notification-channels) (em inglês) no Telegram, ntfy, Discord e outros contam o que mudou.

## Os pares mais usados

- [Do Spotify para o YouTube Music](transferir-spotify-youtube-music) · [Do YouTube Music para o Spotify](transferir-youtube-music-spotify)
- [Do Spotify para o Apple Music](transferir-spotify-apple-music) · [Do Apple Music para o Spotify](transferir-apple-music-spotify)
- [Do Spotify para o TIDAL](transferir-spotify-tidal) · [Do Spotify para o Amazon Music](transferir-spotify-amazon-music)
- [Do Deezer para o Spotify](transferir-deezer-spotify) · [Do TIDAL para o Spotify](transferir-tidal-spotify) · [Do Amazon Music para o Spotify](transferir-amazon-music-spotify)
- [Transferir as suas músicas curtidas](transferir-musicas-curtidas)
- [Do Spotify para o seu Navidrome, Jellyfin ou Plex](playlists-do-spotify-no-navidrome-jellyfin-plex)
- Em inglês: [Spotify e Qobuz](spotify-qobuz) · [Apple Music e YouTube Music](apple-music-to-youtube-music)

Quanto custa (nada) e o que é preciso: [transferir playlists de graça](transferir-playlist). Algo deu errado? [Solução de problemas](solucao-de-problemas).

[Primeiros passos](primeiros-passos) · [Todas as páginas do guia](./)
