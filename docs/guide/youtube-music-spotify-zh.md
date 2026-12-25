---
title: 将 YouTube Music 歌单转移到 Spotify
description: 免费将 YouTube Music 歌单和喜欢的歌曲复制到 Spotify，并保持同步。开源，支持 Android、Windows、macOS、Linux 和 Docker，无需 Trackhop 账号。
lang: zh
i18n: ytm-spotify
faq: transfer
---

# 将 YouTube Music 歌单转移到 Spotify

Trackhop 可以将你的 YouTube Music 歌单和喜欢的歌曲转移到 Spotify，之后还能通过手动或定时同步让两边
**保持一致**。免费开源，无需 Trackhop 账号：一切都在你的手机或电脑上完成。

## 你需要准备

- 适用于 Android 8.0 或更高版本的 [Trackhop](https://github.com/xlollx/Trackhop/releases/latest)（也可从
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) 下载），或适用于 Windows、macOS 和 Linux 的
  [Trackhop Desktop](desktop)，或 [Docker 服务器](docker)。
- 你的 Google 账号（用于 YouTube Music）和 Spotify 账号。
  在 Android 应用中，免费的 Spotify 账号就够用：GitHub 和 F-Droid 版可直接使用，Google Play 和 AppGallery 版需加装免费的 [Trackhop Bridge](google-play-version)。其他情况需要你自己的 Spotify 密钥，而 Spotify 只向 Premium 账号提供密钥。

## 操作步骤

1. **连接 YouTube Music**（*账号 → 添加连接器 → YouTube Music*）：在 Google 的页面上登录。
2. **连接 Spotify**。
3. **单个歌单：** *同步 → 新建同步*，来源选择 *YouTube Music* 和相应歌单（或 *喜欢的歌曲*），
   目标选择 *Spotify* 和 *新建歌单*。**一次转移多个歌单：** *工具 → 批量转移歌单*。
   此功能在 Android 应用中；在 Desktop 和 Docker 上，请在 *Playlists* 中打开服务，勾选歌单，在 *Copy the ticked playlists to* 中选择 Spotify；如果希望之后继续同步，请勾选 *Keep them in sync (daily)*；然后点击 *Copy*：复制会立即开始，没有预览。
   喜欢的歌曲、专辑和艺人需要分别新建同步。使用自己的 Google 密钥时，Trackhop 只能读取歌单和喜欢的歌曲。
   *批量转移歌单* 会再次使用歌单在这两个服务之间已有的同步；*新建同步* 则会再建一个。
4. 完成**预览**并运行，再在**检查**中查看 Spotify 上找不到的歌曲。

## 需要了解的事项

- YouTube Music 中既有歌曲也有视频：Trackhop 会把视频标题按“艺人 - 标题”的格式读取，以便在 Spotify 上
  查找对应歌曲。如果 Spotify 上只有某首歌的其他版本，Trackhop 可能会添加该版本。
  同步后，不确定的匹配会列在**检查**中。但并非所有其他版本都会列在那里，例如重制版：
  如果你在意版本，请同时查看歌单。
- 随着 YouTube Music 歌单不断增加歌曲，定时同步会让 Spotify 保持最新；开启**同步删除**后，删除操作也会同步过去。
- 反过来也行：[从 Spotify 转移到 YouTube Music](spotify-to-youtube-music)。

[使用入门](getting-started) · [故障排除](troubleshooting) · [全部指南](./)

{% include related-transfers.html %}
