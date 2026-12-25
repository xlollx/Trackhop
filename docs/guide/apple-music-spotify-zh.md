---
title: 将 Apple Music 歌单转移到 Spotify
description: 使用免费的开源 Android 应用，将 Apple Music 歌单和媒体库转移到 Spotify，也可让转移后的内容保持同步。无需 Mac 或 iPhone。
lang: zh
i18n: apple-spotify
faq: transfer
---

# 将 Apple Music 歌单转移到 Spotify

准备离开 Apple Music，还是想两个服务一起用？Trackhop 可以把你的 Apple Music 歌单转移到 Spotify，如果你愿意，之后还能
**让两者保持同步**。它直接在 Android 手机上运行：不需要 Mac、iPhone，也不需要付费转移服务。在电脑上，Trackhop Desktop 和 Docker 可以[通过浏览器](desktop#sign-in-with-the-browser)登录 Apple Music（预览）。

## 你需要准备

- 在 Android 8.0 或更高版本上安装 [Trackhop](https://github.com/xlollx/Trackhop/releases/latest)。
- 有效的 Apple Music 订阅，以及一个 Spotify 账号。
  在 Android 应用中，免费的 Spotify 账号就够用：GitHub 和 F-Droid 版可直接使用，Google Play 和 AppGallery 版需加装免费的 [Trackhop Bridge](google-play-version)。其他情况需要你自己的 Spotify 密钥，而 Spotify 只向 Premium 账号提供密钥。

## 操作步骤

1. **连接 Apple Music。** *账号 → 添加连接器 → Apple Music。* 快捷方式会带你在 Apple 官方页面使用 Apple ID
   登录，无需其他设置。
2. **连接 Spotify**，可以使用快捷方式，也可以使用自己免费创建的开发者密钥。
3. **单个歌单：** *同步 → 新建同步*，来源选择 *Apple Music* 和要转移的歌单，目标选择 *Spotify* 和
   *新建歌单*。**批量转移：** *工具 → 批量转移歌单* 可一次性转移你选中的所有歌单。
4. **查看预览**，运行同步，再到**检查**中处理少数需要确认匹配的歌曲。

## 补充说明

- 匹配时，如果两个服务都有录音的 ISRC 编码，就会使用它，因此大多数歌曲都能精确匹配；其余歌曲则按标题、艺人和时长匹配。
- 你的**媒体库**（添加到 Apple Music、但未加入歌单的歌曲）也可以作为来源，已保存的专辑同样如此。
- 只要让同步任务按计划运行，你在 Apple Music 中新添加的歌曲就会自动同步到 Spotify。

## 其他转移方向

从 Spotify 转移到 Apple Music 的操作也一样，使用 YouTube Music、TIDAL、Deezer、Amazon Music 或你自己的
Navidrome、Jellyfin、Plex 服务器时同样如此：任何来源都可以转移到任何目标。

[入门指南](getting-started) · [故障排除](troubleshooting) · [全部指南](./)

{% include related-transfers.html %}
