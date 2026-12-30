---
title: Playlists do Spotify no Navidrome, Jellyfin ou Plex
description: Recrie suas playlists do Spotify no Navidrome, Jellyfin ou Plex com os arquivos que você já tem, mantenha tudo sincronizado e veja quais músicas faltam. Grátis.
lang: pt-BR
i18n: spotify-server
faq: transfer
questions:
  - q: "O Trackhop baixa as músicas do Spotify?"
    a: "Não. Ele monta a playlist no seu servidor com os arquivos de música que já estão lá. As músicas que você não tem aparecem numa lista, e você decide o que fazer com elas."
  - q: "Preciso instalar um plugin no Navidrome, no Jellyfin ou no Plex?"
    a: "Não. O Trackhop entra no servidor como qualquer outro app, com o endereço e o seu login. Ele pode rodar no celular, num computador ou ao lado do servidor com o Docker."
  - q: "O que acontece quando adiciono à minha biblioteca um álbum que faltava?"
    a: "Depois que o servidor faz a varredura, a sincronização encontra as músicas e as adiciona à playlist. Uma execução programada pode pular uma playlist do Spotify que não mudou, então isso pode levar mais ou menos um dia: rode a sincronização na mão para ter as músicas na hora. Nos servidores Subsonic que não são o Navidrome, use o botão que tenta de novo as músicas não encontradas."
---

# Playlists do Spotify no Navidrome, Jellyfin ou Plex

Você descobre música no Spotify e ouve os seus próprios arquivos. O Trackhop lê uma playlist do Spotify, procura cada música **na sua biblioteca** e cria a mesma playlist
no seu servidor. As músicas que você adicionar depois no Spotify também chegam ao servidor; as que você remover, só se você pedir.

