---
title: 무료 오픈 소스 Soundiiz 대안
description: "곡 수 제한이 없는 무료 오픈 소스 Soundiiz 대안. Trackhop은 Spotify, Apple Music, YouTube Music 간에 플레이리스트를 옮기고 계속 동기화합니다."
lang: ko
i18n: soundiiz
---

# 무료 오픈 소스 Soundiiz 대안

[Soundiiz](https://soundiiz.com)는 음악 서비스 간에 플레이리스트를 옮겨 주는 웹 서비스입니다. Trackhop도 같은 방식으로 플레이리스트를 옮길 수 있지만, 그다음 단계인 **시간이 지나도 플레이리스트를 똑같이 유지하는 일**에 초점을 맞춥니다. 정해진 주기에 따라 자동으로 동기화하며, Trackhop 계정이나 구독이 필요 없고 곡 수와 플레이리스트 수에 제한이 없습니다. 사용자의 휴대폰이나 컴퓨터에서 직접 실행되므로 음악 계정을 제3자에게 맡기지 않습니다.

## 한눈에 비교

| | Trackhop | Soundiiz |
|---|---|---|
| 가격 | 모든 기능 무료 | 무료 요금제는 제한 있음, 유료 요금제에서 더 많은 기능 제공 |
| 플레이리스트 옮기기 | 한 번에 모두 또는 하나씩, 곡 수 제한 없음 | 무료 요금제: 한 번에 플레이리스트 하나, 선택할 수 있는 곡 수 제한, 여러 플레이리스트 일괄 전송은 유료 |
| 플레이리스트 동기화 유지 | 매시간부터 매주까지 원하는 주기로 동기화하고, 새 곡 추가는 무료로 반영하고, 원하면 삭제도 반영 | 무료 요금제: 동기화 1개, 유료 요금제에서 더 많은 동기화 제공 |
| 계정 | 필요 없음 | Soundiiz 계정 |
| 실행 위치 | Android 휴대폰, 컴퓨터([Windows, macOS, Linux](desktop)), 사용자의 서버([Docker](docker)) | 브라우저 또는 iPhone 및 Android 앱 |
| 음악 로그인 정보 보관 주체 | 사용자 기기에만 암호화되어 저장 | 각 음악 계정에 대한 접근 권한을 서비스에 부여 |
| 개인 음악 서버 | Navidrome 및 기타 Subsonic 서버, Jellyfin, Plex | 목록에 있음: Navidrome 및 기타 Subsonic 서버, Jellyfin, Emby, Plex |
| 소스 코드 | 공개(AGPL-3.0) | 공식 페이지에 언급 없음 |

{% include rival-facts.html of="soundiiz" %}

## 이럴 때는 Soundiiz가 더 적합합니다

- 아무것도 설치하지 않고 **브라우저에서 한 번만 옮기고 싶을 때**.
- Beatport나 Pandora처럼 Trackhop에 연결할 수 없는 서비스를 이용할 때.

## 이럴 때는 Trackhop이 더 적합합니다

- **두 서비스를 계속 사용하면서**(집에서는 Spotify, 차에서는 YouTube Music, 개인 파일은 Navidrome 서버에서) 어디서든 같은 플레이리스트가 알아서 최신 상태로 유지되기를 원할 때.
- **플레이리스트가 아주 길거나** 개수가 많아서 여러 번 나눠 옮기고 싶지 않을 때.
- **온라인 서비스에 음악 계정을 맡기고 싶지 않을 때**.
- 플레이리스트를 파일로 **백업**하고, 백업 주기도 정하고 싶을 때.

## Trackhop으로 옮기기

1. Android에 [Trackhop](getting-started)을 설치하거나 컴퓨터에 [Trackhop Desktop](desktop)을 설치하세요.
2. **계정**에서 두 서비스를 연결하세요.
3. **동기화 → 새 동기화**에서 원본 플레이리스트와 대상을 선택하고 실행 주기를 정하세요. 라이브러리 전체를 한 번에 옮기려면 **도구 → 여러 플레이리스트 전송**을 사용하세요. 이
   기능은 Android 앱에 있습니다. Desktop과 Docker에서는 **플레이리스트**에서 서비스를 열고 플레이리스트와 복사할 대상을 선택한 뒤 **복사**를 누르세요. 좋아요
   표시한 곡, 앨범, 아티스트는 두 서비스가 모두 지원하면 각각 따로 동기화를 만드세요(아티스트는 Apple Music으로 옮길 수 없습니다).
4. 대상 서비스에서 찾을 수 없는 몇 곡은 **검토** 화면에서 확인하세요. Trackhop이 대체 곡을 제안합니다. 추가된 곡 중 매칭이 불확실한 곡도 여기에 표시되니 함께 확인하세요.

단계별 가이드: [Spotify에서 YouTube Music으로](spotify-to-youtube-music) ·
[Apple Music에서 Spotify로](apple-music-to-spotify) · [Spotify에서 TIDAL로](spotify-to-tidal) ·
[Spotify에서 Navidrome, Jellyfin 또는 Plex로](spotify-to-navidrome-jellyfin).

## 자주 묻는 질문

**Trackhop은 정말 무료인가요?** 네. AGPL-3.0 라이선스로 배포되는 자유 소프트웨어이며, 유료 요금제도 결제해야 사용할 수 있는 기능도 없습니다. 어떤 빌드에도 광고가 없습니다.

**iPhone에서도 사용할 수 있나요?** {% include iphone-app.html no="iPhone 앱은 없습니다." %} 컴퓨터에서는 [Trackhop Desktop](desktop)이 휴대폰 앱과 같은 기능을 제공합니다. 홈 서버에서는 [Docker](docker)로 동기화를 24시간 내내 실행할 수 있으며, Docker의 웹 페이지를 iPhone 홈 화면에 추가해 사용할 수도 있습니다.
Desktop과 Docker에서는 Spotify에 본인의 키가 필요하며, Spotify는 Premium 계정에만 키를 내줍니다.
그곳의 Apple Music과 Amazon Music은 [브라우저를 통한](desktop#sign-in-with-the-browser) 미리보기입니다. Linux와 Docker에서 Amazon Music은 안내문에 동의해야만 작동합니다.

{% include iphone-alpha.html %}

**Soundiiz도 계속 사용할 수 있나요?** 물론입니다. Trackhop은 플레이리스트를 무엇으로 옮겼든 상관없이 플레이리스트 자체를 대상으로 동작합니다.

[가이드 전체 보기](./) · [TuneMyMusic 대안](tunemymusic-alternative)
