---
title: 免费开源的 TuneMyMusic 替代方案
description: "免费开源，不限曲目数量：Trackhop 可在 Spotify、Apple Music 和 YouTube Music 之间转移歌单，并自动保持同步。"
lang: zh
i18n: tunemymusic
---

# 免费开源的 TuneMyMusic 替代方案

[TuneMyMusic](https://www.tunemymusic.com) 是一项在线服务，可将歌单从一个音乐服务转移到另一个。
Trackhop 同样能完成这种转移，还能在此之后按计划**让歌单保持同步**；完全免费，无需账号，也不限曲目数量。
它运行在你自己的手机或电脑上，因此你的音乐账号始终由你掌握。

## 对比一览

| | Trackhop | TuneMyMusic |
|---|---|---|
| 价格 | 免费，包含全部功能 | 可免费试用，免费版有曲目数量限制；Premium 可无限量转移 |
| 歌单保持同步 | 按计划同步（每小时到每周），包括新增内容，还可根据需要同步移除内容 | Premium 提供自动同步 |
| 账号 | 无需账号 | 通过其网站连接你的音乐服务 |
| 运行位置 | 你的 Android 手机、电脑（[Windows、macOS、Linux](desktop)）或自己的服务器（[Docker](docker)） | 浏览器 |
| 谁保存你的音乐账号登录信息 | 仅你的设备，且经过加密 | 你授权该服务访问每个音乐账号 |
| 自己的音乐服务器 | Navidrome 和其他 Subsonic 服务器、Jellyfin、Plex | 不在其列出的支持服务中 |
| 源代码 | 开放（AGPL-3.0） | 其页面未提及 |

{% include rival-facts.html of="tunemymusic" %}

## 什么时候 TuneMyMusic 更合适

- 想**通过浏览器快速转移**，且不想安装任何软件。
- 需要使用 Trackhop 不支持的服务，例如 KKBOX 或 Pandora。

## 什么时候 Trackhop 更合适

- 你**更换了服务，但仍保留旧服务**，或同时使用两个服务，希望两个服务上的歌单保持一致并自动更新。
- 你有**大型歌单**或整个音乐库需要转移，不想受数量限制，也无需订阅。
- 你不愿**把音乐账号交给在线服务**。
- 你想使用 **Navidrome、Jellyfin 或 Plex**：让自己的音乐与流媒体服务中的音乐出现在相同的歌单里。

## 迁移到 Trackhop

1. 在 Android 上安装 [Trackhop](getting-started)，或在电脑上安装 [Trackhop Desktop](desktop)。
2. 在 **账号** 中连接这两个服务。
3. **同步 → 新建同步**：选择来源歌单和目标，然后设置运行频率。如需一次处理多个歌单：**工具 → 批量转移歌单**。 此功能在 Android 应用中；在 Desktop 和
   Docker 上，请在 **歌单** 中打开服务，勾选歌单，选择要复制到的服务，然后点击 **复制**。
4. 对于目标服务中找不到的少数歌曲，请查看**复查**结果：Trackhop 会推荐替代曲目。已添加但不确定的匹配也会列在那里，请一并查看。

分步指南：[Spotify 到 YouTube Music](spotify-to-youtube-music) ·
[Apple Music 到 Spotify](apple-music-to-spotify) · [Spotify 到 TIDAL](spotify-to-tidal) ·
[Spotify 到 Navidrome、Jellyfin 或 Plex](spotify-to-navidrome-jellyfin)。

## 常见问题

**Trackhop 真的免费吗？** 是的：它是采用 AGPL-3.0 许可证的自由软件，没有付费套餐，也不限曲目数量。所有版本均无广告。

**它能在 iPhone 上使用吗？** {% include iphone-app.html no="没有 iPhone 应用。" %}在电脑上，[Trackhop Desktop](desktop) 的功能与手机应用相同；在家庭服务器上，[Docker](docker) 可让同步任务全天候运行，还可以把它的页面添加到 iPhone 主屏幕。
在 Desktop 和 Docker 上，连接 Spotify 需要你自己的密钥，而 Spotify 只向 Premium 账号提供密钥。
在那里，Apple Music 和 Amazon Music 是[通过浏览器](desktop#sign-in-with-the-browser)提供的预览功能；在 Linux 和 Docker 上，只有接受一份提示后才能使用 Amazon Music。

{% include iphone-alpha.html %}

**它也能转移喜欢的歌曲和专辑吗？** 除了歌单，喜欢的歌曲、已保存的专辑和关注的艺人也都可以作为同步来源。

[全部指南](./) · [Soundiiz 替代方案](soundiiz-alternative)
