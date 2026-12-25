---
title: "Spotify から Amazon Music へ、お気に入りの曲も移行"
description: "Spotify のプレイリスト、お気に入りの曲、保存したアルバム、フォロー中のアーティストを Amazon Music へ無料・無制限で移行し、同期し続けられます。Android アプリ。"
lang: ja
i18n: spotify-amazon
faq: transfer
questions:
  - q: "Spotify のお気に入りの曲を Amazon Music のお気に入りに入れられますか？"
    a: "はい、Trackhop 2.4.6 からできます。同期元に Spotify のお気に入りの曲、同期先に Amazon Music のハートの付いたプレイリストを選びます。1 曲ずつ登録するため、曲が多いと時間がかかります。"
  - q: "保存したアルバムとフォロー中のアーティストも移せますか？"
    a: "はい。それぞれ別の同期です。保存したアルバムは保存したアルバムへ、フォロー中のアーティストはフォロー中のアーティストへ移します。Amazon Music にないものは、実行後に一覧で表示されます。"
  - q: "Google Play 版の Trackhop やパソコンでも使えますか？"
    a: "Google Play 版と AppGallery 版の Trackhop だけでは Amazon Music を使えません。別アプリの Trackhop Bridge が必要で、アルバムとアーティストは 1.11.0 以降、お気に入りの曲は 1.15.6 以降です。Desktop と Docker は Amazon Music にログインできません。"
---

# Spotify から Amazon Music へ：プレイリスト、お気に入りの曲、アルバム、アーティスト

Trackhop は Spotify のプレイリストを Amazon Music にコピーします。2.4.6 からは**お気に入りの曲**も、単なるプレイリストではなく Amazon Music のお気に入りに入れられます。**保存したアルバム**と**フォロー中のアーティスト**も移せます。無料のオープンソースで、曲数の制限はなく、両方を同期し続けることもできます。

## 始める前に

Amazon には、このようなアプリ向けの公開インターフェースがありません。Trackhop は Amazon 自身のページでログインし、その後は**ウェブプレーヤーのインターフェース**を使います。公式のものではありません。今は動作しますが、Amazon がプレーヤーを変えると止まることがあります。アプリは最初のログインの前にそのことを伝えます。

| バージョン | Amazon Music |
|---|---|
| Android、[GitHub](https://github.com/xlollx/Trackhop/releases/latest) または [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | 内蔵。お気に入りの曲は 2.4.6 から。F-Droid は新しいバージョンの公開が遅れるので、どのバージョンか確認してください |
| Android、Google Play または AppGallery | アプリ単体では不可。別アプリの [Trackhop Bridge](google-play-version-ja) が必要です。アルバムとアーティストは 1.11.0 以降、お気に入りの曲は 1.15.6 以降 |
| Desktop と Docker | 利用できません |

Spotify のアカウントと Amazon Music のアカウント（Prime または Unlimited）も必要です。ヨーロッパの一部のアカウントは Amazon の古いプレーヤーのままで、その場合は保存したアルバムとフォロー中のアーティストを使えません。

## プレイリストをコピーする

1. **Spotify**、続いて **Amazon Music** を接続します：*アカウント → コネクタを追加*。Amazon では、アカウントが属するストアを選び、Amazon のページでログインします。
2. *ツール → 複数のプレイリストを転送*：片方に Spotify、もう片方に Amazon Music。プレイリストと、必要なら*保存したアルバム*、*フォロー中のアーティスト*にチェックを入れます。
3. 開始し、終わったら**確認**画面を開きます（同期カードの状態表示、たとえば *見つからず：3* をタップ）。Amazon Music にないものや Trackhop が確信を持てなかったものが、候補とともに並んでいます。

## お気に入りの曲をコピーする

お気に入りの曲には専用の同期があります。

1. *同期 → 新しい同期*で、同期元に *Spotify* と*お気に入りの曲*を選びます。
2. 同期先に *Amazon Music* と、一覧の上にある**ハートの付いた**プレイリストを選びます。名前はアカウントの言語で表示されます。
3. **プレビュー**を見て実行します。

Amazon はお気に入りを 1 曲ずつ、およそ 0.5 秒ごとに受け付けます。1000 曲ならバックグラウンドで約 8 分です。Amazon から速度を落とすよう求められると、Trackhop はそこで止まり、次の実行で残りを続けます。ふつうのプレイリストがよければ、同期先に*新しいプレイリストを作成*を選んでください。

## 同期し続ける

これらの同期にスケジュール（1 時間ごと、6 時間ごと、毎日、毎週）を付けると、Spotify で追加した曲が自動で Amazon Music に届きます。

- **削除も反映**は、Spotify で削除したものにも従います。お気に入りの曲では注意してください。Spotify でお気に入りにしていない Amazon Music の曲は、**すべて**お気に入りから外れます。すでに Amazon Music 側にお気に入りがある場合はオフのままにしてください。
- 曲は曲名、アーティスト、長さで照合します。不確かな一致が追加されることもあり、その曲はあとで確認画面に表示されます。選んだ内容は記憶されます。

## 逆方向

ここで説明したことは Amazon Music から Spotify へも同じようにできます：[Amazon Music から Spotify へ](amazon-music-spotify-ja)。

[お気に入りの曲を移行する](transfer-liked-songs-ja) · [はじめに](getting-started-ja) · [トラブルシューティング](troubleshooting-ja) · [ガイド一覧](./)

{% include related-transfers.html %}
