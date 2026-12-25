---
title: "免费把 Amazon Music 歌单迁移到 Spotify"
description: "把 Amazon Music 歌单迁移到 Spotify，或反向迁移，免费且没有限制，并用开源的 Android 应用保持同步。无需 Trackhop 账号，也没有歌曲数量上限。"
lang: zh
i18n: amazon-music-to-spotify
faq: transfer
---

# 把 Amazon Music 歌单迁移到 Spotify

Amazon Music 没有提供让其他应用读取歌单的公开方式，所以大多数迁移服务要么不支持，要么收费。Trackhop 在 Amazon 自己的页面上登录 Amazon Music，把歌单复制到 Spotify，或反方向复制，并可**保持同步**。免费开源，在 Android 上运行。

## 你需要准备什么

- Android 8.0 或更高版本，以及从 [GitHub](https://github.com/xlollx/Trackhop/releases/latest) 或 [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) 安装的 Trackhop。Google Play 版和 AppGallery 版还需要免费的 [Trackhop Bridge](google-play-version-zh) 应用。
- 你的 Amazon Music 账号（Prime 或 Unlimited）和 Spotify 账号。

## 操作步骤

1. **连接 Amazon Music**（*账号 → 添加连接器 → Amazon Music*），在 Amazon 的页面上登录。
2. **连接 Spotify**。
3. *同步 → 新建同步*：来源选择 *Amazon Music* 和歌单，目标选择 *Spotify* 和*新建歌单*（也可以反过来）。一次迁移多个歌单：*工具 → 批量转移歌单*。
4. 查看**预览**并运行，然后在**检查**页面（点同步卡片上的状态，例如 *未找到：3*）中处理需要你选择的歌曲。

## 需要了解的事项

- Trackhop 通过 Amazon Music 网页播放器的接口工作，而不是官方接口：目前可用，Amazon 更改播放器后可能需要更新。
- 只能在手机上使用：[Trackhop Desktop](desktop) 和 [Docker](docker) 不能登录 Amazon Music。
- Amazon Music 不提供 ISRC（录音编码），因此主要按歌名、艺人和时长匹配。不确定的匹配可能会被添加，之后会列在检查中。
- 迁往 Amazon Music 时，喜欢的歌曲、收藏的专辑和关注的艺人也可以带过去：参见[从 Spotify 到 Amazon Music](spotify-amazon-music-zh)。

[入门指南](getting-started-zh) · [故障排除](troubleshooting-zh) · [全部指南](./)

{% include related-transfers.html %}
