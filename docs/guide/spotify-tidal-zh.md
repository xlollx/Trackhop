---
title: "免费把 Spotify 歌单迁移到 TIDAL"
description: "把 Spotify 的歌单、喜欢的歌曲、专辑和艺人免费迁移到 TIDAL，没有歌曲数量限制，并可保持同步。支持 Android、电脑和 Docker，开源，无需 Trackhop 账号。"
lang: zh
i18n: spotify-tidal
faq: transfer
questions:
  - q: "不买付费方案，能把 Spotify 资料库迁移到 TIDAL 吗？"
    a: "用 Trackhop 可以：没有付费方案，也没有歌曲数量限制。你需要两个服务的账号，以及一个免费的 TIDAL 开发者密钥，应用会帮你创建。"
  - q: "Spotify 里喜欢的歌曲会变成 TIDAL 里喜欢的歌曲吗？"
    a: "会，前提是来源和目标都选“喜欢的歌曲”：它们会进入 My Collection › Tracks，而不是普通歌单。已保存的专辑和关注的艺人在收藏中也有各自的位置。在 Android 应用中，“批量转移歌单”会自动选择这些目标；但如果它们已经有到 TIDAL 的同步，则沿用那个同步原来的目标。"
  - q: "免费的 Spotify 账号可以用吗？"
    a: "在 Android 应用中可以：GitHub 和 F-Droid 版可直接使用，Google Play 和 AppGallery 版需加装免费的 Trackhop Bridge 应用。Desktop 和 Docker 需要你自己的 Spotify 开发者密钥，而 Spotify 只向 Premium 账号提供。"
---

# 把 Spotify 的歌单和喜欢的歌曲迁移到 TIDAL

Trackhop 会把你在 Spotify 的**歌单、喜欢的歌曲、收藏的专辑和关注的艺人**复制到 TIDAL，没有歌曲数量限制。你可以只复制一次，也可以按计划持续运行：只要两个服务都在用，你在 Spotify 添加的歌就会陆续出现在 TIDAL。免费开源，无需 Trackhop 账号。

## 你需要准备什么

- 适合你的 Trackhop 版本（见下表）。
- 一个 TIDAL 账号和一个**免费的 TIDAL 开发者密钥**。应用会打开对应页面并显示每一步，你只需复制回一个代码。
- 一个 Spotify 账号。

| 版本 | Spotify | TIDAL |
|---|---|---|
| Android，来自 [GitHub](https://github.com/xlollx/Trackhop/releases/latest) 或 [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | 在 Spotify 页面登录：无需密钥，免费账号也可以 | 你自己的免费密钥 |
| Android，来自 Google Play 或 AppGallery | 加装免费的 [Trackhop Bridge](google-play-version-zh)：在 Spotify 页面登录，无需密钥。不加装：用 Premium 账号创建的自己的 Spotify 密钥 | 你自己的免费密钥 |
| [Desktop](desktop)（Windows、macOS、Linux）和 [Docker](docker) | 用 Premium 账号创建的自己的 Spotify 密钥 | 你自己的免费密钥 |

使用自己的密钥时，Spotify 只向 Trackhop 显示你创建或参与协作的歌单。其他歌单请先把歌曲复制到自己的歌单里。

无密钥登录走的是 Spotify 的网页播放器，而不是官方接口：Spotify 更改播放器后可能失效。所有版本都通过官方接口连接 TIDAL。

## 一次迁移全部内容

1. **连接 Spotify**：*账号 → 添加连接器 → Spotify*。
2. **连接 TIDAL**，按步骤创建密钥。请勾选应用列出的所有权限（scopes）：新密钥默认关闭这些权限，没有它们，TIDAL 会拒绝访问歌单或收藏。
3. 打开*工具 → 批量转移歌单*，一边选 Spotify，另一边选 TIDAL。勾选想要的歌单，以及列表顶部的*喜欢的歌曲*、*已保存的专辑*和*关注的艺人*。
4. 开始。歌单会逐个复制，每个都进入 TIDAL 上同名的新歌单。喜欢的歌曲、专辑和艺人会进入 TIDAL 收藏中各自的位置。已经在向 TIDAL 同步的内容会再次使用原来的同步，设置和目标都不变：如果喜欢的歌曲原本同步到一个普通歌单，它们仍会进入那个歌单。
5. 打开**检查**页面（点同步卡片上的状态，例如 *未找到：3*；在 Desktop 和 Docker 上点 *Review* 链接）。TIDAL 没有的歌，或 Trackhop 不确定的歌，都在那里并附有建议。你的选择会被记住。

*批量转移歌单*在 Android 应用中。在 Desktop 和 Docker 上，请在 *Playlists* 中打开 Spotify，勾选歌单，在 *Copy the ticked playlists to* 中选择 TIDAL；如果希望之后继续同步，请勾选 *Keep them in sync (daily)*；然后点击 *Copy*：复制会立即开始，没有预览。在那里，喜欢的歌曲、专辑和艺人需要各自建一个同步：*New sync* 默认选的是新歌单，所以请在两边都选同一项（*Liked songs*、*Saved albums* 或 *Followed artists*）。只迁移一个歌单时也请新建同步：*新建同步*（在 Desktop 和 Docker 上是 *New sync*），来源选 Spotify，目标选 TIDAL 和一个新歌单。**预览**会在写入任何内容之前显示将要添加的歌曲。

## 让 Spotify 和 TIDAL 保持一致

每次迁移都会留在同步列表中，你可以再次运行，也可以设定计划：每小时、每 6 小时、每天或每周。

- 默认**只添加新歌**：你在 Spotify 添加的歌会添加到 TIDAL。
- **同步删除**还会从 TIDAL 移除 Spotify 中已经没有的歌。如果一次要移除很多，会先等你确认，除非开启了*源歌单会自动更新*，这是为 daylist 或 Blend 准备的选项。
- **双向**让两个歌单保持相同，无论你在哪边更改（[工作原理](two-way-sync)，英文）。

决定只用一个服务后，删除该同步即可。两边的歌单都会保持原样。

## 歌曲如何匹配

每个录音都有一个编码，即 **ISRC**，TIDAL 可以按它搜索。使用自己的密钥时，Spotify 会给出该编码，只要 TIDAL 有同一录音就能找到。无密钥登录得不到编码，因此 Trackhop 会在 Deezer 的公开目录中查找：无需账号，也可以在设置中关闭。没有编码时，以歌名、艺人和时长为准。不确定的匹配可能会被添加，之后会列在检查中。

## 如果只需要一次少量复制

TIDAL 有自己的页面 `tidal.com/transfer-music`，与 TuneMyMusic 合作运营。我们在 2026 年 12 月查看时，500 首以内免费。如果只有几个短歌单，这比创建密钥更省事。资料库较大，或两个服务需要一直保持一致时，Trackhop 更合适。

[从 TIDAL 到 Spotify](tidal-spotify-zh) · [迁移喜欢的歌曲](transfer-liked-songs-zh) · [入门指南](getting-started-zh) · [故障排除](troubleshooting-zh) · [全部指南](./)

{% include related-transfers.html %}
