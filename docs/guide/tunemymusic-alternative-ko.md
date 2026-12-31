---
title: 무료 오픈 소스 TuneMyMusic 대안
description: "곡 수 제한이 없는 무료 오픈 소스 TuneMyMusic 대안. Trackhop은 Spotify, Apple Music, YouTube Music 간에 플레이리스트를 옮기고 자동으로 동기화합니다."
lang: ko
i18n: tunemymusic
---

# 무료 오픈 소스 TuneMyMusic 대안

[TuneMyMusic](https://www.tunemymusic.com)은 음악 서비스 간에 플레이리스트를 옮겨 주는 웹 서비스입니다. Trackhop도 같은 전송 기능을 제공하지만, 여기서 끝나지 않고 이후에도 **플레이리스트를 계속 동기화합니다**. 정해진 주기에 따라 자동으로 실행되며, 무료이고 별도 계정이나 곡 수 제한도 없습니다. 사용자의 휴대폰이나 컴퓨터에서 직접 실행되므로 음악 계정을 다른 곳에 맡기지 않아도 됩니다.

## 한눈에 비교

| | Trackhop | TuneMyMusic |
|---|---|---|
| 가격 | 모든 기능 무료 | 무료로 사용해 볼 수 있지만 무료 전송 곡 수 제한 있음; Premium에서 무제한 전송 |
| 플레이리스트 동기화 유지 | 매시간부터 매주까지 원하는 주기로 동기화하며, 추가된 곡을 반영하고 원하면 삭제도 반영 | Premium에서 자동 동기화 제공 |
| 계정 | 필요 없음 | 웹사이트를 통해 음악 서비스 계정 연결 |
| 실행 위치 | Android 휴대폰, 컴퓨터([Windows, macOS, Linux](desktop)) 또는 사용자의 서버([Docker](docker)) | 브라우저 |
| 음악 로그인 정보 보관 주체 | 사용자 기기에만 암호화되어 저장 | 각 음악 계정에 대한 접근 권한을 서비스에 부여 |
| 개인 음악 서버 | Navidrome 및 기타 Subsonic 서버, Jellyfin, Plex | 지원 서비스 목록에 없음 |
| 소스 코드 | 공개(AGPL-3.0) | 공식 페이지에 언급 없음 |

{% include rival-facts.html of="tunemymusic" %}

## 이럴 때는 TuneMyMusic이 더 적합합니다

- 아무것도 설치하지 않고 **브라우저에서 빠르게 옮기고 싶을 때**.
- KKBOX, Pandora처럼 Trackhop에서 연결할 수 없는 서비스를 이용할 때.

## 이럴 때는 Trackhop이 더 적합합니다

- **서비스를 바꾼 뒤에도 기존 서비스를 그대로 두었거나**, 두 서비스를 동시에 사용하면서 같은 플레이리스트를 양쪽에서 자동으로 최신 상태로 유지하고 싶을 때.
- 곡이 많은 **대용량 플레이리스트**나 라이브러리 전체를 제한이나 구독 없이 옮기고 싶을 때.
- **온라인 서비스에 음악 계정을 맡기고 싶지 않을 때**.
- **Navidrome, Jellyfin 또는 Plex**를 이용해 내 음악을 스트리밍 서비스와 같은 플레이리스트에 담고 싶을 때.

## Trackhop으로 옮기기

1. Android에 [Trackhop](getting-started)을 설치하거나 컴퓨터에 [Trackhop Desktop](desktop)을 설치하세요.
2. **계정**에서 두 서비스를 연결하세요.
3. **동기화 → 새 동기화**에서 원본 플레이리스트와 대상을 선택하고 실행 주기를 정하세요. 여러 플레이리스트를 한 번에 옮기려면 **도구 → 여러 플레이리스트 전송**을 사용하세요. 이
   기능은 Android 앱에 있습니다. Desktop과 Docker에서는 **플레이리스트**에서 서비스를 열고 플레이리스트와 복사할 대상을 선택한 뒤 **복사**를 누르세요.
4. 대상 서비스에 없는 몇 곡은 **검토** 화면에서 확인하세요. Trackhop이 대체 곡을 제안합니다. 추가된 곡 중 매칭이 불확실한 곡도 여기에 표시되니 함께 확인하세요.

단계별 가이드: [Spotify에서 YouTube Music으로](spotify-to-youtube-music) ·
[Apple Music에서 Spotify로](apple-music-to-spotify) · [Spotify에서 TIDAL로](spotify-to-tidal) ·
[Spotify에서 Navidrome, Jellyfin 또는 Plex로](spotify-to-navidrome-jellyfin).

## 자주 묻는 질문

**Trackhop은 정말 무료인가요?** 네. AGPL-3.0 라이선스로 배포되는 자유 소프트웨어이며, 유료 요금제도 곡 수 제한도 없습니다. 어떤 빌드에도 광고가 없습니다.

**iPhone에서도 사용할 수 있나요?** {% include iphone-app.html no="iPhone 앱은 없습니다." %} 컴퓨터에서는 [Trackhop Desktop](desktop)이 휴대폰 앱과 같은 기능을 제공합니다. 홈 서버에서는 [Docker](docker)로 동기화를 24시간 내내 실행할 수 있으며, Docker의 웹 페이지를 iPhone 홈 화면에 추가해 사용할 수도 있습니다.
Desktop과 Docker에서는 Spotify에 본인의 키가 필요하며, Spotify는 Premium 계정에만 키를 내줍니다.
그곳의 Apple Music과 Amazon Music은 [브라우저를 통한](desktop#sign-in-with-the-browser) 미리보기입니다. Linux와 Docker에서 Amazon Music은 안내문에 동의해야만 작동합니다.

{% include iphone-alpha.html %}

**좋아요 표시한 곡과 앨범도 옮길 수 있나요?** 좋아요 표시한 곡, 저장한 앨범, 팔로우한 아티스트도 플레이리스트와 마찬가지로 동기화 원본으로 사용할 수 있습니다.

[모든 가이드 페이지](./) · [Soundiiz 대안](soundiiz-alternative)
