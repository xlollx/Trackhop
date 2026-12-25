---
title: "Exportar playlist do Spotify ou YouTube Music em CSV ou M3U"
description: "Salve playlists do Spotify, YouTube Music, Apple Music, TIDAL ou Deezer em CSV, M3U, XSPF ou JSON e faça backup de todas com hora marcada. Grátis, código aberto."
lang: pt-BR
i18n: export-playlist-csv
---

# Exportar uma playlist para CSV ou M3U

O Trackhop salva uma playlist de qualquer serviço conectado em um arquivo que é seu: **CSV** para uma planilha, **M3U** ou **XSPF** para um player de música, **JSON** para scripts. Ele também faz backup de **todas** as suas playlists de uma vez, na hora ou com hora marcada, para que uma conta apagada não leve tudo embora.

## Exportar uma playlist

1. Conecte o serviço (*Contas → Adicionar conector*): Spotify, YouTube Music, Apple Music, TIDAL, Deezer, Amazon Music, Navidrome, Jellyfin, Plex…
2. *Ferramentas → Exportar uma playlist*: escolha a playlist e o formato e salve o arquivo onde quiser (memória do celular, Drive, Nextcloud…).

Os podcasts que você segue também são exportados, em **OPML**, o formato do AntennaPod, Pocket Casts e Podcast Addict. Um arquivo OPML é importado como uma playlist, e uma sincronização para os podcasts seguidos do Spotify ou do Deezer os adiciona lá.

## Backup de tudo

*Ferramentas → Backup e restauração → Fazer agora o backup de todas as playlists* salva cada playlist e as músicas curtidas de cada serviço conectado em arquivos com data, guardando as últimas versões de cada uma. Escolha uma pasta e um horário e ele acontece sozinho, com os arquivos copiados para uma pasta fora do app.

A mesma página salva toda a configuração do Trackhop (sincronizações, ajustes, as correspondências que você escolheu) em um único arquivo `.trackhop`, para restaurar em um celular novo ou no [Trackhop Desktop](desktop).

## E de volta {#and-back-in}

Um arquivo CSV, M3U, XSPF, JSPF, WPL/ZPL, XML do iTunes, XML do rekordbox, JSON ou uma lista de texto também pode ser a **origem** de uma sincronização: *Ferramentas → Playlists de arquivo → Importar arquivo* e depois sincronize com qualquer serviço. É assim que você tira uma playlist de um serviço que o Trackhop não alcança, ou recupera uma de um backup.

- As exportações pessoais são reconhecidas pelo conteúdo, qualquer que seja o nome do arquivo: o CSV do **Shazam**, um CSV do **Exportify** (título, artistas, álbum, duração e ISRC são mantidos) e **JSPF**, o formato do ListenBrainz.
- Serve um arquivo de qualquer tamanho: uma biblioteca grande é lida aos poucos e depois lista as suas playlists para você marcar. Um arquivo cortado é recusado, nunca lido pela metade.
- Depois de importar, *Enviar para um serviço* transforma a lista na origem de uma nova sincronização.
- Arquivos M3U, PLS e de texto costumam trazer só um nome por música. "Artista - Título" é lido como está escrito; se o seu arquivo é diferente, escolha em *Nomes das faixas nos arquivos* (menu ⋮) ou escreva o seu próprio padrão: a sintaxe, com exemplos, está no [guia em inglês](export-playlist-csv#and-back-in).

[Primeiros passos](primeiros-passos) · [Solução de problemas](solucao-de-problemas) · [Todas as páginas do guia](./)
