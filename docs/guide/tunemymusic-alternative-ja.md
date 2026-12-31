---
title: 無料でオープンソースの TuneMyMusic 代替アプリ
description: "無料のオープンソースソフトウェアで、曲数制限はありません。Trackhop は Spotify、Apple Music、YouTube Music の間でプレイリストを移行し、自動で同期し続けます。"
lang: ja
i18n: tunemymusic
---

# 無料でオープンソースの TuneMyMusic 代替アプリ

[TuneMyMusic](https://www.tunemymusic.com) は、音楽サービス間でプレイリストを移行できるウェブサービスです。Trackhop も同じように移行できるうえ、その後もスケジュールに沿って
**プレイリストを自動で同期し続けます**。無料で使え、アカウント登録や曲数制限はありません。
自分のスマートフォンやパソコンで動作するため、音楽サービスのアカウント情報は自分の手元に保持できます。

## 機能比較

| | Trackhop | TuneMyMusic |
|---|---|---|
| 料金 | 無料。全機能を利用可能 | 無料で試用可能。無料枠には曲数制限があり、Premium なら無制限で転送可能 |
| プレイリストの同期 | 1時間ごとから毎週までのスケジュールで毎回同期。曲の追加に加え、必要に応じて削除も反映 | Premium で自動同期 |
| アカウント | 不要 | ウェブサイト上で音楽サービスのアカウントを使用 |
| 動作環境 | Android スマートフォン、パソコン（[Windows、macOS、Linux](desktop)）、自分のサーバー（[Docker](docker)） | ブラウザ |
| 音楽サービスのログイン情報の管理 | 自分の端末のみ（暗号化して保存） | 各音楽アカウントへのアクセスをサービスに許可 |
| 自分の音楽サーバー | Navidrome などの Subsonic サーバー、Jellyfin、Plex に対応 | 対応サービス一覧にはありません |
| ソースコード | 公開（AGPL-3.0） | 公式ページに記載なし |

{% include rival-facts.html of="tunemymusic" %}

## TuneMyMusic が向いている場合

- **ブラウザーですぐに移行**したい場合。インストールは不要です。
- KKBOX、Pandora など、Trackhop が対応していないサービスを使いたい場合。

## Trackhop が向いている場合

- **サービスを乗り換えた後も以前のサービスを残している**、または2つを併用しており、
  同じプレイリストを両方で自動更新したい場合。
- **多数の曲が入ったプレイリスト**やライブラリ全体を、曲数制限やサブスクリプションなしで移行したい場合。
- **音楽サービスのアカウント情報をオンラインサービスに預けたくない**場合。
- **Navidrome、Jellyfin、Plex** を使い、自分の音楽をストリーミングサービスと同じプレイリストで
  楽しみたい場合。

## Trackhop への移行方法

1. Android なら [Trackhop](getting-started)、パソコンなら [Trackhop Desktop](desktop) をインストールします。
2. **アカウント**で2つのサービスを接続します。
3. **同期 → 新しい同期**を開き、同期元のプレイリストと同期先を選び、実行する頻度を設定します。 複数のプレイリストを一度に移行する場合は、**ツール → 複数のプレイリストを転送**を使います。 これは
   Android アプリの機能です。Desktop と Docker では、**プレイリスト** でサービスを開き、プレイリストにチェックを入れ、コピー先を選んで **コピー** を押します。
4. 同期先で見つからなかった少数の曲は、**確認**画面でチェックします。Trackhop が代わりの曲を提案します。
   追加された不確かな一致の曲もそこに表示されるので、あわせて確認してください。

詳しい手順：[Spotify から YouTube Music へ](spotify-to-youtube-music) ·
[Apple Music から Spotify へ](apple-music-to-spotify) · [Spotify から TIDAL へ](spotify-to-tidal) ·
[Spotify から Navidrome、Jellyfin、Plex へ](spotify-to-navidrome-jellyfin)。

## よくある質問

**Trackhop は本当に無料ですか？** はい。AGPL-3.0 でライセンスされたフリーソフトウェアで、有料プランや
曲数制限はありません。どのビルドにも広告は表示されません。

**iPhone でも使えますか？** {% include iphone-app.html no="iPhone 版アプリはありません。" %}パソコンなら、[Trackhop Desktop](desktop) で
スマートフォンアプリと同じことができます。自宅サーバーなら、
[Docker](docker) で同期を常時実行でき、そのページを iPhone のホーム画面に追加できます。
Desktop と Docker では、Spotify に自分のキーが必要で、キーは Premium アカウントにのみ発行されます。
そこでは Apple Music と Amazon Music は[ブラウザ経由](desktop#sign-in-with-the-browser)のプレビューです。Linux と Docker の Amazon Music は、注意書きに同意した場合だけ動きます。

{% include iphone-alpha.html %}

**お気に入りの曲やアルバムも移行できますか？** プレイリストだけでなく、お気に入りの曲、保存したアルバム、
フォロー中のアーティストも同期元に指定できます。

[ガイド一覧](./) · [Soundiiz の代替アプリ](soundiiz-alternative)
