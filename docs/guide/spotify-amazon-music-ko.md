---
title: "Spotify에서 Amazon Music으로, 좋아요 표시한 곡까지"
description: "Spotify의 플레이리스트, 좋아요 표시한 곡, 저장한 앨범, 아티스트를 Amazon Music으로 무료로 제한 없이 옮기고 계속 동기화하세요. 오픈 소스 Android 앱."
lang: ko
i18n: spotify-amazon
faq: transfer
questions:
  - q: "Spotify에서 좋아요 표시한 곡을 Amazon Music의 좋아요로 옮길 수 있나요?"
    a: "네, Trackhop 2.4.6부터 됩니다. 원본으로 Spotify의 좋아요 표시한 곡을, 대상으로 Amazon Music의 하트가 있는 플레이리스트를 고르세요. 한 곡씩 표시하므로 목록이 길면 시간이 걸립니다."
  - q: "저장한 앨범과 팔로우한 아티스트도 옮겨지나요?"
    a: "네. 각각 별도의 동기화입니다. 저장한 앨범은 저장한 앨범으로, 팔로우한 아티스트는 팔로우한 아티스트로 옮깁니다. Amazon Music에 없는 것은 실행 뒤에 목록으로 나옵니다."
  - q: "Google Play의 Trackhop이나 컴퓨터에서도 되나요?"
    a: "Google Play와 AppGallery의 Trackhop만으로는 Amazon Music을 쓸 수 없습니다. 별도 앱인 Trackhop Bridge가 필요하며, 앨범과 아티스트는 1.11.0 이상, 좋아요 표시한 곡은 1.15.6 이상이어야 합니다. Desktop과 Docker는 Amazon Music에 로그인할 수 없습니다."
---

# Spotify에서 Amazon Music으로: 플레이리스트, 좋아요 표시한 곡, 앨범, 아티스트

Trackhop은 Spotify 플레이리스트를 Amazon Music으로 복사하고, 2.4.6부터는 **좋아요 표시한 곡**을 플레이리스트가 아니라 Amazon Music의 좋아요 표시한 곡에 넣습니다. **저장한 앨범**과 **팔로우한 아티스트**도 옮깁니다. 무료 오픈 소스이고 곡 수 제한이 없으며, 둘을 계속 동기화할 수 있습니다.

## 시작하기 전에

Amazon에는 이런 앱을 위한 공개 인터페이스가 없습니다. Trackhop은 Amazon의 자체 페이지에서 로그인한 뒤 **웹 플레이어의 인터페이스**를 사용합니다. 공식 인터페이스가 아니므로 지금은 되지만 Amazon이 플레이어를 바꾸면 멈출 수 있습니다. 앱은 첫 로그인 전에 이 점을 알려 줍니다.

| 버전 | Amazon Music |
|---|---|
| Android, [GitHub](https://github.com/xlollx/Trackhop/releases/latest) 또는 [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | 내장. 좋아요 표시한 곡은 2.4.6부터. F-Droid는 새 버전을 늦게 올리니 어떤 버전인지 확인하세요 |
| Android, Google Play 또는 AppGallery | 앱 자체에는 없음: 별도의 [Trackhop Bridge](google-play-version-ko)가 있어야 하며, 앨범과 아티스트는 1.11.0 이상, 좋아요 표시한 곡은 1.15.6 이상 |
| Desktop과 Docker | 사용할 수 없음 |

Spotify 계정과 Amazon Music 계정(Prime 또는 Unlimited)도 필요합니다. Amazon은 유럽의 일부 계정을 예전 플레이어에 남겨 두었는데, 그런 계정에서는 저장한 앨범과 팔로우한 아티스트를 쓸 수 없습니다.

## 플레이리스트 복사하기

1. **Spotify**를 연결한 다음 **Amazon Music**을 연결합니다: *계정 → 커넥터 추가*. Amazon은 내 계정이 속한 스토어를 고르고 Amazon 페이지에서 로그인하세요.
2. *도구 → 여러 플레이리스트 전송*: 한쪽은 Spotify, 다른 쪽은 Amazon Music. 플레이리스트를 선택하고, 원하면 *저장한 앨범*과 *팔로우한 아티스트*도 선택합니다.
3. 시작한 뒤 **검토** 화면을 여세요(동기화 카드의 상태, 예: *찾지 못함: 3*). Amazon Music에 없거나 Trackhop이 확신하지 못한 것이 추천 후보와 함께 있습니다.

## 좋아요 표시한 곡 복사하기

좋아요 표시한 곡에는 별도의 동기화가 있습니다.

1. *동기화 → 새 동기화*에서 원본으로 *Spotify*와 *좋아요 표시한 곡*을 고릅니다.
2. 대상으로 *Amazon Music*과 목록 맨 위의 **하트가 있는** 플레이리스트를 고릅니다. 이름은 계정의 언어로 표시됩니다.
3. **미리보기**를 보고 실행합니다.

Amazon은 좋아요를 한 번에 하나씩, 곡당 약 0.5초에 받습니다. 1,000곡이면 백그라운드에서 약 8분 걸립니다. Amazon이 속도를 늦추라고 하면 Trackhop은 거기서 멈추고 다음 실행에서 나머지를 이어 갑니다. 일반 플레이리스트가 좋다면 대상으로 *새 플레이리스트 만들기*를 고르세요.

## 계속 동기화하기

이 동기화들에 일정(1시간마다, 6시간마다, 매일, 매주)을 주면 Spotify에 추가한 곡이 저절로 Amazon Music에 들어갑니다.

- **삭제도 반영**은 Spotify에서 삭제한 것도 따릅니다. 좋아요 표시한 곡에서는 주의하세요. Spotify에서 좋아요 표시하지 않은 Amazon Music의 **모든** 곡에서 좋아요가 취소됩니다. 이미 그쪽에 좋아요가 있다면 꺼 두세요.
- 곡은 제목, 아티스트, 길이로 맞춥니다. 불확실한 매칭이 추가될 수 있으며, 나중에 검토에 나옵니다. 선택은 기억됩니다.

## 반대 방향

여기 나온 모든 것은 Amazon Music에서 Spotify로도 됩니다: [Amazon Music에서 Spotify로](amazon-music-spotify-ko).

[좋아요 표시한 곡 옮기기](transfer-liked-songs-ko) · [시작하기](getting-started-ko) · [문제 해결](troubleshooting-ko) · [모든 가이드 페이지](./)

{% include related-transfers.html %}
