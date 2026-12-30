---
title: "故障排除：Spotify、Apple Music 和同步错误"
description: "按服务说明如何解决 Trackhop 日志中显示的错误：Spotify、Apple Music、Amazon Music、YouTube Music、个人服务器，以及不运行的计划同步。"
lang: zh
i18n: troubleshooting
---

# 故障排除

应用中显示的每个错误也会记录在*设置 → 高级 → 日志*里。如果这里没有你遇到的问题，请看[报告问题](reporting-a-problem-zh)。

## Spotify

**使用自己的密钥时提示“Spotify 拒绝了请求（Forbidden）”。** 自 2026 年 2 月起，处于 Spotify *Development Mode* 的应用只能读取所连接账号创建或参与协作的歌单：不能读取别人的歌单，也不能读取 Spotify 自己制作的歌单（Discover Weekly、Release Radar、编辑歌单）。你自己的歌单和喜欢的歌曲不受影响。这类应用也只为 developer.spotify.com 上该应用 *User Management* 中列出的账号服务。要使用别人的歌单，请在 Spotify 中把歌曲复制到自己的歌单再同步，或者使用快捷方式（*Spotify (web)*），它能读取你的账号能打开的任何歌单。

**“Spotify did not hand out a token”。** 网页会话需要重新登录：*账号 → Spotify (web) → 断开连接*，然后重新连接。

## Apple Music

**“资料库需要有效的 Apple Music 订阅”。** Apple 只允许订阅用户读取和修改资料库。没有订阅时，Apple Music 既不能作为来源，也不能作为目标。

**歌曲没有从 Apple Music 中移除。** 使用开发者令牌时，Trackhop 通过 Apple 的 API 工作，而该 API 无法从歌单中移除歌曲：即使开启了同步删除，对 Apple Music 也只会添加，报告里会说明这一点。改用 Apple ID 登录来连接 Apple Music，就可以移除了。

## Amazon Music

**“The Amazon session has expired”或“served the player to a signed-out visitor”。** Amazon 的会话已过期：*账号 → Amazon Music → 断开连接*，然后重新连接。如果登录页面没有自动关闭，请点*完成*。

**“Amazon Music updated its web player (… is no longer known)”。** Amazon 更改了播放器，连接器需要更新。请查看 [Amazon Music capture](amazon-music-capture)（英文）并告诉我们。

**无法在 Trackhop 中把 Amazon 歌单设为公开或私密。** 请在 Amazon Music 中更改。重命名是可以的：使用 GitHub 或 F-Droid 版应用，或 Trackhop Bridge 1.11.0 及以上版本。

## YouTube Music

**首次同步大歌单时长时间暂停。** 搜索次数多了以后，Google 会放慢来自该地址的请求；应用会按要求等待，然后继续。一千首歌的首次同步可能需要一两个小时；之后只搜索新增的歌曲。

**官方方式：“Access blocked: Trackhop has not completed the Google verification process”。** 使用自己的 Google 密钥时，你的 Gmail 必须在该密钥的**测试用户**列表中（Google Auth Platform › Audience › Test users），并且必须用这个账号登录。这个错误以及其他所有 Google 错误（redirect_uri_mismatch、invalid_client、每周被登出等）的解决方法见[用自己的 Google 密钥连接 YouTube Music](youtube-google-key)（英文）。

**官方方式：“quota exceeded”。** YouTube Data API 每个密钥每天大约允许 100 次搜索。大歌单请使用快捷方式。

## 个人服务器 {#personal-servers}

**Ampache：“Ampache 拒绝了该密码”。** Trackhop 通过 Ampache 的 Subsonic API，以 *Subsonic / Navidrome* 的方式连接。Ampache 用单独的 **Subsonic 密码**验证这类登录，而不是你在其网页上使用的密码。请在 Ampache 中打开*偏好设置 → 账户*，设置一个 *Subsonic 密码*（或复制你的 *API 密钥*），保存后在 Trackhop 中作为密码输入。用户名不变。

**Plex：新歌单在哪里？** “新建歌单”的同步会在服务器上创建一个音乐歌单，和 Plex 自己的应用一样；在 Plex 的 *Playlists* 中可以看到。

## 网页登录后仍未连接

快捷方式在服务自己的页面上登录。如果页面记住了旧账号（通常是用 Google 登录的账号），而连接器一直显示未连接，请在连接器上使用 *⋮ → 清除并重新开始*：它会退出登录，并清除 Trackhop 为该网站保存的内容。然后重新连接。你在该服务上的账号不受影响。如果仍然无法连接，请从*设置 → 高级 → 日志*[报告问题](reporting-a-problem-zh)：报告会说明登录进行到了哪一步。

## 计划同步没有运行

有些手机（Samsung、Xiaomi、Huawei、Oppo）会停止后台应用。打开*设置 → 同步 → 计划同步没有运行？ → 打开电池设置*，把 Trackhop 排除在电池优化之外。被系统中断的计划同步会自动继续（日志中的“paused by the system … will resume”属于正常情况）。

**后台同步稳定吗？** 计划同步在应用关闭时也会运行，手机重启后也会继续。具体时刻由 Android 决定：可能会晚几分钟开始，在省电模式下可能更晚。*同步*页面会显示每个同步上次和下次运行的时间。如果需要不分昼夜按固定时间同步，请用 [Docker](docker) 或 [Trackhop Desktop](desktop) 在一直开机的电脑上运行。

## 同步要移除很多歌曲

开启*同步删除*后，如果一次同步要移除超过 10 首、且超过目标四分之一的歌曲，这些删除会先搁置，新歌仍会照常添加：状态显示*删除待确认*。对于*双向*同步，只要达到两边共有歌曲的四分之一，两首也会搁置。点状态打开**预览**：如果来源确实少了这些歌曲，请勾选*从目标中移除这 … 首歌*（喜欢的歌曲则为*取消喜欢这 … 首歌*）并从那里运行；如果不是，说明服务给出的列表不完整，不应移除任何歌曲。只有开启了*源歌单会自动更新*的单向同步才会不经询问就移除这么多歌曲。目标中的重复歌曲（同一首歌的两个版本）也会显示在这里。如果服务自己统计的歌曲数多于它给出的数量，同步可能会直接停止、不做任何更改，并给出说明。

设为**保留每首歌（存档）**的同步从不移除任何歌曲，因此也不会有待确认的删除：它的目标只会增加。

## 粘贴的链接无法识别

请使用歌单的分享链接（open.spotify.com/playlist/…、music.youtube.com/playlist?list=…、music.apple.com/…，Spotify 短链接也可以）。专辑和歌手的链接不是歌单。

## 暂停和停止没有立即生效

它们在两个步骤之间生效。当一个较长的步骤正在进行时（读取大歌单、启动网页播放器），卡片会提示将在当前步骤完成后执行。

[入门指南](getting-started-zh) · [让歌单保持同步](sync-playlists-zh) · [全部指南](./)
