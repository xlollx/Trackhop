---
title: Músicas indisponíveis ou que sumiram do Spotify
description: Por que músicas ficam apagadas, em cinza, ou somem no Spotify, YouTube Music e TIDAL, o que fazer à mão e como o Trackhop troca de graça por uma versão que toca.
lang: pt-BR
i18n: greyed-out
faq: page
questions:
  - q: "Dá para recuperar uma música que ficou em cinza?"
    a: "Só quem tem os direitos dela, ou o serviço, pode trazê-la de volta. O que você pode fazer é procurar a mesma gravação em outro lançamento: um single, uma edição deluxe, uma coletânea, um relançamento. Se existir, você a coloca no lugar da antiga."
  - q: "Por que a música está em cinza na minha playlist, mas toca pelo álbum?"
    a: "A playlist aponta para uma cópia antiga. Quando um álbum é publicado de novo, as músicas muitas vezes ganham registros novos e os antigos param de tocar. Adicione a música pelo álbum e remova a que está em cinza."
  - q: "O Trackhop troca músicas sem me perguntar?"
    a: "Não. Ele propõe, você decide, e nada muda até você aplicar as alterações. A verificação semanal só diz o que encontrou."
  - q: "Dá para saber quais músicas sumiram de uma playlist?"
    a: "Sim, se o Trackhop fez backup da playlist quando as músicas ainda estavam lá, ou se uma das sincronizações dele tirou as músicas: a página Músicas sumidas mostra quais são. Senão, não: os serviços não dizem."
  - q: "É grátis?"
    a: "Sim. O Trackhop é gratuito e de código aberto, sem plano pago e sem conta do Trackhop."
---

# Músicas apagadas, indisponíveis ou que sumiram das suas playlists

Você abre uma playlist antiga e algumas músicas estão apagadas, em cinza: você toca nelas e nada acontece. Outras nem aparecem mais, e você só percebe porque a playlist ficou menor. Aqui está por
que isso acontece, o que dá para fazer à mão e o que o **Trackhop**, um app gratuito e de código aberto, consegue e não consegue fazer.

## Por que uma música fica indisponível

- **Foi retirada**: a gravadora ou o artista tirou a música do serviço.
- **Não está liberada no seu país**: os direitos para a sua região acabaram, ou nunca existiram. Viajar, ou mudar o país da conta, pode ter o mesmo efeito.
- **Foi publicada de novo**: o álbum saiu numa edição nova. A sua playlist ainda aponta para a cópia antiga, enquanto a mesma música toca pela nova.
- **Está bloqueada por uma configuração ou pelo plano**: o filtro de conteúdo explícito do Spotify, por exemplo, ou uma música que o seu plano não inclui.
- **No YouTube Music, um vídeo que não existe mais**: quem enviou o vídeo o apagou, deixou privado ou bloqueou no seu país.

## Por que músicas somem de vez da playlist

- **O app esconde.** O Spotify tem uma opção para mostrar as músicas que não tocam (em inglês, *Show unplayable songs*), nas configurações de reprodução. Quando ela está desligada, as músicas em
  cinza não aparecem e parecem apagadas da playlist. Ligue essa opção antes de se preocupar.
- **Alguém removeu**: numa playlist compartilhada, ou na de outra pessoa que você segue.
- **A playlist muda por natureza**: uma daylist, as Descobertas da Semana, uma parada de sucessos.
- **Uma sincronização ou outro app removeu**, porque estava configurado para copiar também as remoções.

## O que dá para fazer à mão

1. **Veja as configurações**: o filtro de conteúdo explícito e, no Spotify, a opção de mostrar as músicas que não tocam.
2. **Procure a música** no mesmo serviço. Olhe no álbum, no single e nas coletâneas, e confira se a duração é a mesma: mais curta ou mais longa, muitas vezes é outra versão.
3. **Adicione a versão que toca**, coloque-a ao lado da que está em cinza e depois remova esta última.
4. **Se nenhuma cópia toca**, adicionar a mesma de novo não adianta. Remova, ou deixe lá: às vezes uma música volta quando os direitos são renovados.

Para três músicas, isso basta. Numa biblioteca de anos, o demorado é encontrá-las, e é aí que uma ferramenta ajuda.

## Como o Trackhop encontra e troca as músicas em cinza

1. **Instale o Trackhop** no Android ([baixar](/pt/)), ou o [Trackhop Desktop](desktop) no computador.
2. **Conecte o seu serviço**: *Contas → Adicionar conector*.
3. Abra **Ferramentas**, escolha o serviço em *Serviço das ferramentas* e, entre as ferramentas dele, toque em **Faixas que não tocam**.
4. Escolha uma das suas playlists ou **Todas as minhas playlists** e toque em **Verificar**.
5. Para cada item em cinza, o Trackhop procura no mesmo serviço e propõe uma **Substituta** com uma porcentagem de correspondência. Se for certeira, já vem selecionada; se for duvidosa, espera por
   você.
6. Decida item por item: aceite a proposta, abra-a para **procurar outra versão** ou colar um link, ou escolha **Agora não** (o item fica, e a próxima verificação pergunta de novo), **Manter
   e não perguntar mais** ou **Remover**.
