---
title: "플레이리스트를 자동으로 동기화하기: 작동 방식"
description: "Trackhop의 예약 동기화가 작동하는 방식: 원본과 대상, 실행 주기, 무엇이 추가되고 무엇이 삭제되는지, 그리고 가장 많이 쓰는 조합을 설명합니다."
lang: ko
i18n: sync-playlists
---

# 플레이리스트를 자동으로 동기화하기

플레이리스트를 한 번 복사하는 것은 쉽습니다. 두 플레이리스트를 계속 똑같이 유지하는 일이 번거롭죠. Trackhop의 **동기화**는 원본 플레이리스트와 대상을 기억하고, 직접 실행하거나 일정에 따라 대상을 최신 상태로 맞춥니다. 새 곡은 추가되고, **삭제도 반영**을 켜면 삭제된 곡도 대상에서 사라집니다.

## 동기화가 하는 일

- **원본과 대상**: Spotify, YouTube Music, Apple Music, Amazon Music, TIDAL, Deezer, Qobuz, Navidrome/Subsonic, Jellyfin, Emby, Plex, Lyrion, Mopidy. 좋아요 표시한 곡과 저장한 앨범도 됩니다.
- **일정**: 1시간마다, 6시간마다, 매일, 고른 요일에 매주, 또는 지정한 날. 휴대폰, [Trackhop Desktop](desktop)(컴퓨터가 켜져 있는 동안), 항상 켜져 있는 [Docker 서버](docker)에서 실행됩니다. 휴대폰에서 만든 동기화는 [내 서버에 넘길 수 있습니다](phone-and-server). (이 세 페이지는 영어입니다.)
- **기본이 신중함**: 무언가를 쓰기 전에 미리보기로 바뀔 내용을 볼 수 있고, 많은 삭제는 확인을 기다리며(동기화에 *원본이 스스로 갱신됨*이 켜져 있으면 제외), 전부 읽지 못한 실행은 아무것도 삭제하지 않습니다.
- **원본이 바뀔 때**: 새 곡만 추가(기본값), **최신 버전 복사**(삭제도 반영), **모든 곡 보관**(아카이브: 아무것도 삭제하지 않고 새 곡은 끝에 추가) 중에서 고릅니다. 아카이브는 Discover Weekly, Release Radar, daylist, 차트처럼 스스로 바뀌는 플레이리스트를 위한 것입니다. 이런 원본을 고르면 두 선택지가 바로 아래에 나오고, Desktop과 Docker 페이지에도 똑같은 세 가지가 있습니다.
- **서비스 하나로 충분**: 원본과 대상이 같은 계정의 두 플레이리스트여도 됩니다(같은 Spotify에서 Discover Weekly를 내 플레이리스트로). 서비스가 하나뿐이면 앱이 바로 쓸 수 있는 아이디어를 제안합니다. [서비스 하나만 사용할 때](getting-started-ko#서비스-하나만-사용할-때)를 참고하세요.
- **순서**: 원하면 Spotify, TIDAL, YouTube Music, Deezer, Jellyfin, Navidrome에서 대상이 원본의 순서를 유지합니다(아카이브 제외).
- **양방향**: 스위치 하나로 반대 방향 동기화가 추가되어, 어느 쪽에 추가하든 다른 쪽에도 들어갑니다. **삭제도 동기화**를 켜면 한쪽에서 삭제한 곡이 다른 쪽에서도 사라집니다. 자세한 내용: [two-way playlist sync](two-way-sync)(영어).
- **정리**: 자주 쓰는 동기화에 별표를 달고, 색상에 이름을 붙이고, 태그를 추가해 검색하고 필터링하세요([방법](organise-syncs), 영어). Telegram, ntfy, Discord 등으로 오는 [알림](notification-channels)(영어)이 무엇이 바뀌었는지 알려 줍니다.

## 많이 쓰는 조합

- [Spotify에서 YouTube Music으로](spotify-youtube-music-ko) · [YouTube Music에서 Spotify로](youtube-music-spotify-ko)
- [Spotify에서 Apple Music으로](spotify-apple-music-ko) · [Apple Music에서 Spotify로](apple-music-spotify-ko)
- [Spotify와 TIDAL](spotify-tidal-ko) · [Spotify와 Amazon Music](spotify-amazon-music-ko)
- [Deezer에서 Spotify로](deezer-spotify-ko) · [TIDAL에서 Spotify로](tidal-spotify-ko) · [Amazon Music에서 Spotify로](amazon-music-spotify-ko)
- [좋아요 표시한 곡 옮기기](transfer-liked-songs-ko)
- 영어: [Spotify와 Qobuz](spotify-qobuz) · [Apple Music과 YouTube Music](apple-music-to-youtube-music) · [Spotify와 내 Navidrome, Jellyfin, Plex](spotify-to-navidrome-jellyfin)

비용(무료)과 필요한 것: [플레이리스트 무료로 옮기기](playlist-transfer-ko). 문제가 있나요? [문제 해결](troubleshooting-ko).

[시작하기](getting-started-ko) · [모든 가이드 페이지](./)
