---
title: "Ordenar uma playlist em ordem alfabética, por artista ou por data de adição"
description: "Coloque uma playlist em ordem de A a Z por título ou artista, da mais antiga para a mais recente ou o contrário, ou embaralhe. Com o app no Spotify, YouTube Music, Apple Music e mais, ou a partir de um arquivo de playlist no navegador. Grátis e de código aberto."
lang: pt-BR
i18n: sort-alpha
---

# Ordenar uma playlist em ordem alfabética

Uma playlist mantém a ordem em que as músicas foram adicionadas. Para deixá-la de A a Z por título,
de A a Z por artista, da mais antiga para a mais recente (ou o contrário) ou em ordem aleatória, o
Trackhop oferece dois caminhos: no app, no serviço onde a playlist está, ou a partir de um arquivo de
playlist no navegador. Nos dois casos, a playlist original continua como está.

## Como ordeno uma playlist no Spotify, no YouTube Music ou no Apple Music?

1. **Conecte o serviço** no Trackhop (*Contas → Adicionar conector*): Spotify, YouTube Music, Apple
   Music, TIDAL, Deezer e os outros.
2. Abra *Ferramentas → Nova playlist a partir de…* e escolha a playlist.
3. Escolha como criá-la: **ordenada** (por artista, título, álbum, ano, data de adição ou duração, ou
   em ordem inversa) ou **embaralhada**.
4. O Trackhop cria uma **nova playlist** nessa ordem. A antiga não é alterada; apague-a depois se você
   só quiser a ordenada.

A mesma tela também permite
[juntar, dividir e remover músicas duplicadas](merge-playlists-remove-duplicates) (em inglês).

## Sem conta? Ordene um arquivo de playlist no navegador

[Reordenar uma playlist](/pt/reorder) funciona com um arquivo, sem serviço e sem fazer login:

1. **Pegue a playlist como arquivo.** O Trackhop exporta qualquer playlist do serviço
   ([Export a playlist to CSV or M3U](export-playlist-csv), em inglês); também abrem um CSV do
   Exportify, um arquivo M3U ou XSPF, uma biblioteca do iTunes ou do Apple Music e uma exportação do
   rekordbox.
2. **Solte o arquivo** na página.
3. **Escolha uma ordem**: por título ou por artista, de A a Z ou de Z a A, da mais antiga para a mais
   recente (ou o contrário), ou embaralhada. A página lista as músicas na nova ordem, então você vê o
   resultado antes de salvar qualquer coisa.
4. **Baixe** a playlist no formato que quiser: CSV, M3U, XSPF, JSPF, WPL, ZPL ou uma lista simples.

O arquivo é lido na página. Nada é enviado.

## O que significa "de A a Z" aqui

- Maiúsculas e acentos não contam: "Émilie" fica junto com as E.
- Os números são ordenados como números: "Track 2" vem antes de "Track 10".
- Os nomes são ordenados como estão escritos, então "The Beatles" fica na letra T.
- Duas músicas empatadas são ordenadas pelo outro campo: o mesmo artista, por título; o mesmo título,
  por artista. As que empatam nos dois mantêm a ordem que tinham.
- Uma música sem nada para ordenar, sem artista por exemplo, vai para o final, tanto de A a Z quanto
  de Z a A.

## Ordenar pela data em que as músicas foram adicionadas

Da mais antiga para a mais recente (ou o contrário) funciona quando o arquivo informa quando cada
música foi adicionada: um CSV do Exportify informa, assim como uma biblioteca do iTunes ou do Apple
Music, uma exportação do rekordbox e alguns arquivos JSON. Um M3U simples ou um CSV de outra
ferramenta geralmente não informa: a página avisa e desativa essas duas ordens. As músicas sem data
vão para o final.

## Embaralhar

**Embaralhar** dá uma ordem aleatória, e **Embaralhar de novo** dá outra. Toda ordem possível tem a
mesma chance das demais, e o novo arquivo é a playlist nessa ordem, para você guardar.

## Colocar o arquivo ordenado de volta em um serviço

Um arquivo de playlist pode ser a **origem** de uma sincronização: *Ferramentas → Playlists de
arquivo → Importar arquivo*; depois, *Enviar para um serviço* cria uma playlist em qualquer serviço
em que o Trackhop consiga gravar. Passo a passo em
[Export a playlist to CSV or M3U](export-playlist-csv#and-back-in) (em inglês).
