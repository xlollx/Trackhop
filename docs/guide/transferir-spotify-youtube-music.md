---
title: Sincronize playlists do Spotify com o YouTube Music
description: Copie uma playlist do Spotify para o YouTube Music e mantenha as duas sincronizadas automaticamente no seu celular Android, com um app gratuito e de código aberto. Sem conta e sem servidor.
lang: pt-BR
i18n: spotify-ytm
faq: transfer
---

# Sincronize playlists do Spotify com o YouTube Music

O Trackhop copia uma playlist do Spotify (ou suas músicas curtidas) para o YouTube Music e depois **mantém as duas
sincronizadas**: adicione uma música no Spotify e ela aparecerá no YouTube Music na próxima execução, manual ou
agendada. O app é gratuito, de código aberto e funciona no seu celular Android: sem conta, sem assinatura e sem
passar por um site que veja suas playlists.

## O que você precisa

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) em um celular Android (8.0 ou mais recente),
  pelo F-Droid, Obtainium ou GitHub. Não tem um celular? O [Trackhop Desktop](desktop) também funciona no Windows,
  macOS e Linux.
- Suas contas do Spotify e do YouTube Music.
  Uma conta gratuita do Spotify basta no app Android: o do GitHub ou do F-Droid como está, o do Google
  Play ou da AppGallery com o [Trackhop Bridge](google-play-version), que é gratuito. Caso contrário, você
  precisa de uma chave própria do Spotify, que ele só dá a contas Premium.

## Passo a passo

1. **Conecte o Spotify.** **Contas → Adicionar conector → Spotify.** A opção rápida faz seu login na própria página do
   Spotify, sem precisar criar nada; a opção oficial usa uma chave de desenvolvedor gratuita em seu nome, e o app
   orienta você durante o processo.
2. **Conecte o YouTube Music** da mesma forma. A opção rápida não tem limite diário; a opção oficial (a API do
   YouTube, com [sua própria chave gratuita do Google](youtube-google-key)) permite adicionar cerca de 200 faixas por
   dia. Se a playlist for maior, o processo continua automaticamente no dia seguinte.
3. **Crie a sincronização.** **Sincronizações → Nova sincronização**: em origem, selecione **Spotify** e a playlist (ou **Músicas curtidas**);
   em destino, selecione **YouTube Music** e **Criar uma nova playlist**. Deixe o nome em branco para usar o mesmo nome
   do Spotify.
4. **Abra a pré-visualização.** Ela mostra o que será adicionado antes de qualquer alteração.
5. **Execute a sincronização** e depois escolha uma frequência (a cada hora, a cada 6 horas, diariamente ou
   semanalmente) para manter as duas sincronizadas.

## Dicas

- **Espelhar remoções** também remove do YouTube Music o que você remover do Spotify. Se uma execução for remover
  grande parte da playlist, ela será interrompida e pedirá sua confirmação primeiro.
- **Manter a ordem da origem** organiza a playlist do YouTube Music na mesma ordem do Spotify depois de adicionar as
  músicas.
- As playlists do YouTube Music **também aparecem no app do YouTube**. É normal: é a mesma playlist, então, se você
  a excluir por lá, ela também some do YouTube Music. As que o Trackhop cria só você vê.
- As faixas que o Trackhop não conseguir identificar com certeza vão para a **revisão**: escolha uma das sugestões ou
  cole um link, e a escolha fica salva para a próxima vez.
- Clipes, versões ao vivo e remasterizações: o mecanismo de correspondência compara título, artistas e duração, e dá
  preferência ao áudio oficial.
- Com a chave de desenvolvedor do Spotify, o Spotify só permite que um app leia as playlists que **você** criou ou
  nas quais colabora. Para uma playlist criada por outra pessoa, use a opção rápida ou copie as faixas para uma
  playlist sua primeiro.

## No sentido inverso

Os mesmos passos funcionam [do YouTube Music para o Spotify](transferir-youtube-music-spotify), ou nos dois sentidos ao mesmo tempo: uma sincronização
**Bidirecional** mantém as duas playlists iguais, não importa qual delas você edite.

[Primeiros passos](primeiros-passos) · [Solução de problemas](troubleshooting) · [Todas as páginas do guia](./)

{% include related-transfers.html %}