7. Toque em **Aplicar alterações** (o botão mostra quantas) e confirme. Primeiro as substitutas são adicionadas, depois os itens que não tocam são removidos.

O Trackhop pergunta ao serviço quais itens não tocam mais: nada é adivinhado pelos títulos. A cópia que toca é procurada como numa sincronização: pelo código da gravação (ISRC) quando o serviço o
fornece, depois por título, artistas e duração. Versões ao vivo, de karaokê e aceleradas vão para o fim da lista quando a original não é uma delas.

No Desktop e no Docker, a ferramenta tem o mesmo nome, com *Varrer* no lugar de *Verificar*, e as opções são *Substituir por*, *Remover*, *Agora não* e *Manter e não perguntar mais*. Uma
substituta certeira já vem marcada; sem ela, a marcada é *Agora não*. *Aplicar a* mostra primeiro quais músicas são trocadas e quais são removidas, e nada muda até você confirmar.

## O que ele consegue ver em cada serviço

| Serviço | O que encontra | Bom saber |
|---|---|---|
| Spotify | Músicas que você não consegue tocar, inclusive entre as curtidas | Com uma chave sua do Spotify, mostra também o motivo (país, plano, filtro de explícitas) e a edição que o Spotify já toca no lugar. O login sem chave só diz que a música não toca |
| YouTube Music | Itens em cinza | No app Android: o do GitHub ou do F-Droid, ou o das lojas com o [Trackhop Bridge](google-play-version), gratuito |
| YouTube Music com uma chave sua do Google | Vídeos privados e excluídos, não entre as músicas curtidas | O YouTube não informa mais o nome deles, então quase nunca há o que procurar: você pode removê-los |
| TIDAL | Músicas que não estão mais disponíveis, inclusive entre as curtidas | A substituta fica no lugar do item antigo |
| Apple Music | Músicas das playlists da sua biblioteca | Só no Android. Com o login pelo ID Apple, a música em cinza é trocada; com um token de desenvolvedor, a que toca é adicionada e a em cinza fica |
| Deezer | Músicas que não estão mais disponíveis | Só com um app de desenvolvedor do Deezer que você já tenha. O login normal do Deezer não consegue verificar |

Numa playlist do Spotify, do YouTube Music, do TIDAL ou do Deezer, a substituta fica no lugar do item antigo. Com uma chave do Google e no Apple Music, ela vai para o fim. Nas músicas curtidas, a
substituta é simplesmente uma nova curtida.

## O que o Trackhop não faz

- Ele **não traz de volta** uma música que o serviço não tem mais, nem contorna os limites de país. Quando não existe uma versão convincente, ele avisa, e a escolha é sua.
- Ele **não consegue verificar** o Amazon Music, o Qobuz nem um servidor próprio como Navidrome, Jellyfin e Plex: ali não há como perguntar quais músicas não tocam mais.
- Ele olha **as suas próprias playlists**, não as de outras pessoas que você segue.
- **Desfazer última correção** devolve os itens removidos e tira as substitutas, mas com uma chave do Google e no Apple Music os itens antigos vão para o fim da playlist, e não para o lugar de antes.

## Ser avisado quando acontecer

Em *Configurações*, ligue **Avisar quando uma música sumir ou for trocada**. Uma vez por semana o Trackhop passa pelas suas playlists e avisa quando algo para de tocar, ou quando o serviço
pôs outra versão no lugar. Ele não muda nada sozinho: quem decide é você. No Desktop e no Docker, o botão de ligar fica em *Ferramentas › Novidades das suas playlists*, e o aviso chega por
um [canal de notificação](notification-channels) (em inglês) que receba *Novidades das suas playlists*: adicione um antes.

## Encontrar as músicas que sumiram

A página **Músicas sumidas**, na aba **Descobrir** do app e entre as ferramentas do Desktop e do Docker, lista as músicas que estavam num backup mais antigo de uma playlist e faltam
no mais recente, com a data em que foram vistas pela última vez. Ela também lista o que uma sincronização com *Espelhar remoções* tirou.

- **Para as outras, é preciso ter cópias feitas antes da perda.** Ligue já o [backup automático](backup-spotify-playlists) (em inglês), para ter com o que comparar da próxima vez. As últimas cinco versões de cada
  playlist são guardadas.
- **Uma música em cinza que ainda está na lista não sumiu**: dessa cuida a ferramenta *Faixas que não tocam*.
- **Ela não devolve as músicas sozinha.** Você procura cada uma de novo, ou recupera uma playlist inteira a partir
  [do arquivo de backup](backup-spotify-playlists#how-do-i-restore-a-deleted-playlist).
- **Playlists que mudam sozinhas ficam de fora**, assim como as cópias antigas de uma playlist que perdeu mais da metade das músicas de uma vez.

Se você mantém dois serviços sincronizados, lembre que *Espelhar remoções* também copia as perdas. Com *Só adicionar*, uma música que sai de um serviço continua no outro.

[Do YouTube Music para o Spotify](transferir-youtube-music-spotify) · [Do Spotify para o TIDAL](transferir-spotify-tidal) · [Encontrar músicas repetidas num arquivo](/pt/duplicates) · [Primeiros passos](primeiros-passos) · [Todas as páginas do guia](./)
