---
title: "문제 해결: Spotify, Apple Music, 동기화 오류"
description: "Trackhop 로그에 나오는 오류를 서비스별로 해결하는 방법: Spotify, Apple Music, Amazon Music, YouTube Music, 개인 서버, 실행되지 않는 예약 동기화."
lang: ko
i18n: troubleshooting
---

# 문제 해결

앱에 표시된 오류는 *설정 → 고급 → 로그*에도 남습니다. 여기에 없는 오류라면 [문제 신고하기](reporting-a-problem-ko)를 참고하세요.

## Spotify

**내 키를 쓸 때 "Spotify가 요청을 거부했습니다(Forbidden)".** 2026년 2월부터 Spotify의 *Development Mode* 앱은 연결한 계정이 만들었거나 공동 작업 중인 플레이리스트만 읽을 수 있습니다. 다른 사람의 플레이리스트나 Spotify가 직접 만든 것(Discover Weekly, Release Radar, 에디터 추천 목록)은 읽을 수 없습니다. 내 플레이리스트와 좋아요 표시한 곡은 문제없습니다. 또한 developer.spotify.com에서 앱의 *User Management*에 등록된 계정만 사용할 수 있습니다. 다른 사람의 플레이리스트는 Spotify에서 곡을 내 플레이리스트로 복사해 그것을 동기화하거나, 간편 경로(*Spotify (web)*)를 사용하세요. 간편 경로는 내 계정으로 열 수 있는 플레이리스트라면 모두 읽습니다.

**"Spotify did not hand out a token".** 웹 세션에 다시 로그인해야 합니다. *계정 → Spotify (web) → 연결 해제* 후 다시 연결하세요.

## Apple Music

**"라이브러리를 쓰려면 활성 Apple Music 구독이 필요해요".** Apple은 구독자에게만 라이브러리 읽기와 수정을 허용합니다. 구독이 없으면 Apple Music을 원본으로도 대상으로도 쓸 수 없습니다.

**Apple Music에서 곡이 삭제되지 않습니다.** 개발자 토큰을 쓰면 Trackhop은 Apple의 API를 사용하는데, 이 API는 플레이리스트에서 곡을 삭제할 수 없습니다. 그래서 삭제를 반영하는 동기화도 Apple Music에는 추가만 하며, 보고서에도 그렇게 나옵니다. Apple ID 로그인으로 Apple Music을 연결하면 삭제도 됩니다.

## Amazon Music

**"The Amazon session has expired" 또는 "served the player to a signed-out visitor".** Amazon 세션이 만료되었습니다. *계정 → Amazon Music → 연결 해제* 후 다시 연결하세요. 로그인 화면이 저절로 닫히지 않으면 *완료*를 누르세요.

**"Amazon Music updated its web player (… is no longer known)".** Amazon이 플레이어를 바꿔서 커넥터 업데이트가 필요합니다. [Amazon Music capture](amazon-music-capture)(영어)를 확인하고 이슈를 남겨 주세요.

**Trackhop에서는 Amazon 플레이리스트를 공개나 비공개로 바꿀 수 없습니다.** Amazon Music에서 바꾸세요. 이름 변경은 됩니다. GitHub나 F-Droid 앱, 또는 Trackhop Bridge 1.11.0 이상이 필요합니다.

## YouTube Music

**큰 첫 동기화 중 오래 멈춥니다.** 검색이 많아지면 Google이 해당 주소의 속도를 늦춥니다. 앱은 안내받은 시간만큼 기다렸다가 이어서 합니다. 1,000곡의 첫 동기화는 한두 시간 걸릴 수 있으며, 그다음부터는 새 곡만 검색합니다.

**공식 경로: "Access blocked: Trackhop has not completed the Google verification process".** 내 Google 키를 쓸 때는 내 Gmail 주소가 키의 **테스트 사용자** 목록에 있어야 하고(Google Auth Platform › Audience › Test users), 바로 그 계정으로 로그인해야 합니다. 이 오류와 다른 모든 Google 오류(redirect_uri_mismatch, invalid_client, 매주 로그아웃 등)의 해결 방법은 [내 Google 키로 YouTube Music 쓰기](youtube-google-key)(영어)에 있습니다.

**공식 경로: "quota exceeded".** YouTube Data API는 키 하나당 하루 약 100회의 검색을 허용합니다. 큰 플레이리스트에는 간편 경로를 쓰세요.

## 개인 서버 {#personal-servers}