Funciona com o **Navidrome** e outros servidores Subsonic (Gonic, Airsonic, Ampache), com o **Jellyfin**, o **Plex** e o Emby (prévia). É gratuito e de código aberto, e está
na [página de apps do Navidrome](https://www.navidrome.org/apps/).

**Ele não baixa música.** As músicas que você não tem são listadas, nunca trocadas por outra coisa.

## O que você precisa

- O endereço do seu servidor e o seu login. Não há nada para instalar no servidor.
- Trackhop, em uma destas versões. Todas acessam o seu servidor do mesmo jeito; o que muda é como elas leem o Spotify:

| Versão | Boa para | Spotify |
|---|---|---|
| Android, do [GitHub](https://github.com/xlollx/Trackhop/releases/latest) ou do [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Começar em poucos minutos | Login na página do Spotify: sem chave, também com conta gratuita |
| [Docker](docker), no servidor ou num NAS | Sincronizações que rodam dia e noite | Sua própria chave do Spotify, de uma conta Premium |
| [Desktop](desktop) (Windows, macOS, Linux) | Um computador que você usa todo dia | Sua própria chave do Spotify, de uma conta Premium |
| Android, do Google Play ou da AppGallery | Instalar pela loja do celular | Com o [Trackhop Bridge](google-play-version), gratuito: login na página do Spotify, sem chave. Sem ele: sua própria chave do Spotify, de uma conta Premium |

Com uma chave sua, o Spotify só mostra ao Trackhop as playlists que você criou ou em que colabora. Para as outras, copie antes as músicas para uma
playlist sua.

O login sem chave passa pelo player web do Spotify, não pela interface oficial: ele pode parar de funcionar quando o Spotify mudar o player.

## Passo a passo

1. **Conecte o Spotify**: *Contas → Adicionar conector → Spotify* (*Serviços* no Desktop e no Docker).
2. **Conecte o seu servidor**:
   - *Navidrome e outros servidores Subsonic*: endereço, usuário e senha. No Ampache, use a senha do Subsonic que está nas suas preferências, não a da conta.
   - *Jellyfin*: endereço, usuário e senha, ou **Quick Connect**, um código que você aprova num aparelho em que já fez login.
   - *Plex*: **Entrar com Plex** e escolher o servidor, ou digitar o endereço e o token dele.
3. *Sincronizações → Nova sincronização*: o Spotify e a playlist como origem, o seu servidor como destino e *Criar uma nova playlist*. Uma sincronização só adiciona músicas. Se você
   quer que o que remove no Spotify também saia da playlist do servidor, ligue *Espelhar remoções* (*Copiar a versão mais recente* no Desktop e no Docker). Quando muitas fossem sair de
   uma vez, a sincronização espera você confirmar na prévia. Isso não vale para as playlists que o Spotify faz para você, como as Descobertas da Semana: ali *A origem se renova
   sozinha* também é ligada, e as músicas antigas saem sem perguntar.
4. Veja a **prévia** e execute. As músicas são adicionadas na ordem da playlist.
5. Se quiser que a playlist acompanhe, escolha uma frequência: a cada hora, a cada 6 horas, todo dia ou toda semana.

No app Android, *Ferramentas → Transferir várias playlists* faz isso com várias playlists de uma vez. No Desktop e no Docker, abra o Spotify em *Playlists*, marque-as, escolha o destino e clique em
*Copiar*.

## As músicas que você não tem

Depois de cada execução, as músicas que não estão na sua biblioteca ficam na lista de **não encontradas**. Quando você adiciona uma e o servidor faz a varredura, a sincronização a
coloca sozinha na playlist. Uma execução programada pode pular uma playlist do Spotify que não mudou, então isso pode levar mais ou menos um dia: rode a sincronização na mão para
ter a música na hora. Os servidores Subsonic que não são o Navidrome não avisam o Trackhop das varreduras: neles, use o botão que tenta de novo as músicas não encontradas.

*Ferramentas → [Faltando no meu servidor](missing-on-my-server)* junta as de todas as suas sincronizações numa lista só, por álbum. Você pode salvá-la como arquivo ou como lista
personalizada que o **Lidarr** lê.

## As músicas curtidas também

*Músicas curtidas* pode ser a origem de uma sincronização, como uma playlist. Como destino, você pode escolher uma playlist nova ou os favoritos do próprio servidor: músicas com
estrela no Navidrome, favoritos no Jellyfin, cinco estrelas no Plex. No Navidrome e no Jellyfin, álbuns salvos e artistas seguidos também podem ser sincronizados.

## Como uma música é encontrada na sua biblioteca

- O Trackhop compara título, artistas, álbum e duração, então um remaster ou uma tag escrita de outro jeito costuma ser encontrado. Quando dois arquivos são parecidos, ele pede
  para você escolher, uma vez só.
- **Arquivos com tags do MusicBrainz** são reconhecidos pela própria gravação, mesmo quando o título está escrito de outra forma (“Oxygene, Pt. 4” e “Oxygène (Part IV)”). Isso
  funciona no Navidrome, no Jellyfin 10.9 ou mais recente, no Emby e no Plex. Servem as tags feitas com o
  [MusicBrainz Picard](https://picard.musicbrainz.org/quick-start/) ou o beets. Para saber qual gravação é uma música do Spotify, o Trackhop pergunta ao MusicBrainz, sem conta. Para
  isso ele precisa do código da música (ISRC): uma chave sua do Spotify fornece o código, e com o login sem chave o Trackhop o procura no catálogo público do Deezer. Uma música sem
  código é encontrada pelo título, como acima.
- *Ferramentas → Tags do MusicBrainz* lista as músicas do seu servidor que não têm essas tags. O Trackhop nunca altera os seus arquivos.

## O caminho inverso: do servidor para o Spotify

Uma playlist que você criou no servidor pode ir para o Spotify ou para o YouTube Music, para compartilhar ou levar com você. Dois servidores também podem acompanhar um ao outro, por
exemplo quando você troca o Plex pelo Jellyfin.

[Transferir playlists entre todos os serviços](transferir-playlist) · [Primeiros passos](primeiros-passos) · Em inglês: [sincronizar o seu próprio servidor](self-hosted-playlist-sync), [Docker](docker), [num NAS](playlist-sync-nas) · [Todas as páginas do guia](./)
