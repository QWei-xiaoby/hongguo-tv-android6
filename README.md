# 红果客厅 TV

给 Android TV 和电视盒子的短剧播放器。墨蓝与暖金界面，支持遥控器和触屏操作，可以挑剧、选集、切季、查看历史与追剧。

**[下载 TV 安装包](https://github.com/dddmiku/hongguo-tv/releases/latest)** · [遥控器操作](#遥控器操作) · [问题反馈](https://github.com/dddmiku/hongguo-tv/issues) · [电脑版](https://github.com/dddmiku/hongguo-desktop)

## 界面预览

精选首页以紧凑主推开场，同时展示更多热播与上新；也可以用遥控器进入片库，按体裁、题材和排序筛选。搜索结果、剧集详情和播放器选集采用适合大屏的紧凑网格。

[![红果客厅 TV 精选首页](docs/screenshots/home.png)](docs/screenshots/home.png)

<table>
  <tr>
    <td width="50%" align="center"><a href="docs/screenshots/playback.webp"><img src="docs/screenshots/playback.webp" alt="TV 播放页与遥控器操作提示" width="450"></a><br><strong>大屏播放，遥控器掌控</strong><br>暂停、快进退、画质与选集</td>
    <td width="50%" align="center"><a href="docs/screenshots/details.webp"><img src="docs/screenshots/details.webp" alt="剧集海报、剧情简介和选集入口" width="450"></a><br><strong>先看简介，再挑一集</strong><br>剧集详情、直接播放与追剧</td>
  </tr>
</table>

点击图片可查看原图。

## 功能

- 墨蓝与暖金的大屏界面，提供精选、片库、排行、追剧、历史和搜索入口。
- 精选与片库支持刷新、分页和筛选；片库体裁、排序与刷新工具集中展示，网格随窗口宽度调整列数。
- 搜索使用紧凑多列结果，支持遥控器跨行焦点、输入框编辑、空结果改词和失败重试。
- 剧集详情展示简介、全部季和真实总集数；可切换季、直接选集、追剧或继续观看，加载失败时可重试。
- 播放器支持暂停、快进、快退、选集、全部季、清晰度、倍速、画面比例和自动连播。快捷设置从画面底部展开，不暂停当前画面。
- 下一集支持提前准备和自动切换；返回或应用恢复后可继续当前季、集数、位置和设置。
- 支持手机扫码登录和验证码登录；扫码成功后同步账号、历史与追剧数据。
- 观看历史按账号隔离并保存在本机 SQLite，支持按时间分组、搜索、筛选和分页，不按固定条数删除。未登录或断网时保留本地记录，联网后按账号同步。

## 安装与更新

安装包发布在 [Releases](https://github.com/dddmiku/hongguo-tv/releases)，问题反馈在 [Issues](https://github.com/dddmiku/hongguo-tv/issues)。PC 客户端独立维护于 [hongguo-desktop](https://github.com/dddmiku/hongguo-desktop)。

请直接覆盖安装新版，不要先卸载或清除应用数据；账号、观看历史、追剧、收藏和设置会保留。安装包同时包含 ARM64 与 ARM32 的本地组件，实际运行架构由设备和系统决定。

客户端会检查新版本，并在本机校验下载安装包的大小与 SHA-256。

## 遥控器操作

- 普通播放：确定键暂停或继续，左右键快进或快退 10 秒，上键或菜单键打开底部快捷设置，下键打开选集。
- 快捷设置：左右键切换功能，确定键展开并选择档位；返回键先收起选项，再收起快捷条回到画面。
- 清晰度选项表示目标上限，实际清晰度取决于片源和本机解码能力；当前档位和已选项会明确标识。
- 支持遥控器与触屏操作；遥控器方向键切换焦点，确定键选择，返回键逐级返回。
- 短于 5 秒的播放位置也会保存；退出播放器前会立即写入本机进度。

## 账号与数据

账号页支持手机红果短剧 App 扫码登录，也保留验证码登录。二维码到期可刷新，取消、返回或切换账号后不会继续使用旧扫码结果。

观看进度先保存在本机，再同步到账号；跨设备观看或回看时按最近观看时间更新，切换账号后各账号的片库和历史保持独立。

## 构建

需要 JDK 11、Gradle 7.5 和 Android SDK 33。工程使用纯 Java 与系统 View，JNA 是第三方 Java 运行依赖。

```powershell
gradle :app:assembleRelease
```

Gradle 产物位于 `app/build/outputs/apk/release/hongguo-tv-<版本>.apk`。正式签名使用本机 `keystore.properties` 和 `keystore/hongguo-tv.jks`，两者均不进入源码仓库。

安装包、入口图标和 TV banner 使用 PNG。LEANBACK_LAUNCHER 与 LAUNCHER 保持独立 intent-filter；签名上下文由 Application 统一初始化，直接启动账号、历史或播放器也可使用。

仓库包含 GitHub Actions 工作流，用于检查发布合同并构建隔离 QA 包。正式发布继续使用维护者保存的原签名密钥。

## 验证

```powershell
gradle :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
python tools/verify-player-lifecycle.py --install --full
python tools/verify-tv-experience.py --install
python tools/verify-seasons.py --install
python tools/verify-seasons.py --details
python tools/verify-seasons.py --live
python -m unittest discover -s tools -p test_publish.py
```

`.qa` 使用独立应用 ID 和数据，不操作已安装正式版的账号。验证入口覆盖 SQLite 历史分页、搜索、账号隔离、进度冲突、过期确认、删除隐藏、遥控器焦点、真实内容读取、解码播放、暂停与精确续播。

季测试分为受控播放器集成、真实详情与真实解码续季三个入口，运行前会自动将媒体音量设为零。真实解码测试要求独立 `.qa` 未登录，并核对旧季进度归属。测试报告写入 `_work/`；具体实现与边界见 `docs/architecture.md` 与 `docs/verification.md`。

## 发布

从构建验收记录取得正式包路径、SHA-256 和构建时的 40 位 Git 提交号，填入 `$apk`、`$sha256`、`$commit`，先在干净源码树执行离线预检：

```powershell
python tools/publish.py --check --apk $apk --sha256 $sha256 --source-commit $commit
```

预检会核对提交号、APK 摘要、包名、版本、调试标志和原签名证书。安装包内 `assets/device.json` 必须是未注册标记；两套 ARM 架构都检查设备初始化和 JNI 所需本地库，64 位额外检查 `libc++_shared.so`。预检不读取发布凭据，也不访问 GitHub。

完成设备验收并推送对应源码后，使用相同参数去掉 `--check` 发布。发布器先创建草稿，核对资产大小和 SHA-256 后再公开；已公开版本不替换资产，需要修复时递增版本号。
