---
title: "Spotify 플레이리스트를 TIDAL로 무료로 옮기기"
description: "Spotify의 플레이리스트, 좋아요 표시한 곡, 앨범, 아티스트를 TIDAL로 무료로, 곡 수 제한 없이 옮기고 계속 동기화하세요. Android, 컴퓨터, Docker 지원."
lang: ko
i18n: spotify-tidal
faq: transfer
questions:
  - q: "유료 요금제 없이 Spotify 라이브러리를 TIDAL로 옮길 수 있나요?"
    a: "Trackhop으로 가능합니다. 유료 요금제도 곡 수 제한도 없습니다. 두 서비스의 계정과 무료 TIDAL 개발자 키만 있으면 되고, 키 만들기는 앱이 도와줍니다."
  - q: "Spotify에서 좋아요 표시한 곡이 TIDAL에서도 좋아요 표시한 곡이 되나요?"
    a: "네, 원본과 대상을 모두 ‘좋아요 표시한 곡’으로 고르면 일반 플레이리스트가 아니라 My Collection › Tracks로 들어갑니다. 저장한 앨범과 팔로우한 아티스트도 컬렉션에 각자의 자리가 있습니다. Android 앱의 ‘여러 플레이리스트 전송’은 이 대상을 알아서 고릅니다. 다만 TIDAL로 가는 동기화가 이미 있으면 그 동기화의 대상이 그대로 유지됩니다."
  - q: "무료 Spotify 계정으로도 되나요?"
    a: "Android 앱에서는 됩니다. GitHub와 F-Droid 버전은 그대로, Google Play와 AppGallery 버전은 무료 Trackhop Bridge 앱을 추가하면 됩니다. Desktop과 Docker에는 본인의 Spotify 개발자 키가 필요하며, Spotify는 Premium 계정에만 키를 줍니다."
---

# Spotify 플레이리스트와 좋아요 표시한 곡을 TIDAL로 옮기기

Trackhop은 Spotify의 **플레이리스트, 좋아요 표시한 곡, 저장한 앨범, 팔로우한 아티스트**를 곡 수 제한 없이 TIDAL로 복사합니다. 여기서 끝내도 되고, 일정에 따라 계속 실행해도 됩니다. 두 서비스를 함께 쓰는 동안 Spotify에 추가한 곡이 TIDAL에도 들어옵니다. 무료 오픈 소스이며 Trackhop 계정은 필요 없습니다.

## 준비물

- 자신에게 맞는 버전의 Trackhop(아래 표 참고).
- TIDAL 계정과 **무료 TIDAL 개발자 키**. 앱이 해당 페이지를 열고 단계를 하나씩 보여 주며, 코드 하나만 복사해 오면 됩니다.
- Spotify 계정.

