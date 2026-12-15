# 第三方组件、来源与许可说明

本文件记录红果客厅 TV（本仓库）相关第三方组件、随包原生库的来源与当前核实状态。它不是法律意见，也不对仓库中未列明部分的整体许可证作法律结论。

## 便携 V5 播放签名组件（GPL-3.0-only 衍生代码）

经来源复核，`app/src/main/java/cn/hongguo/tv/sign/` 下的 `Sm3.java`、`V5ProfileConstants.java`、`PortableV5Signer.java` 与 THL portable V5 参考实现高度对应，包含对应的算法结构、常量表与实现细节。本项目将其作为 **GPL-3.0-only 衍生组件**处理，不再声明为独立编写或未复制 GPL 源码。`app/src/main/java/cn/hongguo/tv/api/PlaybackV5.java` 及 `Api.java` 中将该签名器接入播放请求的适配代码随组件在同一 APK 中提供，按同一 GPL-3.0-only 口径处理；本说明不对仓库其他独立部分的许可证作法律结论。

### 上游来源、文件与版权归属

- 参考快照：`sunnysky123/hongguo-web`，commit `2957395f28118e6b5401dbfadc6f9ad98b566354`，文件 `server/src/core/thl-sign.js`（307,129 字节，SHA-256 `6b71fc626a28dec2f88f9601659e4bf163c21219166317eac481facd498d512a`），仓库地址：https://github.com/sunnysky123/hongguo-web 。
- 该文件头注明其内嵌的 `THL_PORTABLE_APP_BEGIN` 便携签名 IIFE 来自 `never88gone/THLRedGuo` 的 release/tag `official-source`：`hongguo.js`（2026-11-19，441,533 字节），发布地址：https://github.com/never88gone/THLRedGuo/releases/tag/official-source 。
- 同一文件头列出的上游同源项目：`jackotom/hongguo-drama` commit `84b6e88`、`N3urda/hongguoTV` commit `eea73e6`、`woshishiq1/drpys` commit `22261ad`。版权归上述上游项目的作者及其他贡献者所有；本地快照头未逐一列明个人版权人。
- 许可：**GPL-3.0-only**。`sunnysky123/hongguo-web` 外层仓库声明 MIT，但内嵌 `thl-sign.js` 的文件头明确标注 GPL-3.0-only；本项目对冲突按更严格的 GPL-3.0-only 处理。完整许可文本见 [`LICENSES/GPL-3.0-only.txt`](LICENSES/GPL-3.0-only.txt)（GNU GPL v3 标准文本，SHA-256 `3972dc9744f6499f0f9b2dbf76696f2ae7ad8af9b23dde66d6af86c9dfb36986`）。

### 修改、对应源码与构建

本项目于 2026-12-15 将参考实现改写为纯 Java 8，适配 Android/TV 的包名、随机数/摘要接口、播放请求接入与离线测试。完整对应源码位于本公开仓库：

- `app/src/main/java/cn/hongguo/tv/sign/Sm3.java`
- `app/src/main/java/cn/hongguo/tv/sign/V5ProfileConstants.java`
- `app/src/main/java/cn/hongguo/tv/sign/PortableV5Signer.java`
- `app/src/main/java/cn/hongguo/tv/api/PlaybackV5.java` 及 `Api.java` 中调用上述签名器的适配代码
- `app/src/test/java/cn/hongguo/tv/sign/` 与 `app/src/test/java/cn/hongguo/tv/api/PlaybackV5Test.java`

对应发布版本的源码以 GitHub Release 指向的提交或 tag 为准：https://github.com/dddmiku/hongguo-tv 。构建脚本为仓库根目录的 Gradle 配置：`gradle :app:assembleRelease` 生成正式 APK，`gradle :app:assembleDebug` 生成调试包；Gradle 直接从上述源码编译，不依赖预编译或运行期下载的 V5 签名器实现。TV 侧与 `hongguo-desktop` 仓库 `native/sign/src/com/hongguo/sign/` 的 V5 实现保持同一 GPL-3.0-only 基线（包名适配为 `cn.hongguo.tv.sign`）。

整体仓库的许可证选择、与 V5 组件组合后的分发义务，以及上游“外层 MIT / 内嵌 GPL-3.0-only”声明的最终解释，仍需项目权利人和专业法律意见确认。本文件仅记录已知来源与当前分发口径，不构成法律意见，也不构成对整个仓库许可证的保证。

## 其他第三方组件与随包原生库

- **JNA 5.13.0**（`net.java.dev.jna:jna:5.13.0`）：Maven POM 声明双许可 **LGPL-2.1-or-later** 或 **Apache-2.0**。当前 APK 随 JAR 带入 `META-INF/AL2.0`、`META-INF/LGPL2.1` 与 `META-INF/LICENSE`。从二进制中的 JNI 导出和构建路径判断，`libhongguo_jnidispatch.so` 是 JNA `libjnidispatch.so` 改名随包的原生分发库；发布前应核对具体构建版本与摘要，并保留相应许可通知。
- **`libhongguo_signer.so`**：与 PC 运行时中的官方国内 SDK 原生库同字节（ARM64 对应 `libmetasec_ml.so`），属于上游专有组件，再分发许可尚未核实；摘要校验只用于完整性验证，不构成许可授予。
- **`libEncryptor.so`**：与 PC 注册编码器组件同字节（ARM64 对应官方 7.4.7.32 APK 的独立成员）；属于上游专有组件，再分发许可尚未核实。其余 ABI 的来源与许可仍需发布前核对。
- **`libc++_shared.so`**：随 64 位 ARM 包提供的 Android NDK C++ 运行时库；当前仓库尚未记录生成它的 NDK 版本及完整随附通知，发布前需要补齐。

## 参考项目（仅行为与兼容性对照，未随包分发）

`yangbin1322/hongguo-player`（https://github.com/yangbin1322/hongguo-player ）是公开仓库，但未声明 LICENSE，且 README 说明仅发布安装包、不包含源代码。本项目仅对照其公开行为与协议兼容性进行验证；未复制、修改或随包分发其代码、二进制、图标或其它资源。作为对照的本地 Windows x64 `v1.2.37` 文件为 `hongguo-v1.2.37-windows-amd64.exe`，33,005,056 字节，SHA-256 `1b139ffd28b34c71574721db0539a71e956bc9867f71faa00ac8b323fecc0297`。此处提及不构成对该第三方软件的再分发或再许可。