**Ampache: "Ampache가 비밀번호를 거부했어요".** Trackhop은 Ampache의 Subsonic API로, *Subsonic / Navidrome*을 통해 연결합니다. Ampache는 이 로그인을 웹 페이지 비밀번호가 아니라 별도의 **Subsonic 비밀번호**로 확인합니다. Ampache에서 *환경설정 → 계정*을 열고 *Subsonic 비밀번호*를 설정한 뒤(또는 *API 키*를 복사한 뒤) 저장하고, Trackhop에 비밀번호로 입력하세요. 사용자 이름은 그대로입니다.

**Plex: 새 플레이리스트는 어디에 생기나요?** "새 플레이리스트를 만드는" 동기화는 Plex 앱과 똑같이 서버에 음악 플레이리스트를 만듭니다. Plex의 *Playlists*에서 볼 수 있습니다.

## 웹 로그인이 연결되지 않습니다

간편 경로는 서비스의 자체 페이지에서 로그인합니다. 페이지가 예전 계정(주로 Google로 로그인한 계정)을 기억해 커넥터가 연결되지 않은 채로 남으면, 커넥터에서 *⋮ → 처음부터 다시*를 사용하세요. 로그아웃하고 Trackhop이 그 사이트에서 보관하던 내용을 지웁니다. 그런 다음 다시 연결하세요. 서비스의 내 계정은 바뀌지 않습니다. 그래도 연결되지 않으면 *설정 → 고급 → 로그*에서 [신고해 주세요](reporting-a-problem-ko). 보고서에 로그인이 어디까지 진행되었는지 나옵니다.

## 예약 동기화가 실행되지 않습니다

일부 휴대폰(Samsung, Xiaomi, Huawei, Oppo)은 백그라운드 앱을 중지합니다. *설정 → 동기화 → 예약 동기화가 실행되지 않나요? → 배터리 설정 열기*에서 Trackhop을 배터리 최적화 대상에서 제외하세요. 시스템이 중단한 예약 동기화는 저절로 이어집니다(로그의 "paused by the system … will resume"은 정상입니다).

**백그라운드 동기화는 안정적인가요?** 예약 동기화는 앱을 닫아도 실행되고, 휴대폰을 다시 시작한 뒤에도 이어집니다. 정확한 시점은 Android가 정하므로 몇 분 늦게 시작할 수 있고, 배터리 절약 모드에서는 더 늦어질 수 있습니다. *동기화* 페이지에서 각 동기화의 마지막 실행과 다음 실행 시각을 볼 수 있습니다. 밤낮으로 정해진 시각에 동기화하려면 [Docker](docker)나 [Trackhop Desktop](desktop)으로 항상 켜져 있는 컴퓨터에서 실행하세요.

## 동기화가 많은 곡을 삭제하려고 합니다

*삭제도 반영*이 켜져 있을 때, 10곡이 넘고 대상의 4분의 1이 넘는 곡을 삭제하게 되면 그 삭제가 보류됩니다(새 곡은 그대로 추가됩니다). 상태에 *삭제 대기 중*이라고 나옵니다. *양방향* 동기화에서는 양쪽에 공통된 곡의 4분의 1에 해당하면 두 곡만으로도 보류됩니다. 상태를 눌러 **미리보기**를 여세요. 원본에서 정말로 그 곡들이 없어졌다면 *대상에서 이 …곡 삭제*(좋아요 표시한 곡이라면 *이 …곡의 좋아요 취소*)를 선택하고 거기서 실행하세요. 아니라면 서비스가 불완전한 목록을 준 것이므로 아무것도 삭제하면 안 됩니다. 묻지 않고 이렇게 많은 곡을 삭제하는 것은 *원본이 스스로 갱신됨*을 켠 단방향 동기화뿐입니다. 대상의 중복(같은 곡의 두 버전)도 여기에 나옵니다. 서비스가 세는 곡 수보다 적게 보내 준 경우에는 아무것도 바꾸지 않고 동기화가 멈출 수 있으며, 그렇게 알려 줍니다.

**모든 곡 보관(아카이브)**으로 설정한 동기화는 아무것도 삭제하지 않으므로 보류되는 삭제도 없습니다. 대상은 늘어나기만 합니다.

## 붙여넣은 링크를 인식하지 못합니다

플레이리스트의 공유 링크를 사용하세요(open.spotify.com/playlist/…, music.youtube.com/playlist?list=…, music.apple.com/…, 짧은 Spotify 링크도 됩니다). 앨범과 아티스트 링크는 플레이리스트가 아닙니다.

## 일시정지와 중지가 바로 되지 않습니다

둘 다 단계 사이에서 작동합니다. 긴 단계(큰 플레이리스트 읽기, 웹 플레이어 시작)가 진행되는 동안에는 현재 단계 후에 멈춘다고 카드에 표시됩니다.

[시작하기](getting-started-ko) · [플레이리스트 동기화 유지하기](sync-playlists-ko) · [모든 가이드 페이지](./)
