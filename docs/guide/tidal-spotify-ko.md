---
title: "TIDAL 플레이리스트를 Spotify로 무료로 옮기기"
description: "TIDAL의 플레이리스트, 좋아하는 곡, 저장한 앨범, 팔로우한 아티스트를 Spotify로 무료로, 곡 수 제한 없이 옮기고 계속 동기화하세요. 오픈 소스입니다."
lang: ko
i18n: tidal-to-spotify
faq: transfer
---

# TIDAL 플레이리스트를 Spotify로 옮기기

Trackhop은 TIDAL의 플레이리스트, 좋아하는 곡, 저장한 앨범, 팔로우한 아티스트를 Spotify로 옮기고, 그 뒤에도 **계속 동기화**할 수 있습니다. 무료 오픈 소스이며, Trackhop 계정도 곡 수 제한도 없습니다.

## 준비물

- Android 8.0 이상에서 사용할 수 있는 [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) ([F-Droid](https://f-droid.org/packages/com.xlollx.songport/)에서도
  제공), 또는 [Trackhop Desktop](desktop) / [Docker 서버](docker).
- TIDAL 계정과 Spotify 계정.
  Android 앱에서는 무료 Spotify 계정으로 충분합니다. GitHub와 F-Droid 버전은 그대로, Google Play와 AppGallery 버전은 무료 [Trackhop Bridge](google-play-version-ko)를 추가하면 됩니다. 그 외에는 본인의 Spotify 키가 필요하며, Spotify는 Premium 계정에만 키를 내줍니다.
- 무료 TIDAL 개발자 키: 앱이 해당 페이지를 열고 단계를 하나씩 보여 줍니다.

## 단계별 사용 방법

1. **TIDAL 연결**(*계정 → 커넥터 추가 → TIDAL*): 앱이 단계를 하나씩 보여 줍니다.
2. **Spotify 연결**을 선택하세요.
3. *동기화 → 새 동기화*: 원본은 *TIDAL*과 플레이리스트, 대상은 *Spotify*와 *새 플레이리스트 만들기*로 고릅니다. 좋아하는 곡은 양쪽 모두 *좋아요 표시한 곡*을 고르세요. 저장한 앨범과 팔로우한 아티스트는 각각 별도의 동기화입니다.
4. **미리보기**를 열고 실행하세요. Spotify에 없는 것은 동기화 카드의 상태(예: *찾지 못함: 3*)를 누르면 볼 수 있습니다. 영어로 표시되는 Desktop과 Docker에서는 카드의 *Review* 링크를 여세요.

**여러 플레이리스트를 한 번에**: Android 앱에서는 *도구 → 여러 플레이리스트 전송*. Desktop과 Docker에서는 *Playlists*에서 TIDAL을 열고 플레이리스트를 선택한 뒤, *Copy the ticked playlists to*에서 Spotify를 고르고, 계속 동기화하려면 *Keep them in sync (daily)*도 선택한 다음 *Copy*를 누르세요. 복사는 미리보기 없이 바로 시작됩니다.

## 알아 두면 좋은 점

- 내 Spotify 키가 있으면 TIDAL이 제공하는 녹음 코드인 ISRC로 곡을 찾습니다. 같은 녹음이 Spotify에 있으면 바로 그 곡이 나옵니다. 키 없는 로그인은 이 코드로 검색할 수 없어 제목, 아티스트, 길이로 판단합니다.
- 반대 방향: [Spotify에서 TIDAL로](spotify-tidal-ko).

[시작하기](getting-started-ko) · [문제 해결](troubleshooting-ko) · [모든 가이드 페이지](./)

{% include related-transfers.html %}
