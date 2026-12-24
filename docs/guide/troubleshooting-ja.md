---
title: "トラブルシューティング：Spotify・Apple Music・同期のエラー"
description: "Trackhop のログに出るエラーの直し方をサービスごとに説明します。Spotify、Apple Music、Amazon Music、YouTube Music、自分のサーバー、動かない予約同期まで。"
lang: ja
i18n: troubleshooting
---

# トラブルシューティング

アプリに表示されたエラーは、*設定 → 詳細設定 → ログ* にも残ります。ここに載っていない場合は[問題を報告する](reporting-a-problem-ja)をご覧ください。

## Spotify

**自分のキーで「Spotify がリクエストを拒否しました（Forbidden）」と出る。** 2026 年 2 月以降、Spotify の *Development Mode* のアプリが読めるのは、接続したアカウントが作成したか共同編集しているプレイリストだけです。他の人のプレイリストや、Spotify が作るもの（Discover Weekly、Release Radar、編集部のプレイリスト）は読めません。自分のプレイリストとお気に入りの曲は使えます。また、developer.spotify.com にあるアプリの *User Management* に登録したアカウントでしか使えません。他の人のプレイリストは、Spotify で曲を自分のプレイリストにコピーしてからそれを同期するか、かんたんな方法（*Spotify (web)*）を使ってください。こちらはアカウントで開けるプレイリストならどれでも読めます。

**「Spotify did not hand out a token」。** ウェブのセッションに再ログインが必要です。*アカウント → Spotify (web) → 接続解除* のあと、もう一度接続してください。

## Apple Music

**「ライブラリには有効な Apple Music のサブスクリプションが必要です」。** Apple はサブスクリプションの加入者にしかライブラリの読み取りと変更を認めていません。加入していない場合、Apple Music は同期元にも同期先にもできません。

**Apple Music から曲が削除されない。** 開発者トークンを使うと Trackhop は Apple の API で接続しますが、この API はプレイリストから曲を削除できません。そのため、削除も反映する同期でも Apple Music には追加だけが行われ、レポートにもそう書かれます。Apple ID でのログインで接続すれば、削除もできます。

## Amazon Music

**「The Amazon session has expired」「served the player to a signed-out visitor」。** Amazon のセッションが切れています。*アカウント → Amazon Music → 接続解除* のあと、もう一度接続してください。ログイン画面が自動で閉じないときは*完了*をタップします。

**「Amazon Music updated its web player (… is no longer known)」。** Amazon がプレーヤーを変更したため、コネクタの更新が必要です。[Amazon Music capture](amazon-music-capture)（英語）を確認のうえ、お知らせください。

**Amazon のプレイリストを Trackhop から公開・非公開に切り替えることはできません。** Amazon Music 側で変更してください。名前の変更はできます。GitHub 版か F-Droid 版のアプリ、または Trackhop Bridge 1.11.0 以降が必要です。

## YouTube Music

**大きな最初の同期で長く止まる。** 検索が多いと、Google はその接続元の速度を落とします。アプリは指示された時間だけ待ってから再開します。1000 曲の最初の同期には 1〜2 時間かかることがあります。2 回目以降は新しい曲だけを検索します。

**公式の方法：「Access blocked: Trackhop has not completed the Google verification process」。** 自分の Google キーを使う場合、Gmail アドレスをキーの**テストユーザー**に登録し（Google Auth Platform › Audience › Test users）、必ずそのアカウントでログインしてください。このエラーと、そのほかの Google のエラー（redirect_uri_mismatch、invalid_client、毎週ログアウトされる、など）の直し方は [YouTube Music を自分の Google キーで使う](youtube-google-key)（英語）にあります。

**公式の方法：「quota exceeded」。** YouTube Data API で検索できるのは、キー 1 つにつき 1 日約 100 回です。大きなプレイリストにはかんたんな方法を使ってください。

## 自分のサーバー {#personal-servers}

**Ampache：「Ampache がパスワードを拒否しました」。** Trackhop は Ampache の Subsonic API を使い、*Subsonic / Navidrome* として接続します。Ampache はこの接続を、ウェブページのパスワードではなく、別の **Subsonic パスワード**で確認します。Ampache で*設定 → アカウント*を開き、*Subsonic パスワード*を設定して（または *API キー*をコピーして）保存し、Trackhop のパスワード欄に入力してください。ユーザー名は同じです。

**Plex：新しいプレイリストはどこに作られますか？** 「新しいプレイリストを作成」する同期は、Plex のアプリと同じように、サーバーに音楽のプレイリストを作ります。Plex の *Playlists* に表示されます。

## ウェブからのログインで接続できない

かんたんな方法では、サービス自身のページでログインします。ページが古いアカウント（Google でログインしたものが多いです）を覚えていて接続されないままになるときは、コネクタの *⋮ → 最初からやり直す* を使ってください。ログアウトし、Trackhop がそのサイトについて保存していたものを消します。そのあと接続し直してください。サービス側のアカウントには影響しません。それでも接続できない場合は、*設定 → 詳細設定 → ログ* から[報告してください](reporting-a-problem-ja)。ログインがどこまで進んだかがレポートに書かれます。

## スケジュールした同期が実行されない

一部のスマートフォン（Samsung、Xiaomi、Huawei、Oppo）は、バックグラウンドのアプリを止めます。*設定 → 同期 → スケジュールした同期が実行されない場合 → 電池の設定を開く* から、Trackhop を電池の最適化の対象外にしてください。システムに中断された同期は自動で再開します（ログの「paused by the system … will resume」は正常です）。

## 同期が多くの曲を削除しようとしている

*削除も反映*がオンのとき、10 曲を超え、かつ同期先の 4 分の 1 を超える曲を削除することになると、その削除は保留されます（新しい曲は追加されます）。状態には*削除が保留中*と表示されます。*双方向*の同期では、両側に共通する曲の 4 分の 1 にあたる場合、2 曲でも保留されます。状態をタップして**プレビュー**を開いてください。同期元から本当に曲がなくなったのなら、*これらの … 曲を同期先から削除*にチェックを入れてそこから実行します。そうでなければ、サービスが不完全な一覧を返しただけなので、何も削除してはいけません。*元のプレイリストが自動で更新される*がオンの場合を除き、スケジュールした同期が、これほど多くの曲を自動で削除することはありません。同期先の重複（同じ曲の別バージョンが 2 つ）もここに表示されます。サービス自身が数える曲数より渡された曲が少ない場合は、何も変更せずに同期が止まることがあり、その旨が表示されます。

**すべての曲を残す（アーカイブ）**に設定した同期は何も削除しないので、保留される削除もありません。同期先は増えていくだけです。

## 貼り付けたリンクが認識されない

プレイリストの共有リンクを使ってください（open.spotify.com/playlist/…、music.youtube.com/playlist?list=…、music.apple.com/…、Spotify の短縮リンクも可）。アルバムやアーティストのリンクはプレイリストではありません。

## 一時停止や停止がすぐに効かない

どちらも手順と手順の間で効きます。長い手順（大きなプレイリストの読み取り、ウェブプレーヤーの起動）の途中では、現在の手順が終わり次第止まるとカードに表示されます。

[はじめに](getting-started-ja) · [プレイリストを同期し続ける](sync-playlists-ja) · [ガイド一覧](./)
