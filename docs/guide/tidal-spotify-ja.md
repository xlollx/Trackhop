---
title: "TIDAL のプレイリストを Spotify に無料で移行"
description: "TIDAL のプレイリスト、お気に入りの曲、保存したアルバム、フォロー中のアーティストを Spotify へ無料・曲数無制限で移行し、同期し続けられます。オープンソース。"
lang: ja
i18n: tidal-to-spotify
faq: transfer
---

# TIDAL のプレイリストを Spotify に移行する

Trackhop は、TIDAL のプレイリスト、お気に入りの曲、保存したアルバム、フォロー中のアーティストを Spotify に移し、その後も**同期し続ける**ことができます。無料のオープンソースで、Trackhop のアカウントは不要、曲数の制限もありません。

## 必要なもの

- Android 8.0 以降で動作する [Trackhop](https://github.com/xlollx/Trackhop/releases/latest)（[F-Droid](https://f-droid.org/packages/com.xlollx.songport/) からも入手可能）、または [Trackhop Desktop](desktop) / [Docker サーバー](docker)。
- TIDAL アカウントと Spotify アカウント。
  Android アプリなら Spotify は無料アカウントで使えます（GitHub 版と F-Droid 版はそのまま、Google Play 版と AppGallery 版は無料の [Trackhop Bridge](google-play-version-ja) を追加）。それ以外では自分の Spotify キーが必要で、キーは Premium アカウントにのみ発行されます。
- 無料の TIDAL 開発者キー。アプリが該当するページを開き、手順を 1 つずつ表示します。

## 手順

1. **TIDAL を接続**（*アカウント → コネクタを追加 → TIDAL*）：アプリが手順を 1 つずつ表示します。
2. **Spotify を接続**。
3. *同期 → 新しい同期*：同期元に *TIDAL* とプレイリスト、同期先に *Spotify* と*新しいプレイリストを作成*を選びます。お気に入りの曲は、両側で*お気に入りの曲*を選びます。保存したアルバムとフォロー中のアーティストは、それぞれ別の同期です。
4. **プレビュー**を開いて実行します。Spotify にないものは、同期カードの状態表示（例：*見つからず：3*）をタップすると見られます。英語表示の Desktop と Docker では、カードの *Review* リンクを開きます。

**まとめて移行する場合**：Android アプリでは*ツール → 複数のプレイリストを転送*。Desktop と Docker では、*Playlists* で TIDAL を開き、プレイリストにチェックを入れ、*Copy the ticked playlists to* で Spotify を選び、続けて同期したい場合は *Keep them in sync (daily)* にもチェックを入れてから *Copy* を押します。コピーはプレビューなしですぐに始まります。

## 知っておくと便利なこと

- 自分の Spotify キーを使うと、TIDAL が提供する録音のコード（ISRC）で曲を検索します。同じ録音が Spotify にあれば、それが見つかります。キーなしのログインではこのコードで検索できないため、曲名、アーティスト、長さで判断します。
- 逆方向：[Spotify から TIDAL へ](spotify-tidal-ja)。

[はじめに](getting-started-ja) · [トラブルシューティング](troubleshooting-ja) · [ガイド一覧](./)

{% include related-transfers.html %}
