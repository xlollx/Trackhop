---
title: "Solução de problemas: Spotify, Apple Music e mais"
description: "Como resolver os erros que o Trackhop mostra no registro, serviço por serviço: Spotify, Apple Music, Amazon Music, YouTube Music e servidores próprios."
lang: pt-BR
i18n: troubleshooting
---

# Solução de problemas

Todo erro que aparece no app também está em *Configurações → Avançado → Registro*. Se o que você vê não está aqui, veja [Relatar um problema](relatar-um-problema).

## Spotify

**"O Spotify recusou a solicitação (Forbidden)" com a sua própria chave.** Desde fevereiro de 2026, apps no *Development Mode* do Spotify só leem as playlists que a conta conectada criou ou em que colabora: não as de outras pessoas, nem as feitas pelo Spotify (Discover Weekly, Release Radar, mixes editoriais). As suas playlists e músicas curtidas funcionam. Elas também só atendem as contas listadas no *User Management* do app, em developer.spotify.com. Para a playlist de outra pessoa, copie as músicas para uma playlist sua no Spotify e sincronize essa, ou use a via rápida (*Spotify (web)*), que lê qualquer playlist que a sua conta possa abrir.

**"Spotify did not hand out a token".** A sessão web precisa de um novo login: *Contas → Spotify (web) → Desconectar* e conecte de novo.

## Apple Music

**"A biblioteca precisa de uma assinatura ativa do Apple Music".** A Apple só deixa assinantes lerem e editarem uma biblioteca. Sem assinatura, o Apple Music não pode ser origem nem destino.

**As músicas não saem do Apple Music.** Com um token de desenvolvedor, o Trackhop usa a API da Apple, que não consegue remover músicas de uma playlist: sincronizações que espelham remoções para o Apple Music só adicionam, e o relatório diz isso. Conecte o Apple Music com o login do ID Apple e as remoções passam a funcionar.

## Amazon Music

**"The Amazon session has expired" ou "served the player to a signed-out visitor".** A sessão da Amazon acabou: *Contas → Amazon Music → Desconectar* e conecte de novo. Se a tela de login não fechar sozinha, toque em *Concluído*.

**"Amazon Music updated its web player (… is no longer known)".** A Amazon mudou o player e o conector precisa de atualização. Veja [Amazon Music capture](amazon-music-capture) (em inglês) e abra uma issue.

**Não dá para tornar uma playlist da Amazon pública ou privada pelo Trackhop.** Mude isso no Amazon Music. Renomear funciona: com o app do GitHub ou do F-Droid, ou com o Trackhop Bridge 1.11.0 ou mais novo.

## YouTube Music

**Pausas longas em uma primeira sincronização grande.** Depois de muitas buscas, o Google desacelera o endereço de onde elas vêm; o app espera o tempo pedido e continua. Uma primeira sincronização de mil músicas pode levar uma ou duas horas; as seguintes só buscam o que é novo.

**Via oficial: "Access blocked: Trackhop has not completed the Google verification process".** Com a sua própria chave do Google, o seu Gmail precisa estar entre os **usuários de teste** da chave (Google Auth Platform › Audience › Test users), e o login tem que ser com essa mesma conta. Este e os outros erros do Google (redirect_uri_mismatch, invalid_client, desconectado toda semana…), com a solução: [YouTube Music com a sua chave do Google](youtube-google-key) (em inglês).

**Via oficial: "quota exceeded".** A YouTube Data API permite cerca de 100 buscas por dia por chave. Para playlists grandes, use a via rápida.

## Servidores próprios {#personal-servers}

**Ampache: "O Ampache recusou a senha".** O Trackhop se conecta ao Ampache pela API Subsonic dele, com *Subsonic / Navidrome*. O Ampache confere esses logins com uma **senha do Subsonic** separada, nunca com a senha da página web. No Ampache, abra *Preferências → Conta*, defina uma *senha do Subsonic* (ou copie a sua *chave de API*), salve e informe essa no Trackhop como senha. O nome de usuário continua o mesmo.

**Plex: para onde vai uma playlist nova?** Uma sincronização que "cria uma nova playlist" faz uma playlist de música no servidor, como os apps do Plex: ela aparece em *Playlists* no Plex.

## Um login web não conecta

As vias rápidas fazem o login na página do próprio serviço. Se a página lembra de uma conta antiga (muitas vezes uma com login do Google) e o conector continua desconectado, use *⋮ → Recomeçar do zero* no conector: ele sai da conta e esquece o que o Trackhop guardava daquele site. Depois conecte de novo. A sua conta no serviço não é alterada. Se mesmo assim não conectar, [relate o problema](relatar-um-problema) em *Configurações → Avançado → Registro*: o relatório diz até onde o login chegou.

## As sincronizações agendadas não rodam

Alguns celulares (Samsung, Xiaomi, Huawei, Oppo) encerram apps em segundo plano. Abra *Configurações → Sincronização → Sincronizações agendadas não rodam? → Abrir configurações de bateria* e tire o Trackhop da otimização de bateria. Uma sincronização agendada que o sistema interrompe continua sozinha depois ("paused by the system … will resume" no registro é normal).

**A sincronização em segundo plano é estável?** Uma sincronização agendada roda com o app fechado e volta a valer depois que o celular reinicia. O momento exato é decidido pelo Android: ela pode começar alguns minutos depois, e ainda mais tarde com a economia de bateria. A página *Sincronizações* mostra quando cada uma rodou pela última vez e quando será a próxima. Se você quer horários fixos, dia e noite, rode-as em um computador que fique ligado, com [Docker](docker) ou [Trackhop Desktop](desktop).

## Uma sincronização quer remover muitas músicas

Com *Espelhar remoções* ligado, se uma sincronização for remover mais de 10 músicas e mais de um quarto do destino, as remoções ficam em espera, mas as músicas novas entram do mesmo jeito: o status mostra *Remoções pendentes*. Em uma sincronização *Bidirecional*, bastam duas, se forem um quarto das músicas em comum. Toque no status para abrir a **prévia**: se a origem perdeu mesmo essas músicas, marque *Remover estas … faixas do destino* (nas músicas curtidas, *Descurtir estas … músicas*) e execute por ali; se não, o serviço entregou uma lista incompleta e nada deve ser removido. Só uma sincronização de mão única com *A origem se renova sozinha* ligado remove tanta coisa sem perguntar. As duplicatas do destino (a mesma música duas vezes, em duas versões) também aparecem aqui. Se o próprio serviço conta mais músicas do que entregou, a sincronização pode parar sem mudar nada, e avisa.

Uma sincronização em **Guardar todas as faixas (arquivo)** nunca remove nada, por isso nunca tem remoções em espera: o destino só cresce.

## Um link colado não é reconhecido

Use o link de compartilhamento da playlist (open.spotify.com/playlist/…, music.youtube.com/playlist?list=…, music.apple.com/…, os links curtos do Spotify também). Links de álbuns e artistas não são playlists.

## Pausar e parar não agem na hora

Eles agem entre uma etapa e outra. Durante uma etapa longa (ler uma playlist grande, abrir um player web), o cartão avisa que vai parar após a etapa atual.

[Primeiros passos](primeiros-passos) · [Manter as playlists sincronizadas](manter-playlists-sincronizadas) · [Todas as páginas do guia](./)
