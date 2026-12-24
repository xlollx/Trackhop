---
title: Apple Music のプレイリストを Spotify に移す
description: 無料のオープンソース Android アプリで、Apple Music のプレイリストとライブラリを Spotify に移し、同期を維持できます。Mac も iPhone も必要ありません。
lang: ja
i18n: apple-spotify
faq: transfer
---

# Apple Music のプレイリストを Spotify に移す

Spotify に乗り換える場合も、Apple Music と併用する場合も、Trackhop は Apple Music のプレイリストを
Spotify に移し、必要ならその後も**同期を維持**できます。Android スマートフォンで使えるので、
Mac も iPhone も有料の転送サービスも必要ありません。（Apple Music へのサインインはアプリ内の Web ページで行うため、
この機能はスマートフォン専用です。Trackhop Desktop と Docker では Apple Music を利用できません。）

## 必要なもの

- Android 8.0 以降で動作する [Trackhop](https://github.com/xlollx/Trackhop/releases/latest)。
- Apple Music のサブスクリプションと、Spotify アカウント。
  Android アプリなら Spotify は無料アカウントで使えます（GitHub 版と F-Droid 版はそのまま、Google Play 版と AppGallery 版は無料の [Trackhop Bridge](google-play-version) を追加）。それ以外では自分の Spotify キーが必要で、キーは Premium アカウントにのみ発行されます。

## 手順

1. **Apple Music を接続**（*アカウント → コネクタを追加 → Apple Music*）。かんたんな方法なら、
   Apple 自身のページで Apple ID を使ってサインインするだけで、ほかに設定は必要ありません。
2. **Spotify を接続**：かんたんな方法を使うか、自分で取得した無料のデベロッパーキーを使います。
3. **1 つずつ転送：** *同期 → 新しい同期* で、同期元に *Apple Music* とプレイリスト、
   同期先に *Spotify* と*新しいプレイリストを作成*を選びます。**まとめて転送：** *ツール → 複数のプレイリストを転送* なら、
   選択したプレイリストを一度にまとめて転送できます。
4. **プレビューを確認**して実行し、判断が必要な曲は**確認**画面で対応してください。

## 知っておくと便利なこと

- 両方のサービスに ISRC コードがある曲では、そのコードを使って同じ録音を照合するため、ほとんどの曲が正確に一致します。
  それ以外の曲は、曲名、アーティスト、長さで照合します。
- **ライブラリ**（プレイリストには入っていない、Apple Music に追加した曲）も同期元にできます。
  保存したアルバムも同様です。
- 同期をスケジュールしておけば、Apple Music に追加した新しい曲も自動的に Spotify に反映されます。

## その他の転送

Spotify から Apple Music への転送も同じように行えます。YouTube Music、TIDAL、Deezer、Amazon Music、
自分の Navidrome、Jellyfin、Plex サーバーも同様で、どのサービスからでも、どのサービスへでも転送できます。

[はじめに](getting-started) · [トラブルシューティング](troubleshooting) · [すべてのガイド](./)

{% include related-transfers.html %}