| 버전 | Spotify | TIDAL |
|---|---|---|
| Android, [GitHub](https://github.com/xlollx/Trackhop/releases/latest) 또는 [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | Spotify 페이지에서 로그인: 키 없이, 무료 계정도 가능 | 본인의 무료 키 |
| Android, Google Play 또는 AppGallery | 무료 [Trackhop Bridge](google-play-version-ko)가 있으면: Spotify 페이지에서 로그인, 키 불필요. 없으면: Premium 계정으로 만든 본인의 Spotify 키 | 본인의 무료 키 |
| [Desktop](desktop)(Windows, macOS, Linux)과 [Docker](docker) | Premium 계정으로 만든 본인의 Spotify 키 | 본인의 무료 키 |

본인의 키를 쓰면 Spotify는 직접 만들었거나 공동 작업 중인 플레이리스트만 Trackhop에 보여 줍니다. 다른 플레이리스트는 먼저 곡을 내 플레이리스트로 복사하세요.

키 없는 로그인은 공식 인터페이스가 아니라 Spotify 웹 플레이어를 거칩니다. Spotify가 플레이어를 바꾸면 작동하지 않을 수 있습니다. TIDAL에는 모든 버전에서 공식 인터페이스로 연결합니다.

## 한 번에 모두 옮기기

1. **Spotify 연결**: *계정 → 커넥터 추가 → Spotify*.
2. **TIDAL 연결**: 키를 만드는 단계를 따르세요. 앱에 나오는 권한(scopes)을 모두 선택해야 합니다. 새 키에서는 TIDAL이 이 권한을 꺼 두며, 권한이 없으면 플레이리스트나 컬렉션을 열어 주지 않습니다.
3. *도구 → 여러 플레이리스트 전송*을 열고 한쪽은 Spotify, 다른 쪽은 TIDAL로 고릅니다. 원하는 플레이리스트와 목록 맨 위의 *좋아요 표시한 곡*, *저장한 앨범*, *팔로우한 아티스트*를 선택하세요.
4. 시작합니다. 플레이리스트는 차례로, 각각 같은 이름의 새 TIDAL 플레이리스트에 복사됩니다. 좋아요 표시한 곡, 앨범, 아티스트는 TIDAL 컬렉션의 각 자리로 들어갑니다. 이미 TIDAL로 동기화하고 있는 것은 설정과 대상 그대로 그 동기화를 다시 사용합니다. 좋아요 표시한 곡이 이미 일반 플레이리스트로 가고 있다면 계속 그곳으로 갑니다.
5. **검토** 화면을 여세요(동기화 카드의 상태, 예: *찾지 못함: 3*, Desktop과 Docker에서는 *Review* 링크). TIDAL에 없거나 Trackhop이 확신하지 못한 곡이 추천 후보와 함께 있습니다. 선택은 기억됩니다.

*여러 플레이리스트 전송*은 Android 앱에 있습니다. Desktop과 Docker에서는 *Playlists*에서 Spotify를 열고 플레이리스트를 선택한 뒤, *Copy the ticked playlists to*에서 TIDAL을 고르고, 계속 동기화하려면 *Keep them in sync (daily)*도 선택한 다음 *Copy*를 누르세요. 복사는 미리보기 없이 바로 시작됩니다. 거기에서는 좋아요 표시한 곡, 앨범, 아티스트에 각각 동기화가 필요합니다. *New sync*에는 새 플레이리스트가 먼저 선택되어 있으므로 양쪽 모두 같은 항목(*Liked songs*, *Saved albums*, *Followed artists*)을 고르세요. 플레이리스트 하나만 옮길 때도 동기화를 만드세요. *새 동기화*(Desktop과 Docker에서는 *New sync*)에서 원본은 Spotify, 대상은 TIDAL과 새 플레이리스트로 고릅니다. 무언가를 쓰기 전에 **미리보기**가 추가될 내용을 보여 줍니다.

## Spotify와 TIDAL을 똑같이 유지하기

옮긴 내용은 동기화 목록에 남아 다시 실행하거나 일정을 줄 수 있습니다: 1시간마다, 6시간마다, 매일, 매주.

- 기본값은 **새 곡만** 추가입니다. Spotify에 추가한 곡이 TIDAL에도 추가됩니다.
- **삭제도 반영**은 Spotify에서 사라진 곡을 TIDAL에서도 뺍니다. 한 번에 아주 많이 삭제하게 되면 확인을 기다리지만, daylist나 Blend를 위한 옵션 *원본이 스스로 갱신됨*이 켜져 있으면 기다리지 않습니다.
- **양방향**은 어느 쪽을 바꾸든 두 플레이리스트를 똑같이 유지합니다([작동 방식](two-way-sync), 영어).

한 서비스로 정했다면 동기화를 삭제하세요. 플레이리스트는 양쪽 모두 그대로 남습니다.

## 곡을 맞추는 방법

모든 녹음에는 **ISRC**라는 코드가 있고, TIDAL에서는 이 코드로 검색할 수 있습니다. 본인의 키가 있으면 Spotify가 코드를 주므로 TIDAL에 있는 경우 같은 녹음을 찾습니다. 키 없는 로그인은 코드를 주지 않아 Trackhop이 Deezer의 공개 카탈로그에서 찾습니다. 계정이 필요 없고 설정에서 끌 수 있습니다. 코드가 없으면 제목, 아티스트, 길이로 판단합니다. 불확실한 매칭이 추가될 수 있으며, 나중에 검토에 나옵니다.

## 작은 복사를 한 번만 하면 된다면

TIDAL에는 TuneMyMusic과 함께 운영하는 전용 페이지 `tidal.com/transfer-music`이 있습니다. 2026년 12월에 확인했을 때 500곡까지 무료였습니다. 짧은 플레이리스트 몇 개라면 키를 만드는 것보다 간단합니다. Trackhop은 라이브러리가 크거나 두 서비스를 계속 똑같이 유지해야 할 때 알맞습니다.

[TIDAL에서 Spotify로](tidal-spotify-ko) · [좋아요 표시한 곡 옮기기](transfer-liked-songs-ko) · [시작하기](getting-started-ko) · [문제 해결](troubleshooting-ko) · [모든 가이드 페이지](./)

{% include related-transfers.html %}
