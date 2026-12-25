---
title: "从 Spotify 到 Amazon Music，连同喜欢的歌曲"
description: "把 Spotify 的歌单、喜欢的歌曲、收藏的专辑和关注的艺人免费迁移到 Amazon Music，没有数量限制，并可保持同步。开源的 Android 应用，无需 Trackhop 账号。"
lang: zh
i18n: spotify-amazon
faq: transfer
questions:
  - q: "Spotify 里喜欢的歌曲能进入 Amazon Music 的喜欢的歌曲吗？"
    a: "可以，从 Trackhop 2.4.6 开始。来源选择 Spotify 的喜欢的歌曲，目标选择 Amazon Music 中带爱心的歌单。歌曲是逐首标记的，所以长列表需要一些时间。"
  - q: "收藏的专辑和关注的艺人也能迁移到 Amazon Music 吗？"
    a: "可以。它们各有自己的同步：已保存的专辑到已保存的专辑，关注的艺人到关注的艺人。Amazon Music 没有的内容会在运行后列出。"
  - q: "Google Play 版 Trackhop 或电脑上可以用吗？"
    a: "Google Play 或 AppGallery 版 Trackhop 本身不支持 Amazon Music：需要单独的 Trackhop Bridge 应用，专辑和艺人需 1.11.0 或更高版本，喜欢的歌曲需 1.15.6 或更高版本。Desktop 和 Docker 无法登录 Amazon Music。"
---

# 从 Spotify 到 Amazon Music：歌单、喜欢的歌曲、专辑和艺人

Trackhop 可以把你的 Spotify 歌单复制到 Amazon Music；从 2.4.6 版起，还能把**喜欢的歌曲**放进 Amazon Music 的喜欢的歌曲，而不只是放进一个歌单。**收藏的专辑**和**关注的艺人**也可以迁移。免费开源，没有歌曲数量限制，还能让两边保持同步。

## 开始之前

Amazon 没有为这类应用提供开放接口。Trackhop 在 Amazon 自己的页面上登录，然后使用其**网页播放器的接口**。这不是官方接口：目前可用，但 Amazon 更改播放器后可能停止工作。应用会在首次登录前说明这一点。

| 版本 | Amazon Music |
|---|---|
| Android，来自 [GitHub](https://github.com/xlollx/Trackhop/releases/latest) 或 [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | 内置。喜欢的歌曲从 2.4.6 起支持；F-Droid 发布新版本较晚，请先查看它提供的是哪个版本 |
| Android，来自 Google Play 或 AppGallery | 应用本身不支持：需要单独的 [Trackhop Bridge](google-play-version-zh)，专辑和艺人需 1.11.0 或更高版本，喜欢的歌曲需 1.15.6 或更高版本 |
| Desktop 和 Docker | 不可用 |

你还需要 Spotify 账号和 Amazon Music 账号（Prime 或 Unlimited）。Amazon 在欧洲有少数账号仍使用旧版播放器：这些账号无法使用收藏的专辑和关注的艺人。

## 复制歌单

1. 先**连接 Spotify**，再**连接 Amazon Music**：*账号 → 添加连接器*。对于 Amazon，请选择你的账号所属的商店，并在 Amazon 的页面上登录。
2. *工具 → 批量转移歌单*：一边选 Spotify，另一边选 Amazon Music。勾选歌单，需要的话也勾选*已保存的专辑*和*关注的艺人*。
3. 开始，然后打开**检查**页面（点同步卡片上的状态，例如 *未找到：3*）：Amazon Music 没有的内容，或 Trackhop 不确定的内容，都在那里并附有建议。

## 复制喜欢的歌曲

喜欢的歌曲有自己的同步：

1. *同步 → 新建同步*，来源选择 *Spotify* 和*喜欢的歌曲*。
2. 目标选择 *Amazon Music* 和列表顶部**带爱心的**歌单。它的名称使用你账号的语言。
3. 查看**预览**，然后运行。

Amazon 逐首接受喜欢标记，每首约半秒：一千首歌在后台大约需要八分钟。如果 Amazon 要求放慢速度，Trackhop 会在那里停下，下次运行再继续剩下的部分。如果你更想要普通歌单，请把目标选为*新建歌单*。

## 保持同步

给这些同步中的任意一个设定计划（每小时、每 6 小时、每天或每周），你在 Spotify 添加的内容就会自动到达 Amazon Music。

- **同步删除**也会跟随你在 Spotify 删除的内容。对喜欢的歌曲要小心：凡是你在 Spotify 没有标记喜欢的歌曲，Amazon Music 上的喜欢标记会**全部**取消。如果你在那边已经有喜欢的歌曲，请保持关闭。
- 歌曲按歌名、艺人和时长匹配。不确定的匹配可能会被添加，之后会列在检查中；你的选择会被记住。

## 反方向

这里的一切也适用于从 Amazon Music 到 Spotify：参见[从 Amazon Music 到 Spotify](amazon-music-spotify-zh)。

[迁移喜欢的歌曲](transfer-liked-songs-zh) · [入门指南](getting-started-zh) · [故障排除](troubleshooting-zh) · [全部指南](./)

{% include related-transfers.html %}
