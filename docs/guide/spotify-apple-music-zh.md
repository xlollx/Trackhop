---
title: 将 Spotify 歌单转移到 Apple Music
description: 使用一款开源 Android 应用，免费将 Spotify 歌单和喜欢的歌曲转移到 Apple Music，并保持同步。无需 Trackhop 账号，不限歌曲数量，也不需要 Mac。
lang: zh
i18n: spotify-apple
faq: transfer
---

# 将 Spotify 歌单转移到 Apple Music

准备转用 Apple Music，还是打算两边都用？Trackhop 会把你的 Spotify 歌单和喜欢的歌曲复制到 Apple
Music，如果你愿意，之后还能**保持同步**。它可在 Android 手机上运行：免费、开源，无需 Trackhop
账号，也不限制歌曲数量。

## 你需要准备什么

- 适用于 Android 8.0 或更高版本的 [Trackhop](https://github.com/xlollx/Trackhop/releases/latest)（也可通过
  [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) 下载）。
- Apple Music 订阅和 Spotify 账号。
  在 Android 应用中，免费的 Spotify 账号就够用：GitHub 和 F-Droid 版可直接使用，Google Play 和 AppGallery 版需加装免费的 [Trackhop Bridge](google-play-version)。其他情况需要你自己的 Spotify 密钥，而 Spotify 只向 Premium 账号提供密钥。使用自己的密钥时，应用只能读取你创建或参与协作的歌单。

## 操作步骤

1. **连接 Spotify**（*账号 → 添加连接器 → Spotify*）。
2. **连接 Apple Music**：在应用内的 Apple 官方页面使用你的 Apple ID 登录。
3. **单个歌单：** *同步 → 新建同步*，来源选择 *Spotify* 和要转移的歌单（或 *喜欢的歌曲*），
   目标选择 *Apple Music* 和 *新建歌单*。**批量转移：** *工具 → 批量转移歌单*。
4. **查看预览**，运行同步，然后在**检查**中处理少数需要你确认的歌曲。

## 使用须知

- 如果 Apple Music 中有歌曲录音的 ISRC 编码，Trackhop 会先按该编码匹配，再按标题、艺人
  和时长匹配。不确定的匹配也可能会被添加；之后它会和未找到的歌曲一起列在检查中，并附有匹配建议。
- 使用 Apple ID 登录时，同步到 Apple Music 还会移除那些已从 Spotify
  歌单中删除的歌曲。使用开发者令牌时则无法做到：Apple 的 API 只允许应用向歌单添加歌曲，不允许移除
  歌曲，因此同步只会添加新歌曲；如果有歌曲已从 Spotify 歌单中移除，报告中会注明。
- 在电脑上，[Trackhop Desktop](desktop) 和 [Docker](docker) 可以[通过浏览器](desktop#sign-in-with-the-browser)登录 Apple Music（预览）。

[新手入门](getting-started) · [从 Apple Music 转移到 Spotify](apple-music-to-spotify) · [全部指南](./)

{% include related-transfers.html %}
