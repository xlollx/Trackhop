---
title: YouTube Music のプレイリストを Spotify に移す
description: YouTube Music のプレイリストや「お気に入りの曲」を無料で Spotify にコピーし、同期を維持できます。オープンソースで、Android、Windows、macOS、Linux、Docker に対応。Trackhop アカウントは不要です。
lang: ja
i18n: ytm-spotify
faq: transfer
---

# YouTube Music のプレイリストを Spotify に移す

Trackhop は、YouTube Music のプレイリストや「お気に入りの曲」を Spotify に移し、その後も手動または
スケジュール実行で**同期を維持**できます。無料のオープンソースで、Trackhop アカウントも不要です。
すべての処理はスマートフォンまたはパソコン上で行われます。

## 必要なもの

- Android 8.0 以降で使える [Trackhop](https://github.com/xlollx/Trackhop/releases/latest)（[F-Droid](https://f-droid.org/packages/com.xlollx.songport/) でも入手可能）、
  Windows、macOS、Linux 向けの [Trackhop Desktop](desktop)、または [Docker サーバー](docker)。
- YouTube Music 用の Google アカウントと、Spotify アカウント。
  Android アプリなら Spotify は無料アカウントで使えます（GitHub 版と F-Droid 版はそのまま、Google Play 版と AppGallery 版は無料の [Trackhop Bridge](google-play-version) を追加）。それ以外では自分の Spotify キーが必要で、キーは Premium アカウントにのみ発行されます。

## 手順

1. **YouTube Music を接続**（*アカウント → コネクタを追加 → YouTube Music*）：Google のページでログインします。
2. **Spotify を接続**します。
3. **1 つのプレイリスト：** *同期 → 新しい同期* で、同期元に *YouTube Music* とプレイリスト（または *お気に入りの曲*）、
   同期先に *Spotify* と *新しいプレイリストを作成* を選びます。**まとめて転送：** *ツール → 複数のプレイリストを転送* を使います。
   これは Android アプリの機能です。Desktop と Docker では、*Playlists* でサービスを開き、プレイリストにチェックを入れ、*Copy the ticked playlists to* で Spotify を選び、続けて同期したい場合は *Keep them in sync (daily)* にもチェックを入れてから *Copy* を押します。コピーはプレビューなしですぐに始まります。
   お気に入りの曲、アルバム、アーティストは、それぞれ別の同期を作成してください。自分の Google キーを使う場合、Trackhop が読み取れるのはプレイリストとお気に入りの曲だけです。
   *複数のプレイリストを転送* では、すでにこの 2 つのサービス間の同期があるプレイリストは、その同期を使います。*新しい同期* では、同期がもう 1 つ作られます。
4. **プレビュー**を確認して実行し、Spotify で見つからなかった曲は**確認**画面でチェックします。

## 知っておくと便利なこと

- YouTube Music には曲と動画が混在しています。動画のタイトルは「アーティスト - 曲名」として読み取り、Spotify で曲を探します。
  Spotify に別バージョンの曲しかない場合、Trackhop がそれを追加することがあります。
  不確かな一致は、同期後に**確認**画面に表示されます。リマスター版など、別バージョンでもそこに表示されないことがあります。
  バージョンが気になる場合は、プレイリストも確認してください。
- 同期をスケジュールしておけば、YouTube Music のプレイリストに曲が追加されても、Spotify を常に最新の状態に保てます。
  **削除も反映**をオンにすれば、削除した曲も反映されます。
- 逆方向の [Spotify から YouTube Music への転送](spotify-to-youtube-music)も可能です。

[はじめに](getting-started) · [トラブルシューティング](troubleshooting) · [すべてのガイド](./)

{% include related-transfers.html %}
