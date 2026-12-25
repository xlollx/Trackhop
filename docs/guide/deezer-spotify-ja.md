---
title: Deezer のプレイリストを Spotify に移す
description: Deezer のプレイリストとお気に入りの曲を無料で Spotify に移し、同期を維持できます。オープンソースで、Android、Windows、macOS、Linux、Docker に対応しています。
lang: ja
i18n: deezer-spotify
faq: transfer
---

# Deezer のプレイリストを Spotify に移す

Trackhop は Deezer のプレイリストとお気に入りの曲を Spotify にコピーし、必要に応じて**同期を維持**できます。
無料のオープンソースで、Trackhop アカウントも曲数制限もありません。

## 必要なもの

- Android 8.0 以降で動作する [Trackhop](https://github.com/xlollx/Trackhop/releases/latest)（[F-Droid](https://f-droid.org/packages/com.xlollx.songport/) からも入手可能）、または [Trackhop Desktop](desktop) / [Docker サーバー](docker)。
- Deezer アカウントと Spotify アカウント。
  Android アプリなら Spotify は無料アカウントで使えます（GitHub 版と F-Droid 版はそのまま、Google Play 版と AppGallery 版は無料の [Trackhop Bridge](google-play-version) を追加）。それ以外では自分の Spotify キーが必要で、キーは Premium アカウントにのみ発行されます。

## 手順

1. **Deezer を接続**（*アカウント → コネクタを追加 → Deezer*）し、Deezer のページでサインインします。Trackhop には独自の Deezer アプリがないため、Deezer の公式サインインは新規ユーザーには提供されません（詳しくはアプリ内の*Deezer がないのはなぜ？*で説明しています）。こちらの接続方法は、GitHub、F-Droid、Desktop、Docker の各バージョンで利用できます。
2. **Spotify を接続**。
3. *同期 → 新しい同期*：同期元に *Deezer* とプレイリスト、同期先に *Spotify* と*新しいプレイリストを作成*を選びます。お気に入りの曲は、両側で*お気に入りの曲*を選びます。保存したアルバムとフォロー中のアーティストは、このログインでは移せず、Deezer の公式 API（下記）でのみ移せます。
4. **プレビュー**を開いて実行します。Spotify にないものは、同期カードの状態表示（例：*見つからず：3*）をタップすると見られます。英語表示の Desktop と Docker では、カードの *Review* リンクを開きます。

**まとめて移行する場合**：Android アプリでは*ツール → 複数のプレイリストを転送*。Desktop と Docker では、*Playlists* で Deezer を開き、プレイリストにチェックを入れ、*Copy the ticked playlists to* で Spotify を選び、続けて同期したい場合は *Keep them in sync (daily)* にもチェックを入れてから *Copy* を押します。コピーはプレビューなしですぐに始まります。

## 知っておくと便利なこと

- Deezer の Family プランでは、目的のプレイリストがあるプロフィールを選びます。サインイン後にアプリが選択を求めます。あとから変更するには、*アカウント → ⋮ → Deezer のプロフィール*を使います。
- Deezer の公式 API を使う場合（既にアプリ ID を持っている人のみ。Trackhop には独自のものがなく、Deezer は新規作成も受け付けていません）、プレイリストには ISRC コードが含まれないため、曲名、アーティスト、アルバム、長さで曲を照合します。かんたんな方法によるサインインでは ISRC も読み取ります。不確かな一致の曲も追加されることがあります。その曲はあとで確認画面に表示されるので、確認してください。
- 公開されている Deezer のプレイリストなら、リンクだけで同期できます。Deezer へのサインインは不要です。
- 同じ方法で、YouTube Music、Apple Music、TIDAL、Amazon Music、Navidrome、Jellyfin、Plex へも転送できます。

[はじめに](getting-started) · [トラブルシューティング](troubleshooting) · [すべてのガイド](./)

{% include related-transfers.html %}
