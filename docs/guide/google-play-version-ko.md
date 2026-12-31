---
bridge: false
title: "Google Play 버전에서 Spotify 등을 쓰는 세 단계"
description: "Google Play의 Trackhop이 Spotify, YouTube Music, Amazon Music에 로그인하지 못하나요? 무료 Trackhop Bridge를 세 단계로 추가하거나, 모두 들어 있는 GitHub 버전으로 바꾸세요."
lang: ko
i18n: google-play-version
---

# Google Play 버전에서 Spotify 등을 쓰는 세 단계

Google Play의 Trackhop은 서비스의 공식 인터페이스만 사용합니다. 그중에는 보통 사람에게 없는 것을 요구하는 서비스가 있습니다. Spotify는 본인의 개발자 앱을, YouTube Music은 Google Cloud 키를 요구하고, Amazon Music에는 공개된 인터페이스가 아예 없습니다. 무료 앱 **Trackhop Bridge**는 이 모두에 간편 로그인을 더합니다. 브라우저에서처럼 서비스의 자체 페이지에서 로그인하면 끝입니다.

<p><a class="button-dl" href="https://github.com/xlollx/Trackhop-Bridge/releases/latest">Trackhop Bridge 다운로드</a></p>

## 시작하기 전에

간편 로그인은 공식 API가 아니라 서비스의 웹 플레이어가 쓰는 웹 인터페이스를 사용합니다. 이는 해당 서비스의 이용 약관에 어긋나고, 서비스가 무언가를 바꾸면 작동하지 않을 수 있으며, 최악의 경우 서비스가 로그인한 계정을 제한할 수도 있습니다. 비밀번호는 서비스 페이지에서만 입력하며 저장되지 않습니다. 자세한 내용: [Connector plugins](/plugin-interface)(영어).

## 1. 다운로드

휴대폰에서 이 페이지를 열고 **Trackhop Bridge 다운로드**를 누르세요. 열린 페이지에서 이름이 `.apk`로 끝나는 파일(*Assets* 아래)을 누릅니다. 브라우저가 파일이 유해할 수 있다고 알릴 수 있는데, Google Play 밖의 모든 앱에 나오는 경고입니다. Bridge는 오픈 소스이며, 코드는 [GitHub](https://github.com/xlollx/Trackhop-Bridge)에 있습니다.

## 2. 설치를 한 번 허용

다운로드한 파일을 여세요. 브라우저가 앱을 설치해도 되는지 Android가 묻습니다. **설정**을 누르고 이 출처의 설치를 허용한 뒤, 돌아가서 **설치**를 누르세요. 한 번만 하면 되고, 나중에 스위치를 다시 꺼도 됩니다.

## 3. 열고 로그인

**Trackhop Bridge**를 열고 **Spotify** 같은 서비스를 누르세요. 안내를 읽고 Spotify의 자체 페이지에서 로그인하면 끝입니다. Trackhop으로 돌아오면 *계정 › 커넥터 추가*에 간편 로그인이 되는 Spotify가 나옵니다. Bridge는 자신의 새 버전이 나오면 알려 줍니다.

## 또는: 모두 들어 있는 앱 하나

[GitHub의 Trackhop APK](https://github.com/xlollx/Trackhop/releases/latest)(와 [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) 버전)에는 이 로그인이 이미 들어 있어 Bridge가 필요 없고, GitHub 버전은 업데이트도 한 번의 탭으로 설치합니다. Google Play 버전을 삭제하기 전에 백업을 저장하고(*설정 › 백업 및 복원*) 파일을 앱 밖에 보관하세요. 앱을 삭제하면 앱의 데이터도 지워집니다. 그런 다음 삭제하고, 이 버전을 설치한 뒤 백업을 복원하세요. 단계별 방법은 [Switching between builds](versions#switching-between-builds)(영어)에 있습니다.

[시작하기](getting-started-ko) · [문제 해결](troubleshooting-ko) · [모든 가이드 페이지](./)
