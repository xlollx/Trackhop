---
title: "把 Spotify 或 YouTube Music 歌单导出为 CSV 或 M3U"
description: "把 Spotify、YouTube Music、Apple Music、TIDAL 或 Deezer 的歌单保存为 CSV、M3U、XSPF 或 JSON，并按计划备份所有歌单。免费开源。"
lang: zh
i18n: export-playlist-csv
---

# 把歌单导出为 CSV 或 M3U

Trackhop 可以把任何已连接服务的歌单保存成属于你自己的文件：**CSV** 用于表格，**M3U** 或 **XSPF** 用于音乐播放器，**JSON** 用于脚本。它还能手动或按计划一次备份**所有**歌单，这样账号被删除也不会丢失。

## 导出一个歌单

1. 连接服务（*账号 → 添加连接器*）：Spotify、YouTube Music、Apple Music、TIDAL、Deezer、Amazon Music、Navidrome、Jellyfin、Plex 等。
2. *工具 → 导出歌单*：选择歌单和格式，把文件保存到任意位置（手机存储、Drive、Nextcloud 等）。

你关注的播客也可以导出为 **OPML**，即 AntennaPod、Pocket Casts 和 Podcast Addict 使用的格式。OPML 文件可以像歌单文件一样导入；同步到 Spotify 或 Deezer 关注的播客时，会把它们添加到那里。

## 备份全部内容

*工具 → 备份与恢复 → 立即备份所有歌单*会把每个已连接服务的所有歌单和喜欢的歌曲保存为带日期的文件，并保留每个歌单最近的几个版本。选好文件夹和计划后会自动进行，文件会复制到应用之外的文件夹。

同一页面还能把整个 Trackhop 配置（同步、设置、你选定的匹配）保存为一个 `.trackhop` 文件，以便在新手机或 [Trackhop Desktop](desktop) 上恢复。

## 再导入回来 {#and-back-in}

CSV、M3U、XSPF、JSPF、WPL/ZPL、iTunes XML、rekordbox XML、JSON 文件或纯文本列表也可以作为同步的**来源**：*工具 → 文件歌单 → 导入文件*，然后与任意服务同步。要从 Trackhop 无法连接的服务迁出歌单，或从备份中恢复歌单，就用这个方法。

- 个人导出文件按内容识别，与文件名无关：**Shazam** 的 CSV、**Exportify** 的 CSV（保留歌名、艺人、专辑、时长和 ISRC），以及 ListenBrainz 使用的 **JSPF**。
- 文件大小不限：大型资料库会分段读取，然后列出其中的歌单供你勾选。不完整的文件会被拒绝，绝不会只读一半。
- 导入后，*发送到服务*会把该列表变成新同步的来源。
- M3U、PLS 和文本文件通常每首歌只有一个名称。“艺人 - 歌名”会按原样读取；如果你的文件不是这样写的，请在*文件中的曲名*（⋮ 菜单）中选择，或编写自己的规则：写法和示例见[英文指南](export-playlist-csv#and-back-in)。

[入门指南](getting-started-zh) · [故障排除](troubleshooting-zh) · [全部指南](./)
