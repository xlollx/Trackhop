---
title: YouTube Music 플레이리스트를 Spotify로 옮기기
description: YouTube Music 플레이리스트와 좋아요 표시한 곡을 Spotify에 물료로 복사하고 계속 동기화하세요. Android, Windows, macOS, Linux, Docker에서 Trackhop 계정 없이 사용할 수 있는 오픈 소스입니다.
lang: ko
i18n: ytm-spotify
faq: transfer
---

# YouTube Music 플레이리스트를 Spotify로 옮기기

Trackhop으로 YouTube Music 플레이리스트와 좋아요 표시한 곡을 Spotify로 옮기고, 이후에는 수동이나 예약 실행으로 **계속 동기화**할 수
있습니다. 무료 오픈 소스이며 Trackhop 계정은 필요 없습니다. 모든 작업은 휴대폰이나
컴퓨터에서 이루어집니다.

## 준비물

- Android 8.0 이상에서 사용할 수 있는 [Trackhop](https://github.com/xlollx/Trackhop/releases/latest)([F-Droid](https://f-droid.org/packages/com.xlollx.songport/)에서도
  제공), Windows, macOS, Linux용 [Trackhop Desktop](desktop) 또는
  [Docker 서버](docker).
- YouTube Music에 사용할 Google 계정과 Spotify 계정.
  Android 앱에서는 무료 Spotify 계정으로 충분합니다. GitHub와 F-Droid 버전은 그대로, Google Play와 AppGallery 버전은 무료 [Trackhop Bridge](google-play-version)를 추가하면 됩니다. 그 외에는 본인의 Spotify 키가 필요하며, Spotify는 Premium 계정에만 키를 내줍니다.

## 단계별 안내

1. **YouTube Music 연결** (*계정 → 커넥터 추가 → YouTube Music*): Google 페이지에서 로그인하세요.
2. **Spotify 연결**.
3. **플레이리스트가 하나일 때:** *동기화 → 새 동기화*에서 원본으로 *YouTube Music*과 플레이리스트(또는
   *좋아요 표시한 곡*)를, 대상으로 *Spotify*와 *새 플레이리스트 만들기*를 선택하세요.
   **여러 개를 한 번에 옮길 때:** *도구 → 여러 플레이리스트 전송*을 사용하세요.
   이 기능은 Android 앱에 있습니다. Desktop과 Docker에서는 *Playlists*에서 서비스를 열어 플레이리스트를 선택하고, *Copy the ticked playlists to*에서 Spotify를 고르고, 계속 동기화하려면 *Keep them in sync (daily)*도 선택한 다음 *Copy*를 누르세요. 복사는 미리보기 없이 바로 시작됩니다.
   좋아요 표시한 곡, 앨범, 아티스트는 각각 따로 동기화를 만드세요. 본인의 Google 키를 사용하면 Trackhop은 플레이리스트와 좋아요 표시한 곡만 읽을 수 있습니다.
   *여러 플레이리스트 전송*은 플레이리스트에 이미 있는 두 서비스 사이의 동기화를 다시 사용하고, *새 동기화*는 동기화를 하나 더 만듭니다.
4. **미리보기**로 확인하고 실행한 뒤, Spotify에 없는 곡이 있는지 **검토**에서 확인하세요.

## 알아 두면 좋은 점

- YouTube Music에는 노래와 동영상이 섞여 있습니다. 동영상 제목은 "아티스트 - 제목" 형식으로 읽어 Spotify에서
  곡을 찾습니다. Spotify에 그 곡의 다른 버전만 있으면 Trackhop이 그 버전을 추가할 수 있습니다.
  불확실한 매칭은 동기화한 뒤 **검토**에 표시됩니다. 리마스터처럼 다른 버전이어도 거기에 표시되지 않을 수 있으니,
  버전이 중요하면 플레이리스트도 확인하세요.
- YouTube Music 플레이리스트에 곡이 추가되면 예약 동기화가 Spotify도 최신 상태로 유지합니다. **삭제도 반영**을
  켜면 원본에서 삭제한 곡도 반영됩니다.
- 반대로 옮기려면 [Spotify에서 YouTube Music으로](spotify-to-youtube-music)를 참고하세요.

[시작하기](getting-started) · [문제 해결](troubleshooting) · [모든 가이드 페이지](./)

{% include related-transfers.html %}
