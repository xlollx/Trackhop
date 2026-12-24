---
title: Spotify 플레이리스트를 YouTube Music으로 동기화하기
description: 무료 오픈 소스 Android 앱으로 Spotify 플레이리스트를 YouTube Music에 복사하고 자동으로 동기화하세요. Trackhop 계정도, 서버도 필요 없습니다.
lang: ko
i18n: spotify-ytm
faq: transfer
---

# Spotify 플레이리스트를 YouTube Music으로 동기화하기

Trackhop은 Spotify 플레이리스트(또는 좋아요 표시한 곡)를 YouTube Music으로 복사한 뒤 **계속 동기화합니다**. Spotify에 곡을 추가하면 다음 실행 시 YouTube Music에도 나타납니다. 직접 실행하거나 일정에 따라 자동으로 실행할 수 있습니다. Trackhop은 무료 오픈 소스이며 Android 휴대폰에서 동작합니다. 별도 계정이나 구독 없이 사용할 수 있고, 플레이리스트가 웹사이트에 노출되지도 않습니다.

## 준비물

- Android 8.0 이상 휴대폰에 설치한 [Trackhop](https://github.com/xlollx/Trackhop/releases/latest). F-Droid, Obtainium 또는 GitHub에서 받을 수 있습니다. 휴대폰이 없나요? [Trackhop Desktop](desktop)을 사용하면 Windows, macOS, Linux에서도 할 수 있습니다.
- Spotify와 YouTube Music 계정.
  Android 앱에서는 무료 Spotify 계정으로 충분합니다. GitHub와 F-Droid 버전은 그대로, Google Play와 AppGallery 버전은 무료 [Trackhop Bridge](google-play-version)를 추가하면 됩니다. 그 외에는 본인의 Spotify 키가 필요하며, Spotify는 Premium 계정에만 키를 내줍니다.

## 단계별 안내

1. **Spotify 연결.** *계정 → 커넥터 추가 → Spotify.* 간편 연결은 Spotify의 페이지에서 로그인하기만 하면 되므로 따로 준비할 것이 없습니다. 공식 연결은 본인 명의의 무료 개발자 키를 사용하며, 앱의 안내를 따라 진행하면 됩니다.
2. **YouTube Music 연결**도 같은 방법으로 합니다. 간편 연결은 하루 제한이 없습니다. 공식 연결(YouTube API와 [본인의 무료 Google 키](youtube-google-key) 사용)은 하루에 약 200곡을 추가할 수 있으며, 더 큰 플레이리스트는 다음 날 자동으로 이어서 진행됩니다.
3. **동기화 만들기.** *동기화 → 새 동기화*에서 원본으로 *Spotify*와 플레이리스트(또는 *좋아요 표시한 곡*)를, 대상으로 *YouTube Music*과 *새 플레이리스트 만들기*를 선택하세요. 이름을 비워 두면 Spotify의 이름을 그대로 사용합니다.
4. **미리 보기 열기.** 실제로 변경하기 전에 어떤 곡이 추가될지 보여줍니다.
5. **실행**한 다음 일정(매시간, 6시간마다, 매일 또는 매주)을 선택해 두 플레이리스트가 계속 일치하도록 합니다.

## 팁

- **삭제도 반영**을 켜면 Spotify에서 삭제한 곡을 YouTube Music에서도 삭제합니다. 한 번 실행으로 플레이리스트의 상당 부분이 삭제될 경우에는 중단한 뒤 먼저 확인을 요청합니다.
- **원본 순서 유지**는 곡을 추가한 후 YouTube Music 플레이리스트를 Spotify와 같은 순서로 정렬합니다.
- YouTube Music 플레이리스트는 **YouTube 앱에도 표시됩니다**. 같은 플레이리스트이므로 정상입니다. YouTube 앱에서 삭제하면 YouTube Music에서도 사라집니다. Trackhop이 만든 플레이리스트는 본인만 볼 수 있습니다.
- Trackhop이 확실하게 찾지 못한 곡은 **검토** 화면에 표시됩니다. 제안된 항목 중 하나를 선택하거나 링크를 붙여 넣으면, 그 선택이 저장되어 다음에도 사용됩니다.
- 뮤직 비디오, 라이브 버전, 리마스터: 곡 매칭은 제목, 아티스트, 길이를 비교해 공식 오디오를 우선 선택합니다.
- Spotify 개발자 키를 사용하는 경우, 앱은 Spotify의 정책에 따라 **내가** 만들었거나 협업하는 플레이리스트만 읽을 수 있습니다. 다른 사람이 만든 플레이리스트는 간편 연결을 사용하거나, 먼저 곡을 본인의 플레이리스트로 복사하세요.

## 반대 방향으로 전송하기

YouTube Music에서 Spotify로도 같은 단계로 진행할 수 있고, 두 방향을 동시에 사용할 수도 있습니다. **양방향** 동기화를 사용하면 어느 쪽을 수정하든 두 플레이리스트가 같게 유지됩니다.

[시작하기](getting-started) · [문제 해결](troubleshooting) · [모든 가이드 페이지](./)

{% include related-transfers.html %}
