---
title: "在 Spotify、YouTube Music 等服务之间迁移喜欢的歌曲"
description: "在 Spotify、YouTube Music、Apple Music、TIDAL、Amazon Music 等服务之间免费复制喜欢的歌曲、收藏的专辑和关注的艺人，没有数量限制，并可保持同步。"
lang: zh
i18n: transfer-liked-songs
---

# 迁移你喜欢的歌曲

喜欢的歌曲往往是一个人最长的“歌单”，也是迁移工具最先限制的部分。Trackhop 把**喜欢的歌曲和收藏的专辑**当作普通歌单处理：不限数量地复制到另一个服务，并可**保持同步**。

## 操作步骤

1. 连接两个服务（*账号 → 添加连接器*）。
2. *同步 → 新建同步*：来源选择**喜欢的歌曲**（或*已保存的专辑*、*关注的艺人*）；目标选择另一个服务的**喜欢的歌曲**，也可以选择一个新歌单。
3. 查看**预览**，运行，然后打开**检查**页面（点同步卡片上的状态，例如 *未找到：3*；在 Desktop 和 Docker 上点 *Review* 链接）。

## 需要了解的事项

- 几千首歌也没问题：搜索在后台进行，应用会显示进度，检查中会列出没有找到的歌曲。
- YouTube Music 里标记喜欢的歌曲可能包含视频：会按“艺人 - 歌名”读取。
- 在 Amazon Music（2.4.6 起）上，请选择带爱心的歌单作为目标：喜欢的歌曲就在那里（[从 Spotify 到 Amazon Music，分步说明](spotify-amazon-music-zh)）。
- 在 TIDAL 上，它们会进入你的收藏，专辑和艺人也一样（[从 Spotify 到 TIDAL](spotify-tidal-zh)）。
- 在你自己的服务器上，它们会变成 Navidrome 的星标、Jellyfin 的收藏和 Plex 的五星（[把 Spotify 带到你的服务器](spotify-to-navidrome-jellyfin)，英文）。
- 收藏的专辑和关注的艺人是单独的同步，适用于支持它们的服务（少数仍在使用旧版播放器的 Amazon Music 账号除外）。在 Deezer 上只能通过其官方 API 使用。

[让歌单保持同步](sync-playlists-zh) · [入门指南](getting-started-zh) · [全部指南](./)
