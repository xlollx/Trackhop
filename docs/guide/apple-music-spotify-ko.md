---
title: Apple Music 플레이리스트를 Spotify로 옮기기
description: 무료 오픈 소스 Android 앱으로 Apple Music 플레이리스트와 라이브러리를 Spotify로 옮기거나 계속 동기화하세요. Mac이나 iPhone이 필요 없습니다.
lang: ko
i18n: apple-spotify
faq: transfer
---

# Apple Music 플레이리스트를 Spotify로 옮기기

Apple Music을 그만두거나 두 서비스를 함께 사용하시나요? Trackhop은 Apple Music 플레이리스트를 Spotify로 옮기고, 원하면
이후에도 **계속 동기화**해 줍니다. Android 휴대폰에서 실행되므로 Mac, iPhone, 유료 전송 서비스가 필요 없습니다.
(Apple Music은 앱 안의 웹 페이지에서 로그인하므로 이 기능은 휴대폰에서만 사용할 수 있습니다. Trackhop Desktop과
Docker에서는 Apple Music에 연결할 수 없습니다.)

## 준비할 것

- Android 8.0 이상에서 실행되는 [Trackhop](https://github.com/xlollx/Trackhop/releases/latest).
- Apple Music 구독과 Spotify 계정.
  Android 앱에서는 무료 Spotify 계정으로 충분합니다. GitHub와 F-Droid 버전은 그대로, Google Play와 AppGallery 버전은 무료 [Trackhop Bridge](google-play-version)를 추가하면 됩니다. 그 외에는 본인의 Spotify 키가 필요하며, Spotify는 Premium 계정에만 키를 내줍니다.

## 단계별 안내

1. **Apple Music 연결.** *계정 → 커넥터 추가 → Apple Music*으로 이동하세요. 간편 경로에서는 Apple의 공식 페이지에서
   Apple ID로 로그인하면 되며, 다른 설정은 필요 없습니다.
2. **Spotify 연결.** 간편 경로를 이용하거나 비용 없이 직접 만드는 개발자 키를 사용하세요.
3. **플레이리스트 하나:** *동기화 → 새 동기화*에서 원본은 *Apple Music*과 해당 플레이리스트로, 대상은 *Spotify*와
   *새 플레이리스트 만들기*를 선택하세요. **여러 개를 한 번에:** *도구 → 여러 플레이리스트 전송*을 사용하면 선택한
   플레이리스트를 한꺼번에 옮길 수 있습니다.
4. **미리보기를 확인하고** 실행한 다음, 선택이 필요한 몇몇 곡은 **검토**에서 확인하세요.

## 알아 두면 좋은 점

- 두 서비스에 모두 ISRC 코드가 있는 곡은 이 코드로 매칭하므로 대부분 정확하게 연결됩니다. 나머지 곡은 제목, 아티스트,
  길이를 기준으로 매칭합니다.
- **라이브러리**(플레이리스트가 아니라 Apple Music에 추가한 곡)도 원본으로 사용할 수 있으며, 저장한 앨범도 마찬가지입니다.
- 동기화 일정을 유지하면 Apple Music에 새로 추가한 곡이 알아서 Spotify에도 반영됩니다.

## 다른 방향으로 옮기기

Spotify에서 Apple Music으로도 같은 방법으로 옮길 수 있습니다. YouTube Music, TIDAL, Deezer, Amazon Music, 그리고 직접 운영하는
Navidrome, Jellyfin, Plex 서버도 마찬가지로, 어떤 원본에서든 원하는 대상으로 옮길 수 있습니다.

[시작하기](getting-started) · [문제 해결](troubleshooting) · [모든 가이드 페이지](./)

{% include related-transfers.html %}
