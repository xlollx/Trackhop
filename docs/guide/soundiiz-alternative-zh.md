---
title: 免费开源的 Soundiiz 替代方案
description: "免费开源、不限歌曲数量的 Soundiiz 替代方案。Trackhop 可在 Spotify、Apple Music 和 YouTube Music 之间转移歌单，并让它们保持同步。"
lang: zh
i18n: soundiiz
---

# 免费开源的 Soundiiz 替代方案

[Soundiiz](https://soundiiz.com) 是一项在线服务，可在不同音乐服务之间转移歌单。Trackhop 同样能完成转移，还专注于转移之后的需求：**让歌单长期保持一致**，按计划自动执行，无需账号、无需订阅，歌曲和歌单数量均不受限制。它运行在你自己的手机或电脑上，因此你的音乐账号绝不会交给第三方。

## 对比一览

| | Trackhop | Soundiiz |
|---|---|---|
| 价格 | 免费，包含所有功能 | 免费版有限制；付费版功能更多 |
| 转移歌单 | 可一次全部转移，也可逐个转移，不限歌曲数量 | 免费版：每次只能转移一个歌单，可选择的歌曲数量有上限；批量转移需付费 |
| 保持歌单同步 | 每次按计划同步（每小时至每周）时，都会添加新歌曲，也可按需移除歌曲 | 免费版支持 1 个同步任务；付费版支持更多 |
| 账号 | 无需账号 | 需要 Soundiiz 账号 |
| 运行位置 | 在你的 Android 手机、电脑（[Windows、macOS、Linux](desktop)）或自己的服务器（[Docker](docker)）上 | 浏览器，或其 iPhone 和 Android 应用 |
| 谁保存你的音乐登录信息 | 仅你的设备，加密保存 | 你授权该服务访问每个音乐账号 |
| 你自己的音乐服务器 | Navidrome 和其他 Subsonic 服务器、Jellyfin、Plex | 同样在列表中：Navidrome 和其他 Subsonic 服务器、Jellyfin、Emby、Plex |
| 源代码 | 开源（AGPL-3.0） | 其页面未提及 |

{% include rival-facts.html of="soundiiz" %}

## 什么时候 Soundiiz 更适合

- **直接在浏览器中一次性转移**，无需安装任何软件。
- 需要连接 Trackhop 不支持的服务，例如 Beatport 或 Pandora。

## 什么时候 Trackhop 更适合

- 你会**长期使用两个服务**（在家用 Spotify，在车上用 YouTube Music，用 Navidrome 服务器存放自己的文件），希望各处都有相同的歌单，并自动保持更新。
- 你有**大型歌单**，或歌单数量很多，不想分批转移。
- 你宁愿**不把音乐账号交给在线服务**。
- 你想按计划把歌单**备份**为文件。

## 改用 Trackhop

1. 在 Android 上安装 [Trackhop](getting-started)，或在电脑上安装 [Trackhop Desktop](desktop)。
2. 在 **账号** 中连接这两个服务。
3. **同步 → 新建同步**：选择来源歌单和目标，然后选择运行频率。若要一次转移整个媒体库：**工具 → 批量转移歌单**。 此功能在 Android 应用中；在 Desktop 和
   Docker 上，请在 **歌单** 中打开服务，勾选歌单，选择要复制到的服务，然后点击 **复制**。 喜欢的歌曲、专辑和艺人需要分别新建同步，前提是两个服务都支持（Apple
   Music 不支持转入艺人）。
4. 对于目标服务中没有的少数歌曲，请查看 **检查**：Trackhop 会推荐替代歌曲。已添加但不确定的匹配也会列在那里，请一并查看。

分步指南：[从 Spotify 到 YouTube Music](spotify-to-youtube-music) ·
[从 Apple Music 到 Spotify](apple-music-to-spotify) · [从 Spotify 到 TIDAL](spotify-to-tidal) ·
[从 Spotify 到 Navidrome、Jellyfin 或 Plex](spotify-to-navidrome-jellyfin)。

## 常见问题

**Trackhop 真的免费吗？** 是的：它是采用 AGPL-3.0 许可证的自由软件，没有付费方案，也没有任何需要付费解锁的功能。所有版本都不显示广告。

**可以在 iPhone 上使用吗？** {% include iphone-app.html no="没有 iPhone 版应用。" %}在电脑上，[Trackhop Desktop](desktop) 的功能与手机应用相同；在家庭服务器上，[Docker](docker) 可全天候运行同步，其页面还可以添加到 iPhone 的主屏幕。
在 Desktop 和 Docker 上，连接 Spotify 需要你自己的密钥，而 Spotify 只向 Premium 账号提供密钥。
在那里，Apple Music 和 Amazon Music 是[通过浏览器](desktop#sign-in-with-the-browser)提供的预览功能；在 Linux 和 Docker 上，只有接受一份提示后才能使用 Amazon Music。

{% include iphone-alpha.html %}

**我还能继续使用 Soundiiz 吗？** 当然可以：Trackhop 直接处理歌单本身，无论这些歌单是用什么方式转移过来的。

[所有指南页面](./) · [TuneMyMusic 替代方案](tunemymusic-alternative)
