<!--suppress ALL -->

# LyricProvider - 歌词提供器

#### 基于Xposed 的歌词提供器

![Platform](https://img.shields.io/badge/Platform-Android-brightgreen?style=flat&logo=android)
![Release](https://img.shields.io/github/v/release/tomakino/LyricProvider?style=flat&color=blue&logo=github)
![Size](https://img.shields.io/github/repo-size/tomakino/LyricProvider)
![Downloads](https://img.shields.io/github/downloads/tomakino/LyricProvider/total?style=flat&color=orange)
![License](https://img.shields.io/github/license/tomakino/LyricProvider?style=flat)
![Last Commit](https://img.shields.io/github/last-commit/tomakino/LyricProvider?style=flat)
![QQ Group](https://img.shields.io/github/last-commit/tomakino/LyricProvider?style=flat)

<a href="https://qm.qq.com/q/IXif8Zi0Iq"><img src="https://img.shields.io/badge/QQ交流群-0084FF?style=flat&logo=qq&logoColor=white" alt="QQ Group"></a>

LyricProvider 将各平台的歌词转换为统一格式，供[词幕](https://github.com/tomakino/lyricon)等应用显示。

## 多来源歌词与 YouTube Music 双语适配

本 fork 在 [上游项目](https://github.com/tomakino/LyricProvider) 的 [`cloud-provider`](universal/cloud-provider) 模块中加入了多来源搜索和中文译文匹配。用 YouTube Music 播放歌曲时，**词幕会在状态栏同步显示原文和可用的中文译文**。YouTube Music 自带的歌词页保持不变。

- 模块按 **网易云音乐 → QQ 音乐 → LRCLIB** 的固定顺序查询已开启的来源，根据歌名、歌手、专辑和时长匹配歌曲。如果各来源都没有精确匹配的可用歌词，模块会从所有候选中选取最接近的版本。
- 播放 YouTube Music 歌曲时，模块将网易云音乐或 QQ 音乐已有的**中文译文按时间戳与原文逐行对齐**，无需配置翻译 API。没有可用译文时仍显示原文。LRCLIB 在本模块中只提供同步原文。

### 双语版使用方法

1. 安装[词幕主应用](https://github.com/tomakino/lyricon/releases)，在 LSPosed 中启用「词幕」，作用域勾选 **系统界面（System UI）**，然后重启系统界面或设备。已配置词幕可跳过这一步。
2. [从本仓库构建双语版](#从源码构建双语版)并安装 APK。在 LSPosed 中启用「云歌词支持 · 双语版」，作用域勾选 **YouTube Music**（`com.google.android.apps.youtube.music`）。
3. 从桌面打开「云歌词支持 · 双语版」，在 **云歌词来源** 中选择要启用的来源。三个来源默认全开，修改后自动保存。全部关闭会停用云歌词搜索。
4. **强行停止并重新打开 YouTube Music**，联网播放歌曲，查看状态栏歌词。播放时更改来源，模块会重新匹配当前歌曲。

**只有原文，没有译文？** 在词幕的「应用样式」中选择 YouTube Music 使用的样式，进入「文字」→「翻译」，确认「隐藏翻译」和「仅显示翻译」均已关闭。模块不会跨来源拼接译文。如果网易云音乐匹配到了原文但缺少译文，可以临时关闭网易云音乐，让模块改查 QQ 音乐。

### 从源码构建双语版

准备好 JDK 21 和 Android SDK Platform 37，在本仓库根目录运行对应命令。

| 环境 | 构建命令 |
|:-----|:---------|
| Windows PowerShell | `.\gradlew.bat :universal:cloud-provider:assembleDebug` |
| macOS / Linux | `./gradlew :universal:cloud-provider:assembleDebug` |

构建完成后，安装 `universal/cloud-provider/build/outputs/apk/debug/cloud-provider-debug.apk`。

## 数据结构
- 逐字歌词
- 翻译
- 罗马音
- 对唱格式
- 背景人声

## 🎵 支持平台

### 核心适配列表

| 平台名称                                                                 | 标识符          | 功能说明                                  |
|:-------------------------------------------------------------------------|:----------------|:------------------------------------------|
| Apple Music                                                              | `apple-music`   | 支持逐字、翻译、背景人声、对唱格式歌词    |
| 网易云音乐/荣耀版                                                        | `163-music`     | 支持逐字歌词、翻译歌词                    |
| QQ 音乐                                                                  | `qq-music`      | 支持逐字歌词、翻译歌词                    |
| 小米音乐                                                                 | `xiaomi-music`  | 支持逐字歌词、翻译歌词                    |
| QQ 音乐简洁版                                                            | `qq-music-free` | 支持逐字歌词、翻译歌词                    |
| QQ 音乐 HD                                                               | `qq-music-hd`   | 支持逐字歌词、翻译歌词                    |
| 波点音乐                                                                 | `bodian`        | 支持逐字歌词，翻译歌词                    |
| [LX 音乐](https://github.com/lyswhut/lx-music-mobile)                    | `lx`            | 支持普通歌词，翻译歌词                    |
| 酷狗音乐/概念版                                                          | `kugou`         | 支持逐字歌词，翻译歌词                    |
| 酷我音乐                                                                 | `kuwo`          | 支持普通歌词，需在 App 内开启车载歌词模式 |
| Spotify                                                                  | `spotify`       | 支持普通歌词                              |
| [Poweramp](https://powerampapp.com)                                      | `poweramp`      | 支持网络匹配，普通歌词/逐字歌词           |
| 汽水音乐                                                                 | `qishui`        | 支持逐字歌词、翻译歌词                    |
| [MusicFree](https://github.com/maotoumao/MusicFree)                      | `music-free`    | 支持普通歌词，翻译歌词                    |
| 飞牛音乐                                                                 | `feiniu`        | 支持普通歌词                              |
| [Gramophone](https://github.com/FoedusProgramme/Gramophone)              | `gramophone`    | 支持普通歌词/逐字歌词                     |
| [Symfonium](https://symfonium.app)                                       | `symfonium`     | 支持普通歌词/逐字歌词                     |
| [Splayer Android](https://github.com/SPlayer-Dev/SPlayer-for-Android/)   | `splayer`       | 支持普通歌词/逐字歌词                     |
| [RetroMusicPlayer](https://github.com/RetroMusicPlayer/RetroMusicPlayer) | `retro`         | 支持普通歌词/逐字歌词                     |

### 通用/特殊模块

| 模块名称            | 标识符 (ID)      | 适用场景                           |
|:--------------------|:-----------------|:-----------------------------------|
| ☁️ [云歌词支持 · 双语版](#双语版使用方法) | `cloud-provider` | 多来源歌词匹配、YouTube Music 中文翻译 |
| 📱 **魅族歌词支持** | `meizu-provider` | 适用于已适配魅族状态栏歌词的播放器 |
| 🧂 **车载歌词支持** | `car-provider`   | 适用于已适配车载歌词适配的播放器   |

### 🤩 已原生适配的应用

- [光锥音乐](https://coneplayer.trantor.ink/)
- Flamingo
- [BBPlayer](https://bbplayer.roitium.com/)
- MobiMusic
- [Kanade](https://github.com/rcmiku/Kanade)
- Sollin Player
- [QZ Music](https://github.com/lqtmcstudio/QZMusic)
- [棉花音乐](https://github.com/pure-music/PureMusic)
- [Salt Player](https://moriafly.com/saltplayer/)
- [MD3Music](https://github.com/zzyoxml/md3Music)
- [NeriPlayer](https://github.com/cwuom/NeriPlayer)
- [流声音乐](https://github.com/bileizhen/CurrentMusicX)
- [CPPlayer](https://github.com/Aurora-Nasa-1/CPPlayer-KMP)
- [BakaMusic](https://github.com/Zencok/BakaMusic)
- [AuraPlayer](https://github.com/ColdP/AuraPlayer)

#### 已适配了但没有你的播放器？请[提交 issue](https://github.com/tomakino/LyricProvider/issues)。
   
---

## 📥 快速安装

如需 YouTube Music 双语歌词，请按[双语版使用方法](#双语版使用方法)安装。以下步骤适用于上游发布的其他模块。

1. **下载**：前往 [Releases 页面](https://github.com/tomakino/LyricProvider/releases) 获取最新的 APK
   安装包。
2. **激活**：安装后进入 **LSPosed 管理器**，勾选启用 **对应提供者**。
3. **配置作用域**：在 LSPosed 中勾选你需要获取歌词的音乐 App（如 Apple Music、网易云等）。
4. **生效**：强行停止并重新打开对应的音乐 App 即可测试。

---

## 🛠️ 开发者指南

我们非常欢迎社区提交 Pull Request 来适配更多音乐 App。

请阅读 [开发文档](https://github.com/tomakino/lyricon-api)

[开发文档（旧版本）](https://tomakino.github.io/lyricon/zh-cn/developer/subscriber/)

---

## 👥 贡献者

[![Contributors](https://contrib.rocks/image?repo=tomakino/LyricProvider)](https://github.com/tomakino/LyricProvider/graphs/contributors)

### ⭐ Star 增长

<a href="https://star-history.dera.page/#tomakino/LyricProvider&Date">
 <picture>
   <source media="(prefers-color-scheme: dark)" srcset="https://star-history.dera.page/svg?repos=tomakino/LyricProvider&type=Date&theme=dark" />
   <source media="(prefers-color-scheme: light)" srcset="https://star-history.dera.page/svg?repos=tomakino/LyricProvider&type=Date" />
   <img alt="Star History Chart" src="https://star-history.dera.page/svg?repos=tomakino/LyricProvider&type=Date" />
 </picture>
</a>

### 👀 访问趋势

![Visitors](https://count.getloli.com/get/@tomakino_LyricProvider?theme=minecraft)
