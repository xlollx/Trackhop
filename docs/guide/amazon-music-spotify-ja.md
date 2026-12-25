---
title: "Amazon Music のプレイリストを Spotify に無料で移行"
description: "Amazon Music のプレイリストを Spotify へ、またはその逆に、無料・無制限で移行し、オープンソースの Android アプリで同期し続けられます。Trackhop のアカウントは不要。"
lang: ja
i18n: amazon-music-to-spotify
faq: transfer
---

# Amazon Music のプレイリストを Spotify に移行する

Amazon Music には、ほかのアプリがプレイリストを読むための公開された方法がありません。そのため、多くの移行サービスは対応していないか、有料です。Trackhop は Amazon 自身のページで Amazon Music にログインし、プレイリストを Spotify へ、またはその逆にコピーし、**同期し続ける**ことができます。無料のオープンソースで、Android で動きます。

## 必要なもの

- Android 8.0 以降と、[GitHub](https://github.com/xlollx/Trackhop/releases/latest) または [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) の Trackhop。Google Play 版と AppGallery 版では、無料の [Trackhop Bridge](google-play-version-ja) アプリも必要です。
- Amazon Music のアカウント（Prime または Unlimited）と Spotify のアカウント。

## 手順

1. **Amazon Music を接続**（*アカウント → コネクタを追加 → Amazon Music*）し、Amazon のページでログインします。
2. **Spotify を接続**します。
3. *同期 → 新しい同期*：同期元に *Amazon Music* とプレイリスト、同期先に *Spotify* と*新しいプレイリストを作成*を選びます（逆も可能）。まとめて移行するには*ツール → 複数のプレイリストを転送*。
4. **プレビュー**を見て実行し、選択が必要な曲を**確認**画面（同期カードの状態表示、たとえば *見つからず：3* をタップ）で確かめます。

## 知っておくと便利なこと

- Trackhop は Amazon Music にウェブプレーヤーの仕組みで接続します。公式のものではありません。今は動作しますが、Amazon がプレーヤーを変更すると更新が必要になることがあります。
- スマートフォンでのみ使えます。[Trackhop Desktop](desktop) と [Docker](docker) は Amazon Music にログインしません。
- Amazon Music は ISRC（録音のコード）を提供しないため、主に曲名、アーティスト、長さで照合します。不確かな一致が追加されることもあり、その曲はあとで確認画面に表示されます。
- Amazon Music へは、お気に入りの曲、保存したアルバム、フォロー中のアーティストも移せます：[Spotify から Amazon Music へ](spotify-amazon-music-ja)。

[はじめに](getting-started-ja) · [トラブルシューティング](troubleshooting-ja) · [ガイド一覧](./)

{% include related-transfers.html %}
