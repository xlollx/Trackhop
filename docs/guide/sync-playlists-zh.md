---
title: "让歌单自动保持同步：工作原理"
description: "Trackhop 的计划同步如何工作：来源和目标、多久运行一次、会添加什么、会移除什么，以及最常用的服务组合。只用一个音乐服务也可以，免费且开源。"
lang: zh
i18n: sync-playlists
---

# 让歌单自动保持同步

把歌单复制一次很容易，让两份一直保持一致才麻烦。Trackhop 的**同步**会记住来源歌单和目标，手动或按计划更新目标：新歌会被添加；开启**同步删除**后，被删掉的歌也会从目标中移除。

## 一个同步会做什么

- **来源和目标**：Spotify、YouTube Music、Apple Music、Amazon Music、TIDAL、Deezer、Qobuz、Navidrome/Subsonic、Jellyfin、Emby、Plex、Lyrion、Mopidy；喜欢的歌曲和收藏的专辑也可以。
- **计划**：每小时、每 6 小时、每天、每周在你选的那天，或指定的日子。可在手机上、[Trackhop Desktop](desktop)（电脑开机时）或一直运行的 [Docker 服务器](docker)上运行。手机上创建的同步可以[交给你的服务器](phone-and-server)。（这三个页面为英文。）
- **默认谨慎**：预览会在写入任何内容之前显示将发生的变化；大量删除会等你确认，除非同步中开启了*源歌单会自动更新*；如果没能读到全部内容，就不会移除任何歌曲。
- **当来源发生变化时**：只添加新歌（默认）、**复制最新版本**（同步删除）或**保留每首歌**（存档：从不移除，新歌加在末尾）。存档适合会自己变化的歌单，比如 Discover Weekly、Release Radar、daylist 或排行榜：选择这类来源时，这两个选项就在下方；Desktop 和 Docker 的页面也有同样的三个选项。
- **一个服务就够**：来源和目标可以是同一账号的两个歌单（把 Discover Weekly 存到同一个 Spotify 的自己的歌单）；如果你只有一个服务，应用会给出现成的建议。参见[只连接一个服务](getting-started-zh#只连接一个服务)。
- **顺序**：在 Spotify、TIDAL、YouTube Music、Deezer、Jellyfin 和 Navidrome 上，可以让目标保持来源的顺序（存档除外）。
- **双向**：一个开关就能加上反方向的同步，在任何一边添加的歌都会到另一边；开启**同时同步删除**后，在一边移除的歌也会从另一边消失。详见 [two-way playlist sync](two-way-sync)（英文）。
- **井井有条**：给常用的同步加星标、给颜色起名字、添加标签，并据此搜索和筛选（[方法](organise-syncs)，英文）。通过 Telegram、ntfy、Discord 等发送的[通知](notification-channels)（英文）会告诉你每次运行改了什么。

## 常用组合

- [从 Spotify 到 YouTube Music](spotify-youtube-music-zh) · [从 YouTube Music 到 Spotify](youtube-music-spotify-zh)
- [从 Spotify 到 Apple Music](spotify-apple-music-zh) · [从 Apple Music 到 Spotify](apple-music-spotify-zh)
- [Spotify 和 TIDAL](spotify-tidal-zh) · [Spotify 和 Amazon Music](spotify-amazon-music-zh)
- [从 Deezer 到 Spotify](deezer-spotify-zh) · [从 TIDAL 到 Spotify](tidal-spotify-zh) · [从 Amazon Music 到 Spotify](amazon-music-spotify-zh)
- [迁移你喜欢的歌曲](transfer-liked-songs-zh)
- 英文：[Spotify 和 Qobuz](spotify-qobuz) · [Apple Music 和 YouTube Music](apple-music-to-youtube-music) · [Spotify 和你的 Navidrome、Jellyfin 或 Plex](spotify-to-navidrome-jellyfin)

费用（免费）和所需条件：[免费迁移歌单](playlist-transfer-zh)。遇到问题？[故障排除](troubleshooting-zh)。

[入门指南](getting-started-zh) · [全部指南](./)
