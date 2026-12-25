---
title: "プレイリストを自動で同期し続ける：しくみと設定"
description: "Trackhop のスケジュール同期のしくみ。同期元と同期先、実行の頻度、何が追加され何が削除されるか、よく使われる組み合わせを説明します。"
lang: ja
i18n: sync-playlists
---

# プレイリストを自動で同期し続ける

プレイリストを一度コピーするのは簡単です。面倒なのは、2 つを同じ状態に保つことです。Trackhop の**同期**は、同期元のプレイリストと同期先を覚え、手動またはスケジュールで同期先を更新します。新しい曲は追加され、**削除も反映**をオンにすると、削除された曲も同期先から消えます。

## 同期がすること

- **同期元と同期先**：Spotify、YouTube Music、Apple Music、Amazon Music、TIDAL、Deezer、Qobuz、Navidrome/Subsonic、Jellyfin、Emby、Plex、Lyrion、Mopidy。お気に入りの曲と保存したアルバムも対象です。
- **スケジュール**：1 時間ごと、6 時間ごと、毎日、選んだ曜日に毎週、または指定した日。スマートフォン、[Trackhop Desktop](desktop)（パソコンの電源が入っている間）、常時稼働の [Docker サーバー](docker)で動きます。スマートフォンで作った同期は[サーバーに引き継げます](phone-and-server)。（この 3 ページは英語です。）
- **初期設定から慎重**：何かを書き込む前に、プレビューで変更内容を見られます。大量の削除は確認を待ちます（同期の*元のプレイリストが自動で更新される*がオンの場合を除く）。すべてを読み取れなかったときは何も削除しません。
- **同期元が変わったとき**：新しい曲だけ追加（初期設定）、**最新バージョンをコピー**（削除も反映）、**すべての曲を残す**（アーカイブ：何も削除されず、新しい曲は最後に追加）から選べます。アーカイブは、Discover Weekly、Release Radar、daylist、チャートのように自動で変わるプレイリスト向けです。そのような同期元では、2 つの選択肢がすぐ下に表示されます。Desktop と Docker のページにも同じ 3 つがあります。
- **サービスは 1 つでも十分**：同じアカウントの 2 つのプレイリストを同期元と同期先にできます（Discover Weekly を、同じ Spotify の自分のプレイリストへ）。サービスが 1 つだけのときは、アプリがすぐ使える案を出します。[サービスが 1 つだけの場合](getting-started-ja#サービスが-1-つだけの場合)をご覧ください。
- **曲順**：希望すれば、Spotify、TIDAL、YouTube Music、Deezer、Jellyfin、Navidrome では同期先が同期元の曲順を保ちます（アーカイブを除く）。
- **双方向**：スイッチ 1 つで逆向きの同期が加わり、どちらで追加した曲ももう一方に届きます。**削除も同期**をオンにすると、片方で削除した曲がもう片方からも消えます。詳しくは [two-way playlist sync](two-way-sync)（英語）。
- **整理**：お気に入りの同期に星を付け、色に名前を付け、タグを追加して、検索や絞り込みに使えます（[方法](organise-syncs)、英語）。Telegram、ntfy、Discord などへの[通知](notification-channels)（英語）で、何が変わったかがわかります。

## よく使われる組み合わせ

- [Spotify から YouTube Music へ](spotify-youtube-music-ja) · [YouTube Music から Spotify へ](youtube-music-spotify-ja)
- [Spotify から Apple Music へ](spotify-apple-music-ja) · [Apple Music から Spotify へ](apple-music-spotify-ja)
- [Spotify と TIDAL](spotify-tidal-ja) · [Spotify と Amazon Music](spotify-amazon-music-ja)
- [Deezer から Spotify へ](deezer-spotify-ja) · [TIDAL から Spotify へ](tidal-spotify-ja) · [Amazon Music から Spotify へ](amazon-music-spotify-ja)
- [お気に入りの曲を移行する](transfer-liked-songs-ja)
- 英語：[Spotify と Qobuz](spotify-qobuz) · [Apple Music と YouTube Music](apple-music-to-youtube-music) · [Spotify と自分の Navidrome・Jellyfin・Plex](spotify-to-navidrome-jellyfin)

費用（無料です）と必要なもの：[プレイリストを無料で移行](playlist-transfer-ja)。うまくいかないときは[トラブルシューティング](troubleshooting-ja)へ。

[はじめに](getting-started-ja) · [ガイド一覧](./)
