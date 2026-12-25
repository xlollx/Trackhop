---
title: Deezer 플레이리스트를 Spotify로 옮기기
description: Deezer 플레이리스트와 즐겨찾기 곡을 Spotify로 옮기고 계속 동기화하세요. Android, Windows, macOS, Linux, Docker에서 비용 없이 사용할 수 있는 오픈 소스입니다.
lang: ko
i18n: deezer-spotify
faq: transfer
---

# Deezer 플레이리스트를 Spotify로 옮기기

Trackhop으로 Deezer 플레이리스트와 즐겨찾기 곡을 Spotify로 복사하고 **계속 동기화할 수 있어요**.
비용 없이 제공되는 오픈 소스 앱이며, Trackhop 계정도 필요 없고 곡 수 제한도 없어요.

## 준비물

- Android 8.0 이상에서 사용할 수 있는 [Trackhop](https://github.com/xlollx/Trackhop/releases/latest) ([F-Droid](https://f-droid.org/packages/com.xlollx.songport/)에서도
  제공), 또는 [Trackhop Desktop](desktop) / [Docker 서버](docker).
- Deezer 계정과 Spotify 계정.
  Android 앱에서는 무료 Spotify 계정으로 충분합니다. GitHub와 F-Droid 버전은 그대로, Google Play와 AppGallery 버전은 무료 [Trackhop Bridge](google-play-version)를 추가하면 됩니다. 그 외에는 본인의 Spotify 키가 필요하며, Spotify는 Premium 계정에만 키를 내줍니다.

## 단계별 사용 방법

1. *계정 → 커넥터 추가 → Deezer*에서 **Deezer 연결**을 선택한 다음, Deezer 페이지에서 로그인하세요. Trackhop에는 자체 Deezer 앱이 없으므로 신규 사용자에게는 공식 Deezer 로그인이 제공되지 않아요(앱의 *Deezer가 없는 이유는?*에서 설명합니다). 이 로그인 방식은 GitHub, F-Droid, Desktop, Docker 버전에서 제공돼요.
2. **Spotify 연결**을 선택하세요.
3. *동기화 → 새 동기화*: 원본은 *Deezer*와 플레이리스트, 대상은 *Spotify*와 *새 플레이리스트 만들기*로 고릅니다. 좋아하는 곡은 양쪽 모두 *좋아요 표시한 곡*을 고르세요. 저장한 앨범과 팔로우한 아티스트는 이 로그인으로는 옮길 수 없고, Deezer 공식 API(아래 참고)로만 옮길 수 있습니다.
4. **미리보기**를 열고 실행하세요. Spotify에 없는 것은 동기화 카드의 상태(예: *찾지 못함: 3*)를 누르면 볼 수 있습니다. 영어로 표시되는 Desktop과 Docker에서는 카드의 *Review* 링크를 여세요.

**여러 플레이리스트를 한 번에**: Android 앱에서는 *도구 → 여러 플레이리스트 전송*. Desktop과 Docker에서는 *Playlists*에서 Deezer를 열고 플레이리스트를 선택한 뒤, *Copy the ticked playlists to*에서 Spotify를 고르고, 계속 동기화하려면 *Keep them in sync (daily)*도 선택한 다음 *Copy*를 누르세요. 복사는 미리보기 없이 바로 시작됩니다.

## 알아 두면 좋은 점

- Deezer Family 요금제를 사용 중이라면 원하는 플레이리스트가 있는 프로필을 선택하세요(로그인 후
  앱에서 물어봐요. 나중에는 *계정 → ⋮ → Deezer 프로필*에서 변경할 수 있어요).
- Deezer 공식 API를 이용할 때는(이미 앱 ID가 있는 사용자만 해당합니다. Trackhop에는 자체 앱 ID가 없고
  Deezer도 더 이상 새로 발급하지 않아요) 플레이리스트의 곡에 ISRC 코드가 없으므로 제목, 아티스트, 앨범,
  길이를 기준으로 매칭해요. 간편 로그인을 사용하면 ISRC도 읽어 와요. 매칭이 불확실한 곡도 추가될 수
  있어요. 그런 곡은 나중에 검토에 표시되니 확인해 주세요.
- 공개 Deezer 플레이리스트는 Deezer에 로그인하지 않아도 링크만으로 동기화할 수 있어요.
- 같은 방법으로 YouTube Music, Apple Music, TIDAL, Amazon Music, Navidrome, Jellyfin, Plex로도 옮길 수 있어요.

[시작하기](getting-started) · [문제 해결](troubleshooting) · [모든 가이드 페이지](./)

{% include related-transfers.html %}
