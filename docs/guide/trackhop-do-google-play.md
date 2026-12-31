---
bridge: false
title: "Spotify e mais na versão do Google Play, em três passos"
description: "O Trackhop do Google Play não entra no Spotify, YouTube Music ou Amazon Music? Adicione o app gratuito Trackhop Bridge, ou use a versão do GitHub."
lang: pt-BR
i18n: google-play-version
---

# Spotify e mais na versão do Google Play, em três passos

O Trackhop do Google Play usa só as interfaces oficiais dos serviços. Algumas pedem coisas que uma pessoa comum não tem: o Spotify quer um app de desenvolvedor seu, o YouTube Music uma chave do Google Cloud, e o Amazon Music não tem nenhuma interface aberta. O app gratuito **Trackhop Bridge** adiciona o login rápido para todos eles: você entra na página do próprio serviço, como em um navegador, e só.

<p><a class="button-dl" href="https://github.com/xlollx/Trackhop-Bridge/releases/latest">Baixar o Trackhop Bridge</a></p>

## Antes de começar

O login rápido usa as mesmas interfaces web dos players dos serviços, não as APIs oficiais. Isso vai contra os termos de uso desses serviços, pode parar de funcionar quando um serviço muda algo e, no pior caso, um serviço pode restringir a conta com que você entra. A senha é digitada só na página do serviço e nunca é guardada. Mais detalhes: [Connector plugins](/plugin-interface) (em inglês).

## 1. Baixe

Abra esta página no celular e toque em **Baixar o Trackhop Bridge**. Na página que se abre, toque no arquivo cujo nome termina em `.apk` (em *Assets*). O navegador pode dizer que o arquivo talvez seja prejudicial: é o aviso que aparece para qualquer app de fora do Google Play. O Bridge tem código aberto: ele está no [GitHub](https://github.com/xlollx/Trackhop-Bridge).

## 2. Permita a instalação, uma vez só

Abra o arquivo baixado. O Android pergunta se o navegador pode instalar apps: toque em **Configurações**, permita instalações dessa fonte, volte e toque em **Instalar**. É só uma vez; depois você pode desligar a chave de novo.

## 3. Abra e entre

Abra o **Trackhop Bridge** e toque no serviço, por exemplo **Spotify**. Leia o aviso, entre na página do Spotify e pronto: de volta ao Trackhop, *Contas › Adicionar conector* agora mostra o Spotify com o login rápido. O Bridge avisa quando sai uma versão nova dele.

## Ou então: um app só, com tudo dentro

O [APK do Trackhop no GitHub](https://github.com/xlollx/Trackhop/releases/latest) (e a versão do [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)) já inclui esses logins, então o Bridge não é necessário, e a versão do GitHub instala as próprias atualizações com um toque. Antes de desinstalar a versão do Google Play, salve um backup (*Configurações › Backup e restauração*) e guarde o arquivo fora do app: desinstalar apaga os dados dele. Depois desinstale, instale esta versão e restaure o backup, passo a passo em [Switching between builds](versions#switching-between-builds) (em inglês).

[Primeiros passos](primeiros-passos) · [Solução de problemas](solucao-de-problemas) · [Todas as páginas do guia](./)
