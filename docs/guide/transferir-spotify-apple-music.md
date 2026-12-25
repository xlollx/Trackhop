---
title: Transferir playlists do Spotify para o Apple Music
description: Transfira playlists e músicas curtidas do Spotify para o Apple Music gratuitamente e mantenha tudo sincronizado com um app Android de código aberto. Sem criar conta, sem limites e sem precisar de um Mac.
lang: pt-BR
i18n: spotify-apple
faq: transfer
---

# Transferir playlists do Spotify para o Apple Music

Vai mudar para o Apple Music ou usar os dois? O Trackhop copia suas playlists e músicas curtidas do Spotify para o Apple
Music e, se você quiser, **mantém tudo sincronizado** depois. Ele funciona em um celular Android: é gratuito, de código
aberto, não exige uma conta no Trackhop nem impõe limite ao número de faixas.

## O que você precisa

- [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) no Android 8.0 ou mais recente (também disponível no
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)).
- Uma assinatura do Apple Music e uma conta do Spotify.
  Uma conta gratuita do Spotify basta no app Android: o do GitHub ou do F-Droid como está, o do Google
  Play ou da AppGallery com o [Trackhop Bridge](google-play-version), que é gratuito. Caso contrário, você
  precisa de uma chave própria do Spotify, que ele só dá a contas Premium. Com uma chave sua, o Spotify
  só mostra ao Trackhop as playlists que você criou ou em que colabora.

## Passo a passo

1. **Conecte o Spotify** (*Contas → Adicionar conector → Spotify*).
2. **Conecte o Apple Music**: entre com seu ID Apple na página da própria Apple, dentro do app.
3. **Uma playlist:** *Sincronizações → Nova sincronização*, origem *Spotify* e a playlist (ou *Músicas curtidas*),
   destino *Apple Music* e *Criar uma nova playlist*. **Várias de uma vez:** *Ferramentas → Transferir várias
   playlists*.
4. **Confira a prévia**, execute a sincronização e veja a **revisão** das poucas faixas que exigem uma escolha.

## Bom saber

- As faixas são associadas pelo código ISRC da gravação quando ele está disponível no Apple Music e, depois, pelo título,
  artista e duração. Uma correspondência incerta também pode ser adicionada: depois ela aparece na revisão, assim
  como o que não foi encontrado, com sugestões.
- Com o login pelo ID Apple, uma sincronização para o Apple Music também remove as músicas que saíram da playlist do
  Spotify. Com um token de desenvolvedor, isso não é possível: a API da Apple permite que apps adicionem músicas a uma
  playlist, mas não as removam. Assim, a sincronização adiciona as novas músicas e informa no relatório quando alguma
  música saiu.
- No computador, o [Trackhop Desktop](desktop) e o [Docker](docker) fazem login no Apple Music [com um navegador](desktop#sign-in-with-the-browser), em prévia.

[Primeiros passos](primeiros-passos) · [Do Apple Music para o Spotify](transferir-apple-music-spotify) · [Todas as páginas do guia](./)

{% include related-transfers.html %}
