---
title: SpotifyのプレイリストをYouTube Musicに同期する
description: SpotifyのプレイリストをYouTube Musicにコピーして自動で同期。Androidスマートフォンで使える無料のオープンソースアプリです。アカウント登録もサーバーも不要です。
lang: ja
i18n: spotify-ytm
faq: transfer
---

# SpotifyのプレイリストをYouTube Musicに同期する

Trackhopは、Spotifyのプレイリスト（または「お気に入りの曲」）をYouTube Musicにコピーし、その後も**同期状態を
維持します**。Spotifyで曲を追加すると、次回の手動またはスケジュール実行時にYouTube Musicにも追加されます。
無料のオープンソースで、Androidスマートフォン上で動作します。アカウント登録やサブスクリプションは不要で、
プレイリストの内容が外部のWebサイトに送信されることもありません。

## 必要なもの

- Androidスマートフォン（8.0以降）にインストールした[Trackhop](https://github.com/xlollx/Trackhop/releases/latest)。
  F-Droid、Obtainium、GitHubから入手できます。スマートフォンをお持ちでない場合は、[Trackhop Desktop](desktop)を使えば、
  Windows、macOS、Linuxでも同じことができます。
- SpotifyとYouTube Musicのアカウント。
  Android アプリなら Spotify は無料アカウントで使えます（GitHub 版と F-Droid 版はそのまま、Google Play 版と AppGallery 版は無料の [Trackhop Bridge](google-play-version) を追加）。それ以外では自分の Spotify キーが必要で、キーは Premium アカウントにのみ発行されます。

## 手順

1. **Spotifyを接続します。** *アカウント → コネクタを追加 → Spotify*。簡単な方法ではSpotify自身のページでログインするだけで、
   何かを作成する必要はありません。公式の方法では、自分名義の無料のデベロッパーキーを使用します。手順はアプリが案内します。
2. 同じ手順で**YouTube Musicを接続します**。簡単な方法に1日あたりの上限はありません。公式の方法（YouTubeのAPIと
   [自分で用意した無料のGoogleキー](youtube-google-key)を使用）では、1日に追加できるのは約200曲ですが、
   それより多いプレイリストでも、翌日に自動で続きが処理されます。
3. **同期を作成します。** *同期 → 新しい同期*で、同期元に*Spotify*とプレイリスト（または*お気に入りの曲*）、
   同期先に*YouTube Music*と*新しいプレイリストを作成*を選びます。Spotifyと同じ名前にするには、名前を空欄のままにします。
4. **プレビューを開きます。** 変更を加える前に、追加される内容を確認できます。
5. **同期を実行します。** その後、スケジュール（1時間ごと、6時間ごと、毎日、毎週）を設定すれば、
   両方を同じ状態に保てます。

## ヒント

- **削除も反映**をオンにすると、Spotifyで削除した曲はYouTube Musicからも削除されます。プレイリストの大部分が
  削除される実行では、処理が中断され、確認メッセージが表示されます。
- **元の順序を保つ**を使うと、曲を追加した後、YouTube MusicのプレイリストがSpotifyと同じ順序になります。
- YouTube Musicのプレイリストは、**YouTubeアプリにも表示されます**。同じプレイリストなので正常な動作です。YouTubeアプリで
  削除すると、YouTube Musicからも消えます。Trackhopが作成したプレイリストは自分にしか見えません。
- Trackhopが一致する曲を確実に特定できなかった場合、その曲は**マッチングの確認**画面に表示されます。候補から1つ選ぶか、
  リンクを貼り付けてください。選択内容は保存され、次回以降にも使われます。
- ミュージックビデオ、ライブ音源、リマスター音源については、タイトル、アーティスト、再生時間を照合し、公式のオーディオ音源を優先します。
- Spotifyのデベロッパーキーを使う場合、Spotifyの仕様により、アプリが読み取れるのは**あなた**が作成したプレイリスト、
  または共同編集しているプレイリストだけです。他人が作成したプレイリストについては、簡単な方法を使うか、
  先にその曲を自分のプレイリストにコピーしてください。

## 逆方向にも対応

YouTube MusicからSpotifyへも同じ手順で同期できます。また、**双方向**同期を使えば、どちらかを編集しても、
2つのプレイリストを常に同じ内容に保てます。

[はじめに](getting-started) · [トラブルシューティング](troubleshooting) · [ガイド一覧](./)

{% include related-transfers.html %}
