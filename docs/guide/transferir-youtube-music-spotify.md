---
title: Passar playlists do YouTube Music para o Spotify grátis
description: Transfira playlists e músicas curtidas do YouTube Music para o Spotify, de graça e sem limite, e mantenha tudo sincronizado. O que você precisa e o que não passa.
lang: pt-BR
i18n: ytm-spotify
faq: transfer
questions:
  - q: "Tem como passar uma playlist do YouTube Music para o Spotify de graça?"
    a: "Com o Trackhop, sim: não há plano pago nem limite de músicas ou de playlists. Você precisa da sua conta do Google e de uma conta do Spotify."
  - q: "Preciso do Spotify Premium?"
    a: "No app Android, não: o do GitHub ou do F-Droid funciona como está com uma conta gratuita, o do Google Play ou da AppGallery com o app gratuito Trackhop Bridge. O Desktop e o Docker precisam de uma chave de desenvolvedor do Spotify sua, que o Spotify só dá a contas Premium."
  - q: "As curtidas do YouTube Music viram músicas curtidas no Spotify?"
    a: "Sim, se Músicas curtidas for a origem e também o destino: as músicas que você curtiu no YouTube Music vão para as Músicas curtidas do Spotify. No app Android, Transferir várias playlists escolhe esse destino sozinho, a não ser que você já tenha uma sincronização para elas com o Spotify: essa mantém o destino dela. Os vídeos que você curtiu no YouTube e que não estão nessa lista não são copiados."
  - q: "Por que algumas músicas não chegaram ao Spotify?"
    a: "Quase sempre porque o Spotify não tem: um trecho ao vivo, um cover, um remix ou um vídeo enviado por um fã muitas vezes só existe no YouTube. O Trackhop lista essas músicas depois da execução, com sugestões quando tem alguma. Se o Spotify só tem outra versão de uma música, o Trackhop pode adicionar essa. As correspondências de que ele não tem certeza ficam em Revisar para você conferir."
---

# Passar playlists do YouTube Music para o Spotify

O Trackhop copia para o Spotify suas **playlists e músicas curtidas** do YouTube Music, sem limite de músicas. Você pode parar por aí ou deixar rodando de forma programada: enquanto usar
os dois serviços, o que você adiciona no YouTube Music continua chegando ao Spotify. É gratuito e de código aberto, e não há nenhuma conta do Trackhop para criar.

## O que você precisa

- Trackhop, na versão que combina com você (veja a tabela).
- A conta do Google que você usa no YouTube Music.
- Uma conta do Spotify.

