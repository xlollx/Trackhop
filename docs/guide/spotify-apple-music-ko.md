---
title: Spotify 플레이리스트를 Apple Music으로 옮기기
description: 물 오픈 소스 Android 앱으로 Spotify 플레이리스트와 좋아요 표시한 곡을 Apple Music으로 옮기고 계속 동기화하세요. Trackhop 계정도, 곡 수 제한도, Mac도 필요 없습니다.
lang: ko
i18n: spotify-apple
faq: transfer
---

# Spotify 플레이리스트를 Apple Music으로 옮기기

Apple Music으로 갈아타거나 두 서비스를 함께 사용하시나요? Trackhop은 Spotify 플레이리스트와 좋아요 표시한 곡을 Apple
Music으로 복사하고, 원하면 이후에도 **계속 동기화합니다**. Android 휴대폰에서 작동하는 무료 오픈 소스 앱이며,
Trackhop 계정은 필요 없고 동기화할 수 있는 곡 수에도 제한이 없습니다.

## 준비물

- Android 8.0 이상에서 사용할 수 있는 [Trackhop](https://github.com/xlollx/Trackhop/releases/latest)([F-Droid](https://f-droid.org/packages/com.xlollx.songport/)에서도 받을 수 있습니다).
- Apple Music 구독과 Spotify 계정.
  Android 앱에서는 무료 Spotify 계정으로 충분합니다. GitHub와 F-Droid 버전은 그대로, Google Play와 AppGallery 버전은 무료 [Trackhop Bridge](google-play-version)를 추가하면 됩니다. 그 외에는 본인의 Spotify 키가 필요하며, Spotify는 Premium 계정에만 키를 내줍니다. 본인의 키를 사용하면 앱은 내가 만들었거나 협업하는 플레이리스트만 읽을 수 있습니다.

## 단계별 안내

1. **Spotify 연결**(*계정 → 커넥터 추가 → Spotify*).
2. **Apple Music 연결**: 앱 안에 열리는 Apple의 공식 페이지에서 Apple ID로 로그인하세요.
3. **플레이리스트 한 개:** *동기화 → 새 동기화*에서 원본은 *Spotify*와 플레이리스트(또는 *좋아요 표시한 곡*)로,
   대상은 *Apple Music*과 *새 플레이리스트 만들기*로 선택하세요. **여러 개를 한 번에:** *도구 → 여러 플레이리스트 전송*을 사용하세요.
4. **미리보기를 확인하고** 실행한 다음, 선택이 필요한 몇 곡은 **검토**에서 처리하세요.

## 알아 두면 좋은 점

- Apple Music에서 ISRC 코드를 제공하는 경우에는 그 코드로 곡을 매칭하고, 그렇지 않으면 제목, 아티스트, 길이를
  기준으로 찾습니다. 매칭이 불확실한 곡도 추가될 수 있습니다. 그런 곡은 찾지 못한 곡처럼 나중에 추천 후보와 함께 검토에 표시됩니다.
- Apple ID로 로그인한 경우에는 Apple Music으로 동기화할 때 Spotify 플레이리스트에서 사라진 곡을 Apple Music에서도
  삭제합니다. 개발자 토큰을 사용하면 삭제할 수 없습니다. Apple의 API는 앱이 플레이리스트에 곡을 추가하는 것은 허용하지만
  삭제하는 것은 허용하지 않기 때문입니다. 따라서 새 곡만 추가하고, Spotify 플레이리스트에서 사라진 곡이 있으면 그 사실을 보고서에 표시합니다.
- 컴퓨터에서는 [Trackhop Desktop](desktop)과 [Docker](docker)가 [브라우저를 통해](desktop#sign-in-with-the-browser) Apple Music에 로그인합니다(미리보기).

[시작하기](getting-started) · [Apple Music에서 Spotify로 옮기기](apple-music-to-spotify) · [모든 가이드 페이지](./)

{% include related-transfers.html %}
