<div align="center">

<img src="Android/docs/assets/logo.png" width="120" alt="ZMusic" />

# ZMusic

**把世界调小一点。把歌，开大一点。**

一张封面 · 一行歌词 · 一整段属于你的时间

![License](https://img.shields.io/badge/%E8%AE%B8%E5%8F%AF%E8%AF%81-AGPL--3.0-4A90D9?style=flat-square)
![Android](https://img.shields.io/badge/Android-1.5.3-3DDC84?style=flat-square&logo=android&logoColor=white)
![Windows](https://img.shields.io/badge/Windows-.NET%209%20%C2%B7%20WPF-00A4EF?style=flat-square&logo=windows&logoColor=white)
![Linux](https://img.shields.io/badge/Linux-Compose%20Desktop%200.1-FCC624?style=flat-square&logo=linux&logoColor=black)
![i18n](https://img.shields.io/badge/i18n-15%20%E7%A7%8D%E8%AF%AD%E8%A8%80-8A2BE2?style=flat-square)

</div>

---

不是功能越多越好。
ZMusic 只想把一件事做好——
**让听歌，变得安静、顺滑、沉进去。**

少一点打扰，多一点沉浸。打开它，就是为了听。

## 📸 界面

| 主页 | 歌词 | MV 竖屏播放页 |
|:---:|:---:|:---:|
| <img src="Android/docs/assets/shot-home.webp" width="230" alt="主页" /> | <img src="Android/docs/assets/shot-lyrics.webp" width="230" alt="歌词" /> | <img src="Android/docs/assets/shot-mv-portrait.webp" width="230" alt="MV 竖屏播放页" /> |

| 横屏经典模式 | 长按黑胶选歌 |
|:---:|:---:|
| <img src="Android/docs/assets/shot-landscape-classic.webp" width="360" alt="横屏经典模式" /> | <img src="Android/docs/assets/shot-vinyl-picker.webp" width="360" alt="长按黑胶选歌" /> |

| 横屏（可选的 Folia 兼容模式） |
|:---:|
| <img src="Android/docs/assets/shot-landscape-folia.webp" width="740" alt="横屏 Folia 兼容模式" /> |

> 截图取自 Android 1.5.0。最后一张是**可选的 Folia 兼容模式**，界面与动画归 Folia 作者所有，详见下方「第三方与许可」。

## ✨ 特性

- **两套竖屏播放页** —— 经典与梦境：全屏封面、双语歌词、进度与播放模式；歌词展开后可上滑打开歌曲百科
- **横屏播放页** —— 原生横屏经典模式：黑胶 + 右侧歌词，长按黑胶进入选歌；另可在设置里切到可选的 Folia 兼容模式
- **灵动岛与迷你条** —— 应用内提示统一为顶部液体玻璃胶囊，带封面与过冲动画，不用 Toast / Snackbar，见 [`ANDROID-ISLAND-NOTICE.md`](./docs/ANDROID-ISLAND-NOTICE.md)
- **液体玻璃设计** —— Kyant Backdrop 真实折射玻璃，Dock、确认弹窗与灵动岛同窗采样
- **听歌模式** —— 私人漫游、心动模式、最近播放、每日推荐、年度报告、排行榜
- **内容面** —— 搜索、歌单、歌手、播客、MV、识曲、音乐云盘、缓存的歌曲
- **一起听** —— 进房、聊天与分享
- **系统级播控** —— Media3 MediaSessionService 独占通知与前台服务，锁屏 / 通知栏可控
- **歌词可塑** —— 逐字歌词、歌词样式与动效编辑器、影院歌词、歌词悬浮窗
- **顺滑起播** —— 图片磁盘缓存、歌单 / 专辑 / 评论 / 百科缓存、相邻曲目播放地址预取
- **插件引擎与创意工坊** —— `.zpp` 包 + Xuan API，引擎 0.3.0；社区插件与本机模块，见 [`docs/plugin-engine/`](./docs/plugin-engine)
- **AI** —— 设置里配置 AI 模型，应用内 AI 对话
- **多语言** —— 15 种界面语言
- **登录** —— 扫码 / 手机号验证码，会话与凭证走 EncryptedSharedPreferences

## 📦 各端状态

| 平台 | 状态 | 说明 |
|:---|:---|:---|
| [Android](./Android) | ✅ 主力 | 1.5.3：点播、歌单、歌词、灵动岛、系统通知、播客 / MV / 识曲 / 一起听 / 插件引擎、汽水音乐 |
| [Windows](./Windows) | 🚧 推进中 | Splash、扫码登录、喜欢歌单、迷你条、播放浮层与歌词已接入主窗口；推荐等页面仍在完善 |
| [Linux](./Linux) | 🚧 推进中 | 横屏 Compose Desktop：rail、登录、播放、设置、迷你条、灵动岛；`ZMusic-Linux-0.1.deb` |

> `docs/WINDOWS.md` 的能力表尚未同步播放浮层与歌词，以代码为准。

## 🛠️ 技术栈

| | Android（主力） | Windows | Linux |
|---|---|---|---|
| UI | Jetpack Compose | WPF · WPF-UI · HandyControl | Compose Multiplatform Desktop |
| 播放 | Media3 ExoPlayer + MediaSessionService | `System.Windows.Media.MediaPlayer` | libmpv + MPRIS2 |
| 状态 | StateFlow + ViewModel + PlaybackBridge | CommunityToolkit.Mvvm | StateFlow + PlaybackBridge |
| 网络 | OkHttp | HttpClient + System.Text.Json | OkHttp |
| 会话 | EncryptedSharedPreferences | DPAPI 本地文件 | AES-GCM 本地文件 |
| 社区目录 | XAIOP `io.github.aboutuip:xaiop` **0.15.1** | — | 同 Android SDK（本地 JAR） |

## 🚀 快速开始

```bash
# Android（需要 Android Studio / JDK 17）
cd Android
./gradlew assembleDebug                  # Windows 下用 gradlew.bat
./gradlew :app:publishReleaseToArtifacts  # 发行包 → ../artifacts/android/
```

发行产物命名固定为 `ZMusic-Android-Version-{versionName}-{Release|Release-Uncompressed|Test}.{apk|aab}`。

可选的 Folia 横屏页需要 Node ≥ 24，默认不进发行包：

```bash
cd Android
./gradlew assembleFoliaDebug   # 把横屏 Folia 页编译进 assets/folia/
```

装好后到 设置 → Folia 支持 打开开关，横屏播放页才会换成 Folia；包里没有这页时横屏退回原生播放页。

```powershell
# Windows 客户端
dotnet run --project Windows/ZMusic.csproj
```

```bash
# Linux amd64 .deb（Ubuntu / Debian / Kali）
bash Distribution/Linux/build-deb.sh --install-deps
sudo apt install ./artifacts/linux/ZMusic-Linux-0.1.deb
```

## 🔧 配置注入

API 基址**不入库**。正式包在本地用 properties / 环境变量注入（与签名密钥同策略）。

```properties
# Android：复制 Android/local.properties.example → local.properties（已 gitignore）
ncm.api.base.url=
community.server.host=
community.server.port=
uapipro.base.url=
uapipro.api.key=
betterncm.market.base.url=
```

```powershell
# Windows（PowerShell）
$env:ZMUSIC_NCM_API_BASE_URL = "http://127.0.0.1:3000"
```

```bash
# Linux
export ZMUSIC_NCM_API_BASE_URL=http://127.0.0.1:3000
export ZMUSIC_COMMUNITY_SERVER=127.0.0.1:80
```

未配置时客户端不含可用的默认公网地址，需在 App 内自行填写服务器。
UApiPro（翻译等增强能力）与 BetterNCM 插件市场根地址同样通过上面的 key 注入，也可在 设置 → 连接 里运行时修改。
Android 发行签名走 `Android/keystore/keystore.properties`，Windows 安装包签名走 `Distribution/Windows/signing.properties`，两者都只保留 `.example` 模版。

## 🗂️ 仓库结构

```
ZMusic/
├── Android/            Android 客户端（Compose + Media3）
│   ├── app/            应用源码与资源
│   ├── folia/          可选的 Folia 横屏播放页（第三方项目，AGPL-3.0）
│   ├── ncmfp/          指纹库（Go）
│   └── docs/assets/    本 README 用的 logo 与截图
├── Windows/            Windows 客户端（WPF · .NET 9）
├── Linux/              Linux 客户端（Compose Desktop，见 docs/LINUX.md）
├── Distribution/       各端发行脚本与安装包工程
├── docs/               架构、分发与接口文档
└── artifacts/          构建产物（已 gitignore）
```

## 📚 文档

| 文档 | 内容 |
|:---|:---|
| [`docs/ARCHITECTURE.md`](./docs/ARCHITECTURE.md) | Android 架构与主链路 |
| [`docs/ANDROID-ISLAND-NOTICE.md`](./docs/ANDROID-ISLAND-NOTICE.md) | 应用内灵动岛通知设计 |
| [`docs/ANDROID-FOLIA.md`](./docs/ANDROID-FOLIA.md) | 横屏 Folia 兼容模式：编译、开关与播控 |
| [`docs/WINDOWS.md`](./docs/WINDOWS.md) | Windows 架构与已实现能力 |
| [`docs/WINDOWS-DISTRIBUTION.md`](./docs/WINDOWS-DISTRIBUTION.md) | Windows 安装包（Setup / MSI） |
| [`docs/LINUX.md`](./docs/LINUX.md) | Linux 终局规格与 0.1 门闩 |
| [`docs/plugin-engine/`](./docs/plugin-engine) | 插件作者规范（`.zpp`、Xuan API） |
| [`docs/plugin-engine/internal/`](./docs/plugin-engine/internal) | 客户端插件引擎实现说明 |
| [`docs/netease-new/`](./docs/netease-new) | 网易云兼容 API 接口文档 |
| [`docs/lx-user-api/`](./docs/lx-user-api) | 洛雪自定义音源脚本规范 |

细节一律以 [`docs/`](./docs) 为准。

## 🧾 第三方与许可

本项目以 [GNU AGPL v3](./LICENSE) 开源，以温柔的方式存在。

- **Folia 横屏播放页**来自第三方项目 [Folia（chthollyphile/folia-major）](https://github.com/chthollyphile/folia-major)，同样以 AGPL-3.0 授权。ZMusic 只是把它作为**可选的兼容模式**集成，源码、许可与贡献者名单原样保留在 [`Android/folia/`](./Android/folia)，设置里默认关闭；Folia 的界面与歌词动画设计归其作者所有。
- 依赖许可全文随 APK 收录在 `assets/legal/NOTICES.txt`，App 内「设置 → 关于 → 开源许可」可读。
- ZMusic 不审核插件，也不对插件作安全保证；未签名的 `.zpp` 同样可以加载，投放前请自行确认来源。

---

<div align="center">

<sub>少一点打扰，多一点沉浸 · <a href="./LICENSE">AGPL-3.0</a></sub>

</div>
