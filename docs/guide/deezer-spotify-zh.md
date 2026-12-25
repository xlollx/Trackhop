---
title: 将 Deezer 歌单转移到 Spotify
description: 免费将 Deezer 歌单和收藏的歌曲转移到 Spotify，并保持同步。开源，支持 Android、Windows、macOS、Linux 和 Docker。
lang: zh
i18n: deezer-spotify
faq: transfer
---

# 将 Deezer 歌单转移到 Spotify

Trackhop 可以将你的 Deezer 歌单和收藏的歌曲复制到 Spotify，还能**让两边保持同步**。
免费开源，无需 Trackhop 账号，歌曲数量不限。

## 你需要准备

- 适用于 Android 8.0 或更高版本的 [Trackhop](https://github.com/xlollx/Trackhop/releases/latest)（也可从
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) 获取），或者 [Trackhop 桌面版](desktop) /
  [Docker 服务器](docker)。
- 你的 Deezer 账号和一个 Spotify 账号。
  在 Android 应用中，免费的 Spotify 账号就够用：GitHub 和 F-Droid 版可直接使用，Google Play 和 AppGallery 版需加装免费的 [Trackhop Bridge](google-play-version)。其他情况需要你自己的 Spotify 密钥，而 Spotify 只向 Premium 账号提供密钥。

## 操作步骤

1. **连接 Deezer**（*账号 → 添加连接器 → Deezer*），然后在 Deezer 的页面上登录。Trackhop 没有自己的 Deezer 应用，因此新用户无法使用 Deezer 官方登录方式（应用内的*为什么没有 Deezer？*对此有说明）；这里使用的登录方式已内置于 GitHub、F-Droid、桌面版和 Docker 版本中。
2. **连接 Spotify**。
3. *同步 → 新建同步*：来源选择 *Deezer* 和一个歌单，目标选择 *Spotify* 和*新建歌单*。喜欢的歌曲请在两边都选*喜欢的歌曲*。收藏的专辑和关注的艺人只能通过 Deezer 官方 API（见下文）迁移，用这种登录方式不行。
4. 打开**预览**并运行。要查看 Spotify 没有的内容，请点同步卡片上的状态，例如 *未找到：3*；Desktop 和 Docker 是英文界面，请打开卡片上的 *Review* 链接。

**一次迁移多个歌单**：在 Android 应用中用*工具 → 批量转移歌单*。在 Desktop 和 Docker 上，请在 *Playlists* 中打开 Deezer，勾选歌单，在 *Copy the ticked playlists to* 中选择 Spotify；如果希望之后继续同步，请勾选 *Keep them in sync (daily)*；然后点击 *Copy*：复制会立即开始，没有预览。

## 需要了解的事项

- 如果你使用 Deezer Family 套餐，请选择包含所需歌单的个人资料（登录后应用会询问；之后可通过
  *账号 → ⋮ → Deezer 个人资料*更改）。
- 通过 Deezer 官方 API 同步时（仅限已经拥有应用 ID 的用户：Trackhop 没有自己的应用 ID，Deezer 也不再发放新的），
  歌单中的歌曲不附带 ISRC 码，因此 Trackhop 会根据标题、艺人、专辑和时长进行匹配；快捷登录方式也能读取 ISRC。
  不确定的匹配也可能会被添加；之后它会列在检查中，请查看。
- 仅凭公开 Deezer 歌单的链接即可同步，无需登录 Deezer。
- 同样的方法也适用于转移到 YouTube Music、Apple Music、TIDAL、Amazon Music、Navidrome、Jellyfin 和
  Plex。

[入门指南](getting-started) · [故障排除](troubleshooting) · [全部指南页面](./)

{% include related-transfers.html %}
