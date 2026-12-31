---
title: 無料でオープンソースの Soundiiz 代替アプリ
description: "曲数制限なしで使える、無料・オープンソースの Soundiiz 代替アプリ。Trackhop は Spotify、Apple Music、YouTube Music 間でプレイリストを移行し、常に同期された状態に保ちます。"
lang: ja
i18n: soundiiz
---

# 無料でオープンソースの Soundiiz 代替アプリ

[Soundiiz](https://soundiiz.com) は、音楽サービス間でプレイリストを移行するためのウェブサービスです。Trackhop も同じようにプレイリストを移行できますが、注力しているのはその先です。
**プレイリストを長期にわたって同じ状態に保つ**ことをスケジュールに沿って自動で行います。
アカウント登録もサブスクリプションも不要で、曲数やプレイリスト数に制限はありません。
自分のスマートフォンやコンピューター上で動作するため、音楽アカウントを第三者に預ける必要もありません。

## 比較

| | Trackhop | Soundiiz |
|---|---|---|
| 料金 | 無料。すべての機能を利用可能 | 無料プランは制限あり。有料プランで機能を拡張 |
| プレイリストの移行 | すべてまとめて、または 1 件ずつ移行可能。曲数制限なし | 無料プラン：一度に移行できるのは 1 件のプレイリストまで。選択できる曲数に上限あり。一括転送は有料 |
| プレイリストの同期を維持 | 1 時間ごとから毎週までのスケジュールで同期。曲の追加に加え、必要に応じて削除も反映 | 無料プランでは同期は 1 件まで。有料プランでは複数の同期に対応 |
| アカウント | 不要 | Soundiiz アカウント |
| 動作環境 | 自分の Android スマートフォン、コンピューター（[Windows、macOS、Linux](desktop)）、または自分のサーバー（[Docker](docker)） | ブラウザ、または iPhone と Android のアプリ |
| 音楽サービスのログイン情報の保管場所 | 自分のデバイスのみ（暗号化して保存） | 各音楽アカウントへのアクセスをサービスに許可 |
| 自分の音楽サーバー | Navidrome、その他の Subsonic サーバー、Jellyfin、Plex | こちらも一覧にあり: Navidrome などの Subsonic サーバー、Jellyfin、Emby、Plex |
| ソースコード | 公開（AGPL-3.0） | 公式ページに記載なし |

{% include rival-facts.html of="soundiiz" %}

## Soundiiz のほうが適している場合

- 何もインストールせず、**ブラウザから一度だけ移行したい**場合。
- Beatport や Pandora など、Trackhop が接続できないサービスを利用したい場合。

## Trackhop のほうが適している場合

- **2 つのサービスを使い続ける**場合（自宅では Spotify、車内では YouTube Music、自分のファイル用には
  Navidrome サーバーなど）で、どこでも同じプレイリストを自動で最新の状態に保ちたいとき。
- **大規模なプレイリスト**や多数のプレイリストがあり、分割せずに移行したい場合。
- **音楽アカウントをオンラインサービスに預けたくない**場合。
- プレイリストをスケジュールに沿ってファイルに**バックアップ**したい場合。

## Trackhop への移行

1. Android には [Trackhop](getting-started) を、コンピューターには [Trackhop Desktop](desktop) をインストールします。
2. **アカウント**で 2 つのサービスを接続します。
3. **同期 → 新しい同期**を開き、同期元のプレイリストと同期先を選んでから、実行頻度を設定します。 ライブラリ全体を一度に移行する場合は、**ツール → 複数のプレイリストを転送**を使います。 これは
   Android アプリの機能です。Desktop と Docker では、**プレイリスト** でサービスを開き、プレイリストにチェックを入れ、コピー先を選んで **コピー** を押します。
   お気に入りの曲、アルバム、アーティストは、両方のサービスが対応していれば、それぞれ別の同期を作成してください（Apple Music にアーティストは転送できません）。
4. 同期先にない曲は、**確認**でチェックします。Trackhop が代替候補を提案します。
   追加された不確かな一致の曲もそこに表示されるので、あわせて確認してください。

詳しい手順はこちら：[Spotify から YouTube Music へ](spotify-to-youtube-music) ·
[Apple Music から Spotify へ](apple-music-to-spotify) · [Spotify から TIDAL へ](spotify-to-tidal) ·
[Spotify から Navidrome、Jellyfin、Plex へ](spotify-to-navidrome-jellyfin)。

## よくある質問

**Trackhop は本当に無料ですか？** はい。AGPL-3.0 ライセンスのフリーソフトウェアで、有料プランや、
課金しないと使えない機能はありません。どのビルドでも広告は表示されません。

**iPhone でも使えますか？** {% include iphone-app.html no="iPhone 版のアプリはありません。" %}コンピューターでは、[Trackhop Desktop](desktop) で、
スマートフォンアプリと同じことができます。自宅のサーバーでは
[Docker](docker) を使って 24 時間休みなく同期を実行でき、そのページを iPhone のホーム画面に追加することもできます。
Desktop と Docker では、Spotify に自分のキーが必要で、キーは Premium アカウントにのみ発行されます。
そこでは Apple Music と Amazon Music は[ブラウザ経由](desktop#sign-in-with-the-browser)のプレビューです。Linux と Docker の Amazon Music は、注意書きに同意した場合だけ動きます。

{% include iphone-alpha.html %}

**Soundiiz も使い続けられますか？** もちろんです。Trackhop はプレイリスト自体を扱うため、
移行に何を使ったかは関係ありません。

[ガイド一覧](./) · [TuneMyMusic の代替アプリ](tunemymusic-alternative)
