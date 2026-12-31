---
bridge: false
title: "在 Google Play 版中使用 Spotify 等服务，只需三步"
description: "Google Play 版 Trackhop 无法登录 Spotify、YouTube Music 或 Amazon Music？三步添加免费的 Trackhop Bridge，或改用已内置全部功能的 GitHub 版本。"
lang: zh
i18n: google-play-version
---

# 在 Google Play 版中使用 Spotify 等服务，只需三步

Google Play 版 Trackhop 只使用各服务的官方接口。其中一些要求普通人没有的东西：Spotify 要求你有自己的开发者应用，YouTube Music 要求 Google Cloud 密钥，而 Amazon Music 根本没有开放接口。免费应用 **Trackhop Bridge** 为它们都加上了快捷登录：像在浏览器中一样，在服务自己的页面上登录即可。

<p><a class="button-dl" href="https://github.com/xlollx/Trackhop-Bridge/releases/latest">下载 Trackhop Bridge</a></p>

## 开始之前

快捷登录使用的是各服务网页播放器所用的网页接口，而不是官方 API。这违反这些服务的使用条款，服务一旦更改就可能失效；最坏的情况下，服务可能会限制你登录的账号。密码只在服务的页面上输入，绝不会被保存。详见 [Connector plugins](/plugin-interface)（英文）。

## 1. 下载

在手机上打开本页，点**下载 Trackhop Bridge**。在打开的页面中，点名称以 `.apk` 结尾的文件（在 *Assets* 下）。浏览器可能提示该文件可能有害：凡是 Google Play 以外的应用都会出现这个提示。Bridge 是开源的，代码在 [GitHub](https://github.com/xlollx/Trackhop-Bridge) 上。

## 2. 允许安装，只需一次

打开下载的文件。Android 会询问是否允许浏览器安装应用：点**设置**，允许来自此来源的安装，返回后点**安装**。只需做一次，之后可以再把开关关掉。

## 3. 打开并登录

打开 **Trackhop Bridge**，点要用的服务，例如 **Spotify**。阅读提示，在 Spotify 自己的页面上登录，就完成了：回到 Trackhop，*账号 › 添加连接器*中就会出现可快捷登录的 Spotify。Bridge 有新版本时会通知你。

## 或者：一个应用，全部内置

[GitHub 上的 Trackhop APK](https://github.com/xlollx/Trackhop/releases/latest)（以及 [F-Droid](https://f-droid.org/packages/com.xlollx.songport/) 版本）已经包含这些登录方式，因此不需要 Bridge；GitHub 版本还能一键安装自己的更新。卸载 Google Play 版之前，请先保存备份（*设置 › 备份与恢复*），并把文件放在应用之外：卸载会删除应用的数据。然后卸载，安装此版本并恢复备份，具体步骤见 [Switching between builds](versions#switching-between-builds)（英文）。

[入门指南](getting-started-zh) · [故障排除](troubleshooting-zh) · [全部指南](./)
