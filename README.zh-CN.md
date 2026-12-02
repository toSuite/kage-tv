# kage-tv (影 TV)

[English](README.md) | 简体中文

[![CI](https://github.com/toSuite/kage-tv/actions/workflows/ci.yml/badge.svg)](https://github.com/toSuite/kage-tv/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/toSuite/kage-tv)](https://github.com/toSuite/kage-tv/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

极简轻量、专为遥控器方向键打造的 **Android TV / Google TV** 客户端，直连 **Emby / Jellyfin**，基于 **Kotlin + Jetpack Compose + Media3 (ExoPlayer)** 构建，是终端客户端 [`kage`](https://github.com/toSuite/kage) 的电视大屏版。

针对 2GB 内存 / 8GB 存储的轻量电视盒子（如 **onn. 4K Streaming Box**）深度瘦身优化。

---

## 核心特性

- **极速轻量海报墙**：砍掉首页巨幅轮播与全屏模糊背景，采用 260px 服务端缩略图 + `RGB_565` 解码 + 64MB 磁盘缓存上限，6 列海报墙在 2GB 盒子上同样流畅，并支持一键切换紧凑列表。
- **顶部常驻极速筛选**：在媒体库按 `↑` 即可直接切换 **排序（入库/年份/评分/名称/随机）**、**升降序**、**年份**、**类型**，每个媒体库独立记忆筛选条件。
- **纯遥控器三层导航**：顶栏多服切换 ↔ 继续观看 / 媒体库 / 搜索 / 收藏 ↔ 海报墙 ↔ 详情与播放。
- **Media3 (ExoPlayer) 硬解直出与连播**：优先调用电视盒子原生硬件解码（H.264 / HEVC / AV1 / VP9），每 10 秒同步 Emby 播放心跳，剧集播完支持 **5 秒倒计时自动连播下一集**（支持跨季）。
- **多服务器与双语界面**：支持多服务器无缝切换、独立自定义 `User-Agent`、固定 `DeviceId` 持久化以及中英双语实时切换。

---

## 安装方式

1. 前往 [GitHub Releases](https://github.com/toSuite/kage-tv/releases) 下载最新 `kage-tv-v*.apk`。
2. 安装到 Android TV / Google TV：
   - **局域网 ADB 安装**：
     ```bash
     adb connect <电视IP>:5555
     adb install -r kage-tv-v0.1.0.apk
     ```
   - 或通过 U 盘 / TV 端 Downloader 工具直接安装。

## 开源协议

[MIT](LICENSE)
