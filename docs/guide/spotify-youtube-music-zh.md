---
title: 将 Spotify 歌单同步到 YouTube Music
description: 将 Spotify 歌单复制到 YouTube Music 并自动保持同步，免费开源，在你的 Android 手机上运行。无需账号，无需服务器。
lang: zh
i18n: spotify-ytm
faq: transfer
---

# 将 Spotify 歌单同步到 YouTube Music

Trackhop 会将 Spotify 歌单（或你喜欢的歌曲）复制到 YouTube Music，然后**保持同步**：在 Spotify 中添加歌曲后，下次手动或按计划运行时，歌曲也会出现在 YouTube Music 中。它免费开源，直接在你的 Android 手机上运行：无需账号、无需订阅，也没有能看到你歌单的网站。

## 准备工作

- 在 Android 手机（8.0 或更高版本）上安装 [Trackhop](https://github.com/xlollx/Trackhop/releases/latest)，可从 F-Droid、Obtainium 或 GitHub 获取。没有手机？[Trackhop 桌面版](desktop)也支持 Windows、macOS 和 Linux。
- 你的 Spotify 和 YouTube Music 账号。
  在 Android 应用中，免费的 Spotify 账号就够用：GitHub 和 F-Droid 版可直接使用，Google Play 和 AppGallery 版需加装免费的 [Trackhop Bridge](google-play-version)。其他情况需要你自己的 Spotify 密钥，而 Spotify 只向 Premium 账号提供密钥。

## 操作步骤

1. **连接 Spotify。** *账号 → 添加连接器 → Spotify。* 快捷方式会带你在 Spotify 自己的页面登录，无需创建任何内容；官方方式使用以你本人名义申请的免费开发者密钥，应用会一步步引导你完成。
2. 用同样的方式**连接 YouTube Music**。快捷方式没有每日限额；官方方式（YouTube API，配合[你自己的免费 Google 密钥](youtube-google-key)）每天大约可添加 200 首歌曲，较大的歌单会在第二天自动继续。
3. **创建同步。** *同步 → 新建同步*：来源选择 *Spotify*，然后选择歌单（或*喜欢的歌曲*）；目标选择 *YouTube Music* 和 *新建歌单*。名称留空即可沿用 Spotify 的歌单名称。
4. **打开预览。** 在任何内容发生变动之前，你可以先查看将添加哪些歌曲。
5. **运行同步**，然后选择运行计划（每小时、每 6 小时、每天或每周），让两个歌单保持同步。

## 小贴士

- **同步删除**会在你从 Spotify 删除歌曲时，也从 YouTube Music 中删除对应歌曲。如果某次运行会删除歌单中的大部分歌曲，Trackhop 会先暂停并询问你。
- **保持来源的顺序**会在添加歌曲后，按 Spotify 中的顺序排列 YouTube Music 歌单。
- YouTube Music 的歌单**也会显示在 YouTube 应用中**。这是正常的：它们是同一个歌单，在 YouTube 应用中删除后，YouTube Music 中也会消失。Trackhop 创建的歌单只有你自己能看到。
- Trackhop 无法确定匹配结果的歌曲会进入**待确认**页面：选择其中一个建议结果或粘贴链接，应用会记住你的选择，供下次使用。
- 对于音乐视频、现场版和重制版，匹配器会对比标题、艺人和时长，并优先选择官方音频。
- 使用 Spotify 开发者密钥时，Spotify 只允许应用读取**你**创建或参与协作的歌单。对于其他人创建的歌单，请使用快捷方式，或者先将其中的歌曲复制到你自己的歌单中。

## 反向同步

同样的步骤也适用于从 YouTube Music 同步到 Spotify，或者同时双向同步：无论你在哪一端修改，**双向**同步都能让两个歌单保持一致。

[入门指南](getting-started) · [故障排查](troubleshooting) · [全部指南](./)

{% include related-transfers.html %}
