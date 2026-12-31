---
bridge: false
title: "Google Play 版で Spotify などを使う 3 つの手順"
description: "Google Play 版の Trackhop で Spotify、YouTube Music、Amazon Music にログインできないときは、無料の Trackhop Bridge を 3 つの手順で追加するか、すべて入った GitHub 版に切り替えます。"
lang: ja
i18n: google-play-version
---

# Google Play 版で Spotify などを使う 3 つの手順

Google Play 版の Trackhop は、各サービスの公式インターフェースだけを使います。その中には、ふつうの人が持っていないものを求めるサービスがあります。Spotify は自分の開発者アプリ、YouTube Music は Google Cloud のキーが必要で、Amazon Music には公開されたインターフェースがありません。無料の **Trackhop Bridge** アプリを入れると、これらすべてにかんたんなログインが加わります。ブラウザと同じように、サービス自身のページでログインするだけです。

<p><a class="button-dl" href="https://github.com/xlollx/Trackhop-Bridge/releases/latest">Trackhop Bridge をダウンロード</a></p>

## 始める前に

かんたんなログインは、サービスの公式 API ではなく、各サービスのウェブプレーヤーと同じ仕組みを使います。これはそれらのサービスの利用規約に反します。サービス側の変更で使えなくなることがあり、最悪の場合、ログインしたアカウントがサービスによって制限される可能性もあります。パスワードを入力するのはサービスのページだけで、保存されることはありません。詳しくは [Connector plugins](/plugin-interface)（英語）。

## 1. ダウンロード

このページをスマートフォンで開き、**Trackhop Bridge をダウンロード**をタップします。開いたページで、名前が `.apk` で終わるファイル（*Assets* の下）をタップします。ブラウザが「有害な可能性がある」と表示することがありますが、これは Google Play 以外のアプリすべてに出る警告です。Bridge はオープンソースで、コードは [GitHub](https://github.com/xlollx/Trackhop-Bridge) にあります。

## 2. インストールを一度だけ許可

ダウンロードしたファイルを開きます。ブラウザにアプリのインストールを許可するかを Android が尋ねるので、**設定**をタップし、この提供元のアプリを許可してから戻り、**インストール**をタップします。この操作は一度だけです。あとでスイッチをオフに戻してもかまいません。

## 3. 開いてログイン

**Trackhop Bridge** を開き、**Spotify** などのサービスをタップします。注意書きを読み、Spotify のページでログインすれば完了です。Trackhop に戻ると、*アカウント › コネクタを追加*に、かんたんなログインの Spotify が表示されます。Bridge の新しいバージョンが出ると、Bridge が知らせます。

## または：すべて入った 1 つのアプリ

[GitHub の Trackhop APK](https://github.com/xlollx/Trackhop/releases/latest)（と [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) 版）には、これらのログインが最初から入っているので Bridge は不要です。GitHub 版は、更新もワンタップでインストールできます。Google Play 版をアンインストールする前に、バックアップを保存し（*設定 › バックアップと復元*）、ファイルをアプリの外に置いてください。アンインストールするとアプリのデータは消えます。そのあとアンインストールし、この版をインストールしてバックアップを復元します。手順は [Switching between builds](versions#switching-between-builds)（英語）にあります。

[はじめに](getting-started-ja) · [トラブルシューティング](troubleshooting-ja) · [ガイド一覧](./)
