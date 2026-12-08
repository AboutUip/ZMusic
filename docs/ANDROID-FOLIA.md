# Android 横屏 Folia 播放页

设置里打开「Folia 支持」后，全屏播放页在横屏换成 Folia 的播放器。竖屏、以及没开这个开关时的横屏舞台保持原样。出声、队列、歌词时钟仍是 ZMusic 的 ExoPlayer，Folia 只负责画面。

Folia 源码树与 ZMusic 本体都使用 AGPL-3.0。Folia 的许可证文本在 [Android/folia/LICENSE](../Android/folia/LICENSE)，ZMusic 本体以仓库根目录的 [LICENSE](../LICENSE) 为准。

---

## 源码和产物

| 路径 | 角色 |
|---|---|
| `Android/folia/` | 源码。播放页入口是 `zmusic-player.html` 和 `src/zmusic/player.tsx` |
| `Android/app/build/generated/foliaAssets/folia/` | 本次构建打出来的页面，进 APK 后路径是 `assets/folia/` |
| `Android/app/src/main/assets/folia/` | 不要提交。这里放过构建结果会被当成源码打进包 |
| 仓库根 `dev/` | 本机临时目录，编译不读它 |

`node_modules/`、`dist/` 和上面的生成目录都在 `.gitignore` 里。`Android/folia/**/build/` 是 Folia 自己的脚本，不是 Gradle 产物，忽略规则把它留了出来。

---

## 编译

需要本机 Node **≥ 24**。调试包（`assembleDebug`，以及 Android Studio 的运行）默认带上这页。发行包不带 `-Pfolia` 时没有这页；开关如果开着，横屏会回到原来的播放页，并提示这个包里没有 Folia，不再停在一块黑屏上。

改页面、装到虚拟机，用调试任务。它只走 debug 打包（不跑发行混淆和资源压缩），页面有改动才重新 `vite build`。`package.json` / `package-lock.json` 没变就不会 `npm ci`。

```bat
cd Android
gradlew.bat :app:assembleFoliaDebug
```

产物是 `artifacts/android/ZMusic-Android-Version-1.5.0-Test.apk`（版本号以 `versionName` 为准）。和正式包同一签名，可以直接盖住已安装的正式包。`-PfoliaDebug` 等价于把页面打进你正在编的那个变体，例如 `assembleDebug -PfoliaDebug`。

要发出去的压缩包仍用发行构建：

```bat
gradlew.bat :app:assembleRelease -Pfolia
```

`-Pfolia=true` 和 `-Pfolia=1` 同样算打开。只重打页面、不打 APK：

```bat
gradlew.bat :app:stageFoliaAssets -Pfolia
```

Gradle 分成三步：

1. `installFoliaDeps`：在 `Android/folia` 里 `npm ci`。lock 未变则跳过。
2. `buildFoliaPlayer`：以 `FOLIA_ZMUSIC_PLAYER=1` 跑 `vite build`（只打播放器入口，相对路径）。源码没变则跳过。
3. `stageFoliaAssets`：把 `Android/folia/dist` 同步到 `app/build/generated/foliaAssets/folia/`。`preBuild` 和 `merge*Assets` 会等它。

WebView 打开的地址是 `https://appassets.androidplatform.net/assets/folia/zmusic-player.html`。页面资源由 `FoliaLandscapePlayer.assetResponse` 从 assets 读出。http 和 https 封面都由 `coverResponse` 代拉，并带上跨域头，页面才能取色。结果会按地址缓存，超过 6MB 的仍完整交给页面，只是不进缓存。`content://` 封面只放行当前队列里出现过的地址。

---

## 宿主桥

页面通过 `ZMusicFolia.postMessage` 发 JSON，宿主在主线程执行。状态由宿主调用 `window.foliaHost.push` 推进去，不让页面自己播。

