---
title: "Trackhop 入门：安装与首次同步"
description: "Trackhop 可在音乐服务之间同步歌单。安装 Android APK（GitHub、F-Droid）、桌面版或 Docker 版，然后设置首次同步。"
lang: zh
i18n: start
---

# 入门指南

**Songport 现已更名为 Trackhop**：同一个应用，只是换了新名称（同一领域另有一个名为“SongPort”的无关服务）；应用会正常更新，所有数据都会保留，旧链接也仍然有效。

## 安装

| 安装方式 | 说明 |
|---|---|
| [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) | 由 F-Droid 从源代码构建，使用与 GitHub APK 相同的密钥签名（可复现构建），因此两个版本可以互相更新。可能比 GitHub 落后几个版本。 |
| [Obtainium](https://github.com/ImranR98/Obtainium) | 添加 `https://github.com/xlollx/Trackhop`：GitHub 每发布一个新版本，手机都会自动获取。 |
| [GitHub Releases](https://github.com/xlollx/Trackhop/releases/latest) | 提供每个版本的签名 APK。 |
| [Huawei AppGallery](https://appgallery.huawei.com/app/C119677919) | 商店版本：仅使用官方 API。免费的 [Trackhop Bridge](https://github.com/xlollx/Trackhop-Bridge/releases/latest) 插件可增加快捷方式（[该选哪个 Trackhop？](versions)）。 |

需要 Android 8.0 或更高版本。

## 连接服务

*账号 → 添加连接器。* 许多服务都有两种接入方式：

- **快捷方式**（Spotify、Apple Music、YouTube Music、Amazon Music、Deezer、SoundCloud 等）：你会在应用内打开服务自己的页面登录，就像在浏览器中一样。无需创建任何内容。它不是官方接口，因此网站变更后可能会失效（首次登录前应用会发出提醒）。
  在 YouTube Music 上，如果你的歌单位于品牌账号（独立频道）中，登录后请在“账号”页面打开该连接器的菜单，通过
  *YouTube Music 频道* 选择它。
  使用 Deezer **Family** 套餐时，登录后应用会立即询问要使用哪个个人资料；之后可在同一菜单的
  *Deezer 个人资料* 中更改。
- **官方方式**（Spotify、YouTube Music、TIDAL、Apple Music）：以你自己的名义免费创建开发者密钥（Spotify 只允许 Premium 账号创建；Apple Music 需要付费的 Apple Developer Program）；应用会一步步引导你在几分钟内完成（YouTube 的每次点击和每种 Google 错误也都收录在
  [本指南](youtube-google-key)中）。如果你通过完整流程创建 Google 密钥，请在 *Google Auth Platform › Audience › Test users* 下添加自己的 Gmail，否则 Google 会提示 "Access blocked: has not completed the Google verification process"；使用 Google 的 Personal 模式则无需添加测试用户。
  Trackhop 没有自己的 Deezer 应用，Deezer 也不再接受新应用：因此，官方方式仅向已经拥有自己应用 ID 的用户开放
  （应用中的*为什么没有 Deezer？*对此有说明）。

个人服务器（Navidrome/Subsonic、Jellyfin、Emby、Plex）只需服务器地址和你的登录信息。
在 **Jellyfin** 上，你也可以使用 **Quick Connect** 登录：输入服务器地址，然后在已登录的设备上批准该代码
（无需密码，因此也适用于单点登录）。
通过 Subsonic 服务器方式连接 **Ampache** 时，密码不是你的账号密码：请参阅
[故障排除](troubleshooting-zh#personal-servers)。
文件无需任何设置。

连接后，在账号上选择 *⋮ → 测试连接*，即可一次检查登录、歌单和搜索。

**清除并重新开始**：网页登录可能会记住先前的账号（例如通过 Google 登录的账号），并直接带你回到该账号。在连接器上选择
*⋮ → 清除并重新开始*，即可退出登录并清除 Trackhop 为该网站保存的内容，即使连接器显示为未连接也可以这样做；
然后重新连接。你在该服务上的账号不会受到影响。

**Last.fm**：自 2026 年 12 月起，只有当创建 API 密钥的账号开通了 **Last.fm Pro** 时，该密钥才能使用。GitHub 和 F-Droid 版本、Desktop 和 Docker 无需密钥，只填用户名就能读取公开的个人主页。Google Play、AppGallery 和 Microsoft Store 版本需要 Pro 账号的 API key（及 Shared secret）。有了这个密钥，再填上密码，*喜爱的曲目* 也能作为目标（密码仅用于获取一次会话，不会保存）。没有密钥时，GitHub 和 F-Droid 版本、Desktop 和 Docker 也可以通过登录 last.fm 网站做到这一点（非官方方式；在 Desktop 和 Docker 上需粘贴浏览器的 Cookie）。

**同一服务的多个账号**：再次添加同一服务（*账号 → 添加连接器*），例如两个 Spotify 账号或两个 Jellyfin 服务器，
并分别命名。同一流媒体服务的两个账号之间同步时，歌曲会原样复制，无需搜索；两个你自己的服务器之间同步时，
仍按通常方式匹配歌曲。在桌面版和 Docker 版中，同样功能位于 *服务* 页面（*添加其他账号*）。

## 首次同步

*同步 → 新建同步*：选择来源（歌单、喜欢的歌曲、媒体库中的一个部分或链接）、目标（已有歌单或“新建歌单”；
名称留空则沿用来源名称）和计划：每隔几小时、每天、**每周在你选择的那一天**（“每周星期六 09:00”），
或在一周中指定的几天。以下选项值得了解：

- **同步删除**：从来源中移除的歌曲也会从目标中移除。如果一次运行将移除目标中的大部分歌曲，该次运行会停止，
  并等待你在预览中确认。
- **保留每首歌（存档）**：绝不会从目标中移除任何内容；只会在末尾添加新歌曲。适用于会自动变化的歌单
  （Discover Weekly、Release Radar、daylist、排行榜）：目标会保留这些歌单曾包含的每一首歌。当来源是其中一种歌单时，
  编辑器会在来源下方直接询问：*复制最新版本（替换）*（同步删除，预计会有大量歌曲更替）或
  *保留每首歌（存档）*。存档模式会隐藏删除和排序选项。
- **保持来源的顺序**：添加后，目标会按来源的顺序排列（Spotify、YouTube Music、TIDAL、Deezer、Jellyfin、
  Navidrome/Subsonic）。
- **仅限 Wi‑Fi**、**已启用**以及匹配规则。

保存后会打开**预览**：顶部显示歌曲从哪里来、到哪里去，以及计算过程中的各个步骤；随后显示各项数字
（待添加、待移除、已在目标中、未找到）和具体的歌曲列表。*立即运行* 始终位于底部。未找到的歌曲会进入
**检查**页面，你可以在那里自行在目标中搜索或选择建议；应用会记住你的选择。

**歌曲的不同版本会混淆吗？** Trackhop 会寻找同一个版本。如果目标中只有这首歌的现场版、混音版、原声版或卡拉 OK 版，它不会自行添加，而是作为建议显示出来，由你选择。如果只是稍有疑问（不认识的发行版本，或者你的歌曲是现场版而目标中只有录音室版），它会添加这首歌并标记为*待检查*：*看起来没问题* 保留它，*更改* 换成别的。重制版视为同一首歌。有一个限制：如果服务没有注明某首歌是其他版本，Trackhop 也无从得知。

**现场版本**：如果歌曲副标题中带有演唱会名称，即使没有“live”一词，也会算作现场版，例如 iTunes Festival、
BBC Session、Live Lounge、MTV、On Tour，以及其他语言中的 en vivo、ao vivo、dal vivo、en directo、en concert
或 Konzert。如果用现场专辑（Live at…、Unplugged、iTunes Festival…）中的歌曲代替来源中的录音室专辑版本，
会降低其匹配得分，因此录音室版本会优先。“Live Forever”这类标题、Greatest Hits 这类合集，以及两侧相同的专辑，
都不会受到影响。开启 **仅录音室版本** 后，绝不会使用现场版本。如果之前匹配到的歌曲是现场版，而来源歌曲不是，
它现在会显示在检查中：*更改* 可将其替换，*看起来没问题* 会保留它，且不再询问。不会自动移除任何歌曲。

## 只连接一个服务

Trackhop 只连接一个服务时也很实用。连接一个服务后，空的 *同步* 标签页（以及首次登录后显示的信息）会提供现成的点子；
点击任一建议都会打开已填好的对应页面，检查后保存即可：

- **每周保存你的周更歌单**：Spotify 的 Discover Weekly（快捷方式）、YouTube Music 的 Discover Mix（快捷方式）、
  Apple Music 的 New Music Mix（添加到媒体库后），都会作为存档保存在同一账号下你自己的歌单中。
- **备份所有歌单**，可按计划自动进行（“备份”页面）。
- **把喜欢的歌曲变成可分享的歌单**，位于同一服务上，并保持更新。
- **你所在国家/地区的排行榜，放进你的音乐库**：将 Apple Music 你所在国家/地区的 Top 100（或 Deezer 的
  全球排行榜）作为歌单放到你的服务上，每天更新为最新版本。
- **清理重复歌曲**（工具）和**Hopback**（发现）。

同一账号的两个歌单之间同步时，会直接复制来源本身的歌曲，无需搜索。只要你只连接一个服务且同步数量不多，
*同步* 标签页就会保留一张小巧的 *点子* 卡片；点 × 即可关闭。

Spotify 不允许官方连接（你自己的开发者密钥）读取 Spotify 自己制作的歌单（Discover Weekly、Release Radar、daylist）：
这些歌单会显示为空或找不到。这是 Spotify 的规定，并非错误；快捷方式可以读取它们。请参阅
[故障排除](troubleshooting-zh#spotify)。

[所有指南页面](./)

## 外观

设置 › 外观中有主题（跟随系统、浅色或深色）和**风格**：默认为黑胶，也可选 Classic、缎面铝和胡桃木。
**壁纸强调色**（Android 12 及更高版本，默认关闭）让按钮、选中项和链接采用壁纸的颜色（Material You），其余保持风格不变。
应用会跟随系统字体大小；字体超过 130% 时，底部栏仅显示当前选中标签页的名称。**卡片样式**集中设置同步卡片的外观：
颜色、状态、历史运行记录、**卡片大小**（大、中、小）和**简洁视图**（网格中的小方块），可在屏幕上显示更多同步。
在平板电脑或横放的手机上，标签页会移到侧边栏，卡片按列排列。

## 顺序和颜色

全部同步和小组件都遵循列表顺序。长按卡片并拖到目标位置，或使用 *⋮ → 移动到指定位置…* 并输入序号。
*⋮ → 样式* 可为卡片选择一种预设颜色或任何自定义颜色（最后一个圆圈）；为该颜色命名后，它就会成为色标。
*⋮ → 加入收藏* 会为同步添加星标，编辑器中的 **标签** 则可按你的方式为同步分组。创建第一个同步后，
列表上方就会显示搜索框；从第五个同步开始还会显示筛选器，方便只查看你想看的卡片。更多信息请参阅
[收藏、色标和标签](organise-syncs)。在桌面版和 Docker 版中，可使用每张卡片上的箭头，或同步页面上的位置字段。
