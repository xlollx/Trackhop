---
title: Spotify のプレイリストを Apple Music に移す
description: オープンソースの Android アプリで、Spotify のプレイリストとお気に入りの曲を無料で Apple Music に移し、同期を維持できます。アカウント不要、制限なし、Mac も必要ありません。
lang: ja
i18n: spotify-apple
faq: transfer
---

# Spotify のプレイリストを Apple Music に移す

Apple Music に乗り換える場合も、Spotify と併用する場合も、Trackhop は Spotify のプレイリストとお気に入りの曲を
Apple Music にコピーし、必要ならその後も**同期を維持**できます。Android スマートフォンで使える無料のオープンソースアプリで、
Trackhop アカウントも曲数制限もありません。

## 必要なもの

- Android 8.0 以降で動作する [Trackhop](https://github.com/xlollx/Trackhop/releases/latest)（[F-Droid](https://f-droid.org/packages/com.xlollx.songport/) からも入手可能）。
- Apple Music のサブスクリプションと、Spotify アカウント。
  Android アプリなら Spotify は無料アカウントで使えます（GitHub 版と F-Droid 版はそのまま、Google Play 版と AppGallery 版は無料の [Trackhop Bridge](google-play-version) を追加）。それ以外では自分の Spotify キーが必要で、キーは Premium アカウントにのみ発行されます。自分のキーを使う場合、アプリが読み取れるのは、自分が作成したプレイリストと共同編集しているプレイリストだけです。

## 手順

1. **Spotify を接続**（*アカウント → コネクタを追加 → Spotify*）。
2. **Apple Music を接続**：アプリ内に表示される Apple のページで、Apple ID を使ってサインインします。
3. **1 つずつ転送：** *同期 → 新しい同期* で、同期元に *Spotify* とプレイリスト（または*お気に入りの曲*）、
   同期先に *Apple Music* と*新しいプレイリストを作成*を選びます。**まとめて転送：** *ツール → 複数のプレイリストを転送*。
4. **プレビューを確認**して実行し、判断が必要な曲は**確認**画面で対応してください。

## 知っておくと便利なこと

- Apple Music 側に ISRC コードがある場合は、まずそのコードで同じ録音を照合し、次に曲名、アーティスト、長さで照合します。
  不確かな一致の曲も追加されることがあります。その曲は、見つからなかった曲と同じく、あとで候補とともに確認画面に表示されます。
- Apple ID でサインインした場合、Apple Music への同期では、Spotify のプレイリストから削除された曲も Apple Music 側から削除されます。
  デベロッパートークンの場合は削除できません。Apple の API では、アプリからプレイリストへの曲の追加はできても削除はできないため、
  同期では新しい曲を追加するだけで、Spotify 側から曲が削除されると、その旨がレポートに記載されます。
- パソコンでは、[Trackhop Desktop](desktop) と [Docker](docker) が[ブラウザ経由](desktop#sign-in-with-the-browser)で Apple Music にサインインします（プレビュー）。

[はじめに](getting-started) · [Apple Music から Spotify へ](apple-music-to-spotify) · [すべてのガイド](./)

{% include related-transfers.html %}