| `type` | 作用 |
|---|---|
| `ready` | 页面可以收状态 |
| `toggle` | 播放 / 暂停 |
| `next` / `prev` | 下一首 / 上一首 |
| `seek` | `{ ms }`，拖动进度 |
| `play` | `{ index }`，歌曲墙点某一首 |
| `like` | 红心。未登录提示先登录；已登录写喜欢仓库并提交 |
| `shuffle` | 随机开则回到顺序，关则进入随机。私人漫游和心动模式不接受随机 |
| `loop` | 单曲循环和顺序对调。正在随机时点循环，退出随机并进入单曲循环 |
| `cycle` | 旧的三态轮转：顺序 → 单曲循环 → 随机 → 顺序。播放页按钮不再发这条 |
| `dismiss` | 关掉全屏播放页 |
| `immersiveBlocked` | 沉浸期间下滑退出。不收播放页，灵动岛提示先手动退出沉浸式 |
| `immersive` | 宿主推给页面。`payload.open` 为真时收起底栏和右下角按钮 |

时钟消息里和控件有关的字段：

| 字段 | 含义 |
|---|---|
| `playbackMode` | `ORDER` / `REPEAT_ONE` / `SHUFFLE` |
| `radio` | 私人漫游或心动。为真时随机按钮不可用，顺序不绕回列表头 |
| `liked` | 当前曲是否已喜欢。喜欢仓库一变就重读，暂停时点红心也会马上亮 |

播放页上的对应关系：

| ZMusic | 循环按钮 | 随机按钮 |
|---|---|---|
| `ORDER`，且不是电台 | 列表循环 | 灭 |
| `ORDER`，电台 | 不循环 | 不可用 |
| `REPEAT_ONE` | 单曲循环 | 灭 |
| `SHUFFLE` | 不循环 | 亮 |

喜欢状态来自 `LikedPlaylistRepository.likeStatus` 和 `snapshot`，不只跟播放进度走。

实现：`ui/player/FoliaLandscapePlayer.kt` 持有 WebView 和桥；`ui/main/MainShell.kt` 在横屏且开关打开时挂上这页，并把上面的动作接到 `PlaybackViewModel` 和喜欢仓库。

---

## 歌曲墙

侧栏「歌曲墙」打开的是 Folia 的 `Lattice`（`PosterWall`）：当前队列铺成封面拼贴，不是等大方阵。一块是 12×8 格、12 张封面，格子有大有小，底格 128、缝 8。点一张就 `play` 到那个下标。点正在播的那张，暂停时会继续，不会把它暂停掉。放大后的卡片上有这张的播放控制和歌词。

同一份队列如果墙面形式是电台，或者当前就是私人漫游，会改成一圈卡片（`RadioWall`），不是这面拼贴。ZMusic 只打开队列墙，不打开探索页。

手指：

- 单指拖动平移。
- 双指捏合以两指中心缩放，大约 0.34 到 1.85 倍。放大跨过清晰度档位后，封面换成更清晰的一档。缩放过之后，转屏不会把倍数拉回默认。

捏合过程中变换层临时交给显卡缩放，松手后按最终倍数重画一次。平时不加 `will-change`：常驻会让缩小的墙按 1 倍栅格，Android 上会爆贴图。

墙盖住全屏时，底下的可视化舞台和底栏卸掉，节拍计算也停。墙本身的封面、阴影和入场动画不变。

---

## 关键文件

| 文件 | 职责 |
|---|---|
| `Android/folia/src/zmusic/player.tsx` | 播放页：舞台、底栏、歌曲墙，以及发给宿主的消息 |
| `Android/folia/src/components/app/lattice/` | 歌曲墙 |
| `Android/folia/src/components/wall/useWallPointerPan.ts` | 拖动和捏合 |
| `Android/app/build.gradle.kts` | `-Pfolia`、`buildFoliaPlayer`、`stageFoliaAssets` |
| `ui/player/FoliaLandscapePlayer.kt` | WebView、资源拦截、桥 |
| `ui/settings/FoliaSupportSettingsPage.kt` | 开关，默认关 |
| `data/FoliaSupportStore.kt` | 开关持久化 |
