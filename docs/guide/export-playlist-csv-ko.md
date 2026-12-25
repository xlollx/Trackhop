---
title: "Spotify·YouTube Music 플레이리스트를 CSV나 M3U로 내보내기"
description: "Spotify, YouTube Music, Apple Music, TIDAL, Deezer 플레이리스트를 CSV, M3U, XSPF, JSON으로 저장하고, 모두 일정에 따라 백업하세요. 무료 오픈 소스입니다."
lang: ko
i18n: export-playlist-csv
---

# 플레이리스트를 CSV나 M3U로 내보내기

Trackhop은 연결된 모든 서비스의 플레이리스트를 내가 갖는 파일로 저장합니다. 스프레드시트에는 **CSV**, 음악 플레이어에는 **M3U**나 **XSPF**, 스크립트에는 **JSON**을 쓰세요. **모든** 플레이리스트를 한꺼번에, 직접 또는 일정에 따라 백업하기도 하므로 계정이 사라져도 잃지 않습니다.

## 플레이리스트 하나 내보내기

1. 서비스를 연결합니다(*계정 → 커넥터 추가*): Spotify, YouTube Music, Apple Music, TIDAL, Deezer, Amazon Music, Navidrome, Jellyfin, Plex 등.
2. *도구 → 플레이리스트 내보내기*에서 플레이리스트와 형식을 고르고, 원하는 곳(휴대폰 저장소, Drive, Nextcloud 등)에 저장합니다.

팔로우한 팟캐스트도 AntennaPod, Pocket Casts, Podcast Addict의 형식인 **OPML**로 내보낼 수 있습니다. OPML 파일은 플레이리스트 파일처럼 가져오며, Spotify나 Deezer의 팔로우한 팟캐스트로 동기화하면 그곳에 추가됩니다.

## 전부 백업하기

*도구 → 백업 및 복원 → 지금 모든 플레이리스트 백업*은 연결된 각 서비스의 모든 플레이리스트와 좋아요 표시한 곡을 날짜가 붙은 파일로 저장하고, 각각의 최근 버전을 보관합니다. 폴더와 일정을 고르면 저절로 진행되며, 파일은 앱 밖의 폴더에 복사됩니다.

같은 페이지에서 Trackhop 설정 전체(동기화, 설정, 직접 고른 매칭)를 `.trackhop` 파일 하나로 저장해 새 휴대폰이나 [Trackhop Desktop](desktop)에서 복원할 수 있습니다.

## 다시 가져오기 {#and-back-in}

CSV, M3U, XSPF, JSPF, WPL/ZPL, iTunes XML, rekordbox XML, JSON 파일이나 일반 텍스트 목록도 동기화의 **원본**이 될 수 있습니다. *도구 → 파일 플레이리스트 → 파일 가져오기* 후 원하는 서비스와 동기화하세요. Trackhop이 연결하지 못하는 서비스에서 플레이리스트를 옮기거나 백업에서 복원할 때 이렇게 합니다.

- 개인 내보내기 파일은 이름과 상관없이 내용으로 알아봅니다: **Shazam** CSV, **Exportify** CSV(제목, 아티스트, 앨범, 길이, ISRC 유지), ListenBrainz의 형식인 **JSPF**.
- 파일 크기는 상관없습니다. 큰 라이브러리는 조금씩 읽은 뒤 플레이리스트를 고를 수 있게 보여 줍니다. 중간에 잘린 파일은 거부하며, 절반만 읽는 일은 없습니다.
- 가져온 뒤 *서비스로 보내기*를 누르면 그 목록이 새 동기화의 원본이 됩니다.
- M3U, PLS, 텍스트 파일에는 곡마다 이름 하나만 있는 경우가 많습니다. "아티스트 - 제목"은 적힌 대로 읽습니다. 파일이 다르게 되어 있으면 *파일의 곡 이름*(⋮ 메뉴)에서 고르거나 직접 패턴을 쓰세요. 문법과 예시는 [영어 가이드](export-playlist-csv#and-back-in)에 있습니다.

[시작하기](getting-started-ko) · [문제 해결](troubleshooting-ko) · [모든 가이드 페이지](./)
