---
title: "Amazon Music 플레이리스트를 Spotify로 무료로 옮기기"
description: "Amazon Music 플레이리스트를 Spotify로, 또는 반대로 무료로 제한 없이 옮기고, 오픈 소스 Android 앱으로 계속 동기화하세요. Trackhop 계정은 필요 없습니다."
lang: ko
i18n: amazon-music-to-spotify
faq: transfer
---

# Amazon Music 플레이리스트를 Spotify로 옮기기

Amazon Music은 다른 앱이 플레이리스트를 읽을 수 있는 공개된 방법을 제공하지 않습니다. 그래서 대부분의 전송 서비스는 지원하지 않거나 돈을 받습니다. Trackhop은 Amazon의 자체 페이지에서 Amazon Music에 로그인해 플레이리스트를 Spotify로, 또는 반대로 복사하고 **계속 동기화**할 수 있습니다. 무료 오픈 소스이며 Android에서 작동합니다.

## 준비물

- Android 8.0 이상과 [GitHub](https://github.com/xlollx/Trackhop/releases/latest) 또는 [F-Droid](https://f-droid.org/packages/com.xlollx.songport/)의 Trackhop. Google Play나 AppGallery 버전이라면 무료 앱 [Trackhop Bridge](google-play-version-ko)도 필요합니다.
- Amazon Music 계정(Prime 또는 Unlimited)과 Spotify 계정.

## 단계별 사용 방법

1. **Amazon Music 연결**(*계정 → 커넥터 추가 → Amazon Music*): Amazon 페이지에서 로그인합니다.
2. **Spotify 연결**.
3. *동기화 → 새 동기화*: 원본은 *Amazon Music*과 플레이리스트, 대상은 *Spotify*와 *새 플레이리스트 만들기*로 고릅니다(반대도 됩니다). 여러 개를 한 번에: *도구 → 여러 플레이리스트 전송*.
4. **미리보기**를 보고 실행한 뒤, 선택이 필요한 곡을 **검토** 화면(동기화 카드의 상태, 예: *찾지 못함: 3*)에서 확인하세요.

## 알아 두면 좋은 점

- Trackhop은 공식 인터페이스가 아니라 웹 플레이어의 인터페이스로 Amazon Music에 연결합니다. 지금은 작동하지만, Amazon이 플레이어를 바꾸면 업데이트가 필요할 수 있습니다.
- 휴대폰에서만 됩니다. [Trackhop Desktop](desktop)과 [Docker](docker)는 Amazon Music에 로그인하지 않습니다.
- Amazon Music은 ISRC(녹음 코드)를 제공하지 않아 주로 제목, 아티스트, 길이로 맞춥니다. 불확실한 매칭이 추가될 수 있으며, 나중에 검토에 나옵니다.
- Amazon Music으로는 좋아요 표시한 곡, 저장한 앨범, 팔로우한 아티스트도 옮길 수 있습니다: [Spotify에서 Amazon Music으로](spotify-amazon-music-ko).

[시작하기](getting-started-ko) · [문제 해결](troubleshooting-ko) · [모든 가이드 페이지](./)

{% include related-transfers.html %}
