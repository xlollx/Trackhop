---
title: "免费把 TIDAL 歌单迁移到 Spotify"
description: "把 TIDAL 的歌单、喜欢的歌曲、收藏的专辑和关注的艺人免费迁移到 Spotify，没有歌曲数量限制，并可保持同步。开源，支持 Android、Windows、macOS、Linux 和 Docker。"
lang: zh
i18n: tidal-to-spotify
faq: transfer
---

# 把 TIDAL 歌单迁移到 Spotify

Trackhop 可以把你在 TIDAL 的歌单、喜欢的歌曲、收藏的专辑和关注的艺人带到 Spotify，之后还能**保持同步**。免费开源，无需 Trackhop 账号，也没有歌曲数量限制。

## 你需要准备

- 适用于 Android 8.0 或更高版本的 [Trackhop](https://github.com/xlollx/Trackhop/releases/latest)（也可从
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) 获取），或者 [Trackhop 桌面版](desktop) /
  [Docker 服务器](docker)。
- 你的 TIDAL 账号和一个 Spotify 账号。
  在 Android 应用中，免费的 Spotify 账号就够用：GitHub 和 F-Droid 版可直接使用，Google Play 和 AppGallery 版需加装免费的 [Trackhop Bridge](google-play-version-zh)。其他情况需要你自己的 Spotify 密钥，而 Spotify 只向 Premium 账号提供密钥。
- 一个免费的 TIDAL 开发者密钥：应用会打开对应页面并显示每一步。

## 操作步骤

1. **连接 TIDAL**（*账号 → 添加连接器 → TIDAL*）：应用会显示每一步。
2. **连接 Spotify**。
3. *同步 → 新建同步*：来源选择 *TIDAL* 和一个歌单，目标选择 *Spotify* 和*新建歌单*。喜欢的歌曲请在两边都选*喜欢的歌曲*；收藏的专辑和关注的艺人各有自己的同步。
4. 打开**预览**并运行。要查看 Spotify 没有的内容，请点同步卡片上的状态，例如 *未找到：3*；Desktop 和 Docker 是英文界面，请打开卡片上的 *Review* 链接。

**一次迁移多个歌单**：在 Android 应用中用*工具 → 批量转移歌单*。在 Desktop 和 Docker 上，请在 *Playlists* 中打开 TIDAL，勾选歌单，在 *Copy the ticked playlists to* 中选择 Spotify；如果希望之后继续同步，请勾选 *Keep them in sync (daily)*；然后点击 *Copy*：复制会立即开始，没有预览。

## 需要了解的事项

- 使用自己的 Spotify 密钥时，会按 TIDAL 提供的 ISRC（录音编码）搜索：只要 Spotify 有同一录音，就能准确找到。无密钥登录无法按这个编码搜索，因此以歌名、艺人和时长为准。
- 反方向：[从 Spotify 到 TIDAL](spotify-tidal-zh)。

[入门指南](getting-started-zh) · [故障排除](troubleshooting-zh) · [全部指南](./)

{% include related-transfers.html %}
