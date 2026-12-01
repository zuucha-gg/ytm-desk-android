# YTM Desk Next (Android)

<p align="center">
  <strong>Native Android Client for YouTube Music</strong><br/>
  Built with Kotlin, Jetpack Compose, Material 3, and AndroidX Media3
</p>

<p align="center">
  <a href="#english">English</a> · <a href="#简体中文">简体中文</a> ·
  <a href="https://github.com/zuucha-gg/ytm-desk-android/releases">Downloads</a> ·
  <a href="https://github.com/zuucha-gg/ytm-desk-next">Windows Desktop App</a>
</p>

---

<a id="english"></a>

## English

**YTM Desk Next Android** is an independent, native Android client for YouTube Music built with Kotlin, Jetpack Compose, Material 3, and Media3 (ExoPlayer). It supports adaptive portrait & landscape layouts, fullscreen Theater Mode, chunked offline downloads, multi-source word-timed lyrics, software stereo reverb, and seamless LAN pairing with the [Windows desktop client](https://github.com/zuucha-gg/ytm-desk-next).

### Key Features

- **Adaptive Portrait & Landscape UI**
  - Automatically adapts into a desktop-style side navigation bar + side-by-side Now Playing & Lyrics split view on sideways phones and tablets.
- **Fullscreen Theater Mode**
  - Immersive system bars, wake-lock keep-screen-on, rotating vinyl / album cover toggle, live clock, romanization & translation quick toggles, camera cutout padding, and **one-tap Portrait / Landscape rotation** (even when Android system auto-rotate is off).
- **Multi-Source Word-Synced Lyrics**
  - Concurrent lyric fetching (Better Lyrics, LRCLIB, Unison, NetEase, YouTube captions) with word/syllable-timed sweep, local Japanese/Chinese/Korean romanization, translation, per-track timing offset, and floating desktop lyrics overlay.
- **Robust Offline Download Engine**
  - Chunked HTTP download with automatic retry, redirect handling, quality fallback, background download queue, and dynamic storage quota.
- **Native Audio Effects & Equalizer**
  - Built-in Media3 audio processor pipeline with **software stereo reverb**, parametric equalizer, one-tap sound presets, speed/pitch controls, crossfade (with same-album skip), and SponsorBlock segment skipping.
- **PC LAN Hub Companion**
  - **Seamless Handoff**: pull active playback from your Windows PC to Android in one tap.
  - **Wireless Headphone Mode**: stream PC playback audio over LAN directly to your phone.
  - **PC GPU AI Karaoke Offload**: trigger vocal removal on your PC GPU and stream the mixed backing track with live 0–100% guide vocal control.
  - **Cross-Device Auto Sync**: automatically merges pinned shortcuts, blocked artists, and calibrated lyric offsets over LAN.
- **Multi-Language UI & In-App Updater**
  - Supports Simplified Chinese, Traditional Chinese, English, Japanese, Korean, and Malay, with built-in GitHub Releases update checking.

### Installation

Download the latest signed APK (`YTM-Desk-Next-Android-*.apk`) from the [Releases](https://github.com/zuucha-gg/ytm-desk-android/releases) page.

### Building from Source

**Prerequisites**: JDK 21 and Android SDK (configured via `ANDROID_SDK_ROOT` or `local.properties`).

```powershell
# Debug APK
.\gradlew.bat :app:assembleDebug

# Release APK (unsigned; align & sign with zipalign + apksigner)
.\gradlew.bat :app:assembleRelease
```

---

<a id="简体中文"></a>

## 简体中文

**YTM Desk Next 安卓版** 是一款基于 Kotlin、Jetpack Compose、Material 3 与 AndroidX Media3（ExoPlayer）独立编写的原生 YouTube Music 客户端，支持竖屏/侧屏（横屏）自适应、全屏剧院模式、断点续传离线下载、多源逐字歌词、软件立体声混响，以及与 [Windows 桌面端](https://github.com/zuucha-gg/ytm-desk-next) 的局域网深度互联。

### 核心特性

- **竖屏 / 侧屏（横屏）自适应布局**
  - 手机横置或平板环境下自动切换为左侧导航栏 + 播放页「左控右词」双栏布局，并自动压缩矮屏顶栏留白。
- **全屏剧院模式**
  - 沉浸式隐藏系统状态栏/导航栏、屏幕常亮、黑胶唱片/专辑封面切换、实时时钟、音译快捷开关、挖孔屏安全区避让，并支持**一键横屏/竖屏切换**（即使手机关闭了系统自动旋转也能直接横屏观影听歌）。
- **多源逐字歌词与悬浮歌词**
  - 并发拉取 Better Lyrics、LRCLIB、Unison、网易云与 YouTube 字幕，支持逐字/音节高亮、本地中日韩注音、双语翻译、单曲歌词偏移校准及桌面悬浮歌词。
- **高可靠离线下载引擎**
  - 支持分片下载、失败自动重试与清晰度回退、并发排队队列与动态存储空间配额管理。
- **内置音频效果与均衡器**
  - 基于 Media3 音频管线实现**软件立体声混响**、多段均衡器、一键音效预设、变速变调、跨曲淡入淡出（支持同专辑跳过）与 SponsorBlock 自动跳过非音乐段。
- **PC 局域网伴侣（LAN Hub）**
  - **一键接力**：随时把电脑正在播放的歌曲与进度接力到手机。
  - **无线耳机模式**：局域网直连把电脑音频实时流式传输到手机听歌。
  - **PC 独显 AI 伴奏**：在手机上调用电脑显卡分离人声，并实时调节 0–100% 导唱比例。
  - **双端自动同步**：局域网内自动双向合并首页置顶、屏蔽艺人列表与手动校准的歌词时间轴。
- **多语言界面与应用内更新**
  - 完整支持简体中文、繁體中文、English、日本語、한국어、Bahasa Melayu，支持在「设置 → 关于」中直接检查 GitHub Releases 更新。

### 下载安装

前往 [Releases](https://github.com/zuucha-gg/ytm-desk-android/releases) 页面下载最新已签名 APK（`YTM-Desk-Next-Android-*.apk`）安装即可。

### 从源码构建

**环境要求**：JDK 21 与 Android SDK（通过 `ANDROID_SDK_ROOT` 或 `local.properties` 指定路径）。

```powershell
# 编译 Debug 包
.\gradlew.bat :app:assembleDebug

# 编译 Release 包（配合 zipalign 与 apksigner 签名）
.\gradlew.bat :app:assembleRelease
```

---

### Disclaimer / 免责声明

This is an unofficial, independent third-party client created for personal and educational use. It is not affiliated with, endorsed by, or sponsored by Google LLC or YouTube.

本项目为独立开发的非官方第三方客户端，仅供个人学习与技术交流使用，与 Google LLC 或 YouTube 没有任何隶属或合作关系。