| Versão | YouTube Music | Spotify |
|---|---|---|
| Android, do [GitHub](https://github.com/xlollx/Trackhop/releases/latest) ou do [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Login com o Google: sem chave | Login na página do Spotify: sem chave, também com conta gratuita |
| Android, do Google Play ou da AppGallery | Com o [Trackhop Bridge](google-play-version), gratuito: login com o Google, sem chave. Sem ele: sua própria [chave do Google](youtube-google-key), gratuita | Com o [Trackhop Bridge](google-play-version), gratuito: login na página do Spotify, sem chave. Sem ele: sua própria chave do Spotify, de uma conta Premium |
| [Desktop](desktop) (Windows, macOS, Linux) e [Docker](docker) | Sua própria [chave do Google](youtube-google-key), gratuita, ou os [cookies do seu navegador](docker#youtube-music-unofficial) (experimental) | Sua própria chave do Spotify, de uma conta Premium |

Os logins sem chave, e os cookies, passam pelos players web dos serviços, não pelas interfaces oficiais: podem parar de funcionar quando o Google ou o Spotify mudar alguma coisa. As duas
chaves usam as oficiais.

Com uma chave do Google, o Trackhop lê suas **playlists e músicas curtidas**. Os outros caminhos também leem seus **álbuns salvos e os artistas que você segue**.

## Passar tudo de uma vez

1. **Conecte o YouTube Music**: *Contas → Adicionar conector → YouTube Music*. Se as suas playlists são de um canal ou de uma conta de marca, escolha essa.
2. **Conecte o Spotify** do mesmo jeito.
3. Abra *Ferramentas → Transferir várias playlists*, com o YouTube Music de um lado e o Spotify do outro. Marque as playlists que quiser e, no topo da lista, *Músicas curtidas*, *Álbuns
   salvos* e *Artistas seguidos*.
4. Comece. As playlists são copiadas uma após a outra, cada uma para uma playlist nova do Spotify com o mesmo
   nome. Curtidas, álbuns e artistas vão para o lugar deles na sua biblioteca do Spotify. O que já tem uma
   sincronização com o Spotify usa essa mesma, com as configurações e o destino dela: se as curtidas já vão para
   uma playlist comum, continuam indo para lá.
5. Abra a **revisão** (toque no status no cartão da sincronização, por exemplo *Não encontradas: 3*, ou no link
   *Review* no Desktop e no Docker). Ali estão, com sugestões, as músicas que o Spotify não tem e aquelas de que
   o Trackhop não tinha certeza. Sua escolha fica guardada.

*Transferir várias playlists* fica no app Android. No Desktop e no Docker, que são em inglês, abra o YouTube
Music em *Playlists*, marque as playlists, escolha o Spotify em *Copy the ticked playlists to*, marque *Keep
them in sync (daily)* se quiser que continue e clique em *Copy*: a cópia começa na hora, sem prévia. Ali,
músicas curtidas, álbuns e artistas precisam de uma sincronização cada: em *New sync*, escolha o mesmo item dos
dois lados (*Liked songs*, *Saved albums* ou *Followed artists*), porque o formulário propõe uma playlist nova.
Para uma playlist só, crie também uma sincronização: *Nova sincronização* (*New sync* no Desktop e no Docker),
YouTube Music como origem, Spotify como destino e uma playlist nova. A **prévia** mostra o que vai ser
adicionado antes de qualquer coisa ser gravada.

Se alguém mandou para você o link de uma playlist do YouTube, não é preciso salvá-la antes: veja [YouTube to Spotify](youtube-to-spotify) (em inglês).

## O que não passa

- **Vídeos que não são uma música.** O YouTube Music toca shows, covers, remixes e vídeos de fãs que nunca estiveram no Spotify. Eles acabam em *Revisar* ou na lista de músicas não encontradas.
- **Vídeos curtidos.** O Trackhop lê as músicas que você curtiu. Um vídeo curtido que não é uma música, ou que o YouTube Music não mostra entre as suas curtidas, fica no YouTube.
- **As músicas que você mesmo enviou.** O Trackhop não lê a parte de *envios* da sua biblioteca. O Spotify tem um jeito próprio de tocar arquivos do computador ou do celular, os arquivos
  locais.
- **Podcasts.** Sem uma chave sua do Spotify, os programas que você segue ficam para trás.
- **Datas e número de reproduções.** No Spotify, as músicas ficam com a data da cópia, e o que você ouviu no YouTube Music não conta para as recomendações do Spotify.
- **Vídeos privados ou excluídos.** Com uma chave do Google eles são pulados: o YouTube não informa mais o nome deles.

Nada é apagado no YouTube Music: uma transferência só lê.

## Como as músicas são associadas

O YouTube Music não fornece o código da gravação (ISRC), então contam principalmente o título, o artista e a duração. Quando o item é um vídeo, o título é lido do jeito que as pessoas
escrevem: `Daft Punk - Get Lucky (Official Video)` vira *Get Lucky*, de *Daft Punk*. Com uma chave sua do Spotify, o Trackhop também procura o código no catálogo público do Deezer e busca no
Spotify por ele: sem conta, e você pode desligar isso nas Configurações.

Se o Spotify só tem outra versão de uma música, por exemplo a de estúdio no lugar de uma ao vivo, o Trackhop pode adicioná-la. Depois ela aparece em *Revisar*, como todas
aquelas de que ele não tinha certeza: olhe lá depois da execução e troque o que não estiver certo.
Nem toda outra versão aparece ali, por exemplo uma remasterizada: se a versão importa para você, confira também a playlist.

## Manter o YouTube Music e o Spotify sincronizados

Cada transferência fica na sua lista de sincronizações: você pode rodar de novo ou escolher uma frequência, que pode ser a cada hora, a cada 6 horas, todo dia ou toda semana.

- **Só adicionar** é o padrão: o que você adiciona no YouTube Music é adicionado no Spotify.
- **Espelhar remoções** também tira do Spotify o que não está mais na playlist do YouTube Music, inclusive as músicas que você adicionou à mão no Spotify. Uma sincronização que fosse remover
  muita coisa de uma vez espera a sua confirmação, a não ser que *A origem se renova sozinha* esteja ligada, a opção para playlists que mudam sozinhas.
- **Bidirecional** mantém duas playlists iguais, não importa de que lado você mude ([como funciona](two-way-sync), em inglês).

Quando você decidir com qual serviço ficar, apague a sincronização. As playlists ficam como estão dos dois lados.

[Do Spotify para o YouTube Music](transferir-spotify-youtube-music) · [Resolver músicas apagadas em cinza](musicas-indisponiveis-spotify) · [Transferir playlists entre todos os serviços](transferir-playlist) · [Primeiros passos](primeiros-passos) · [Todas as páginas do guia](./)
