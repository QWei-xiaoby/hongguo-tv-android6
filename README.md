# 红果客厅 TV · Android 6 兼容版

给 **Android 6.0（API 23）** 及以上的电视盒子 / 投影仪使用的短剧播放器。墨蓝与暖金界面，支持遥控器和触屏操作，可以挑剧、选集、切季、查看历史与追剧。

本仓库是 [dddmiku/hongguo-tv](https://github.com/dddmiku/hongguo-tv) 的 fork，在上游 **1.3.23**（`versionCode 39`）基础上增加 Android 6 兼容支持。

**[下载安装包](https://github.com/QWei-xiaoby/hongguo-tv-android6/releases/latest)** · [详细适配说明](COMPAT-ANDROID6.md) · [上游项目](https://github.com/dddmiku/hongguo-tv)

## 这个 fork 改了什么

上游 `minSdk 24`，官方 APK 的 dex 是 037，而 Android 6 只认 035，直接安装会报 `INSTALL_FAILED_OLDER_SDK`。本 fork 把 `minSdk` 降到 **23**，并修掉一批「编译期不报错、运行期才崩」的 API 24+ 调用和一处设备播放问题：

- `minSdk 24 → 23`，release 单 dex（dex 035）
- 替换 API 24+ 的 Java 库调用：`java.util.function.Predicate/Consumer`、`Map.getOrDefault`、`ConcurrentHashMap.computeIfAbsent`、`java.util.stream`、`String.join`、`registerDefaultNetworkCallback`、`Comparator.comparingLong`
- 修复 `PlayerActivity.applySpeed()`：在 MStar 定制 ROM 上调用 `setPlaybackParams()` 会让 MediaPlayer 在 `start()` 之后立刻抛 `-38`，导致整集无法播放

共 9 个文件、+75/-33 行，改动集中在适配层，不涉及业务逻辑。

## 兼容性说明

| 项目 | 说明 |
|---|---|
| 目标设备 | 极米 Z6X（`XGIMI_TV` / `synsepalum_R`，MStar 平台，Android 6.0 / SDK 23）实测通过 |
| 最低系统 | Android 6.0（API 23） |
| 架构 | 包含 `arm64-v8a` 与 `armeabi-v7a` |
| 包名 | `cn.hongguo.tv`（与上游一致） |
| 签名 | **自签名** —— 与上游官方签名不同，安装时如提示签名冲突需先卸载旧版 |

## 已知限制

- **倍速功能不可用**，固定 1.0×。Android 6 + MStar ROM 上 `setPlaybackParams()` 会导致起播失败（`-38`），只能关掉。
- 自签名，无法直接覆盖安装上游官方包；如需从官方版切换过来，请先卸载（会丢失本地历史，账号数据在云端不受影响）。

## 功能

与本 fork 基于的上游版本一致：

- 墨蓝与暖金的大屏界面，提供精选、片库、排行、追剧、历史和搜索入口。
- 精选与片库支持刷新、分页和筛选；网格随窗口宽度调整列数。
- 搜索使用紧凑多列结果，支持遥控器跨行焦点、输入框编辑、空结果改词和失败重试。
- 剧集详情展示简介、全部季和真实总集数；可切换季、直接选集、追剧或继续观看，加载失败时可重试。
- 播放器支持暂停、快进、快退、选集、全部季、清晰度、画面比例和自动连播（本 fork 倍速固定 1.0×，见上方限制）。
- 下一集支持提前准备和自动切换；返回或应用恢复后可继续当前季、集数、位置和设置。
- 支持手机扫码登录和验证码登录；扫码成功后同步账号、历史与追剧数据。
- 观看历史按账号隔离并保存在本机 SQLite，支持按时间分组、搜索、筛选和分页。

## 安装与更新

从 [Releases](https://github.com/QWei-xiaoby/hongguo-tv-android6/releases) 下载安装包，覆盖安装即可，不要先卸载或清除应用数据（相同版本线内）。

上游项目的完整说明、遥控器操作与账号文档见 [dddmiku/hongguo-tv](https://github.com/dddmiku/hongguo-tv)。

## 构建

需要 **JDK 17**、**Gradle 7.5** 和 **Android SDK 33**（`compileSdk 33` + `buildToolsVersion '33.0.0'`）。

```bash
# release 构建需要 keystore.properties 与 keystore/hongguo-tv.jks（不在仓库内）
./gradlew :app:assembleRelease
```

> 若本机内存紧张（可用 < 2GB），Gradle 的 R8 阶段可能因 JDK 17 C2 JIT 崩溃（`EXCEPTION_ACCESS_VIOLATION`），
> 加上 `-Dorg.gradle.jvmargs="-Xmx1024m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8"` 即可绕过。

产物位于 `app/build/outputs/apk/release/hongguo-tv-<版本>.apk`。

## 与上游同步

```bash
git remote add upstream https://github.com/dddmiku/hongguo-tv.git   # 若尚未添加
git fetch upstream
git merge upstream/main
```

上游更新后若有新的 API 24+ 调用（或 `minSdk` 再次变动），按 [COMPAT-ANDROID6.md](COMPAT-ANDROID6.md) 里列出的规则逐个替换即可。

## 许可

继承上游仓库的许可与声明。
