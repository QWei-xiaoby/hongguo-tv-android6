# 红果客厅 TV

给 Android TV 和电视盒子的短剧播放器。墨蓝与暖金界面，遥控器就能挑剧、选集、切季和继续上次的故事。

**[下载 TV 安装包](https://github.com/dddmiku/hongguo-tv/releases/latest)** · [遥控器操作](#遥控器操作) · [问题反馈](https://github.com/dddmiku/hongguo-tv/issues) · [电脑版](https://github.com/dddmiku/hongguo-desktop)

**1.3.19（versionCode 35）：当前播放接口、便携 V5 签名与身份迁移**

播放模型优先使用当前可用的 V5 原始 JSON 多模型接口，批量 player bucket、单视频模型和 `video_tab` 已签名接口继续作为兼容回退；所有路径只接受当前请求的精确视频 ID，签名结果在发送前校验 URL、查询顺序、时间戳、摘要与安全头。本机设备身份按安装执行一次性 revision 1→2 平滑迁移，每安装仅执行一次；迁移提交前保留旧身份，提交成功后覆盖及跨版本更新复用同一记录，账号、历史、追剧、收藏和设置不清空。迁移窗口内搜索与播放只使用已提交的新身份，未就绪时提示重试，不借用旧身份或官网备用接口；账号与详情读取保持可用。新增/接入便携 V5 播放签名组件；该组件包含按 GPL-3.0-only 处理的 THL portable 参考实现衍生代码，来源、对应源码和完整许可文本见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 与 [LICENSES/GPL-3.0-only.txt](LICENSES/GPL-3.0-only.txt)。

**1.3.18：多列找剧，底部快捷设置**

搜索结果和系列剧排行榜一样采用紧凑卡片，常规电视一排三部，窄窗口自动减少列数。标题、集数和观看进度都保留；左右在同排移动，上下按列切换，首排上键回到搜索。输入法弹出或窗口变化不会重查结果。

播放时按上键/菜单键打开底部快捷条，用左右选择画质、倍速、画面或连播，再按确定直接选择目标档位；当前选项明确标为“已选”。设置不暂停画面、不压暗全屏，返回键先收起选项再收起快捷条，不误退出播放。选集、全部季和追剧入口仍保留。

**1.3.17（versionCode 33）：设备初始化与搜索修复**

安装包已补齐 64 位和 32 位 ARM 的独立设备注册组件，按实际进程位数选择对应 JNI 宿主并校验 native 文件。修复精简 User-Agent 导致视频模型接口返回空正文的问题；ARM64 模拟器已完成真实设备提交、接口读取与搜索进入播放。ARM32 的编码/库/JVM 对照通过，但本轮 MuMu 15 不支持 32 位应用且未安装 Android 12 引擎，**没有 ARM32 Android 运行时或实体电视验收**。

各安装独立保存设备数据，不再随包分发共享身份。迁移成功后，直接更新与跳版更新都复用已提交记录，不随应用版本重新注册；尚未完成时保留候选、账号、历史、追剧和设置。请直接覆盖安装，不要卸载或清除数据。真实短信/MFA、既有用户账号的覆盖更新及云端写入验收不以匿名测试替代。

## 界面预览

精选首页，大海报、大卡片，用遥控器左右挑一部想看的剧。

[![红果客厅 TV 精选首页](docs/screenshots/home.png)](docs/screenshots/home.png)

<table>
  <tr>
    <td width="50%" align="center"><a href="docs/screenshots/playback.webp"><img src="docs/screenshots/playback.webp" alt="TV 播放页与遥控器操作提示" width="450"></a><br><strong>大屏播放，遥控器掌控</strong><br>暂停、快进退、画质与选集</td>
    <td width="50%" align="center"><a href="docs/screenshots/details.webp"><img src="docs/screenshots/details.webp" alt="剧集海报、剧情简介和选集入口" width="450"></a><br><strong>先看简介，再挑一集</strong><br>剧集详情、直接播放与追剧</td>
  </tr>
</table>

点击图片可查看原图。

## 安装与使用

独立 TV 源码与更新仓库：[dddmiku/hongguo-tv](https://github.com/dddmiku/hongguo-tv)。安装包在 [Releases](https://github.com/dddmiku/hongguo-tv/releases)，问题反馈在 [Issues](https://github.com/dddmiku/hongguo-tv/issues)。PC 独立维护于 [hongguo-desktop](https://github.com/dddmiku/hongguo-desktop)。

旧混合发布仓库 `hongguo-desktop-releases` 自 **2026 年 11 月 7 日**起停止维护。TV 从 1.1.3 起直接读取本仓库更新清单，继续使用原包名和签名。请覆盖安装新版，账号、历史、追剧和设置会保留，不需要先卸载。详见 [迁移说明](docs/migration.md)。

安装包不分发共享设备身份。每次安装在本机单独保存设备数据。迁移成功后，后续覆盖更新和跨版本更新都会复用该记录。初始化不可用时，客户端保留待处理状态和已有账号、历史、追剧及设置，不会消耗新的初始化尝试次数。已有可用身份仍可从本机读取。请勿卸载或清除应用数据。

1.3.17 改善搜索结果展示。主要来源暂时不可用时，可显示经过详情核对的建议，并标明来源和数量上限。未能确认全部季时，仍可以查看已确认的季并手动刷新。观看历史只同步了一部分时，本机继续保留尚未确认的进度。

1.3.3 支持首页按确定直接续看。遥控器搜索自动落焦，失败可重试，空结果可直接改词。长按确定只切换一次播放状态。

1.3.1 改善后续剧集的播放恢复。该历史版本只提供 ARM64 安装包。

新版采用墨蓝与暖金主题，精选、片库、追剧、历史和搜索有独立入口。精选突出一部作品，首屏保留更多片单；片库支持真实体裁与题材筛选、排序和翻页。遥控器左右在行内移动、上下跨行，返回时保留页面与焦点。剧集详情支持直接续播、从第一集看和任意选集。

1.3.0 增加全部季概览。打开剧集详情，可看到同系列各季标题、总集数及当前季，遥控器直接切换季详情；播放时按上键打开设置，选择“全部季”即可从指定季首集播放。总集数读取真实剧集详情，季概览加载失败可重试，当前季仍可选集播放。

开启自动连播后，最后三集查询关联，最后一集提前缓存下一季首集，播完后自动进入下一季。自动续季要求官方同系列关联、连续季号与可播首集；仅标题相似或关联不明确时由用户手动选择。切季保留画质、倍速和画面模式，各季分别保存历史与追剧状态；暂停、快进退、返回和换号会取消旧续播请求。手动选择剧集优先准备当前内容，播放器被系统重建后恢复当前季、集数和位置，换号后不会继承旧账号播放。

1.2.0 增加手机红果短剧 App 扫码登录：账号页选择“扫码登录”，手机进入“我的 → 右上角菜单 → 工具 → 扫一扫”，扫描电视二维码并确认。验证码登录继续保留。二维码到期可刷新，取消、返回或换号会丢弃旧扫码；只有手机账号、历史和收藏均可读取后才保存登录态。扫码协议与验证边界见 [扫码说明](docs/2026-11-09_协议-TV扫码登录-report.md)。

完整历史使用账号隔离的 SQLite，保留真实集数、毫秒位置、观看时间及作品元数据，不按 30/100 条删除。界面每页 24 条，可检索所有历史；云端逐页读取，本机已有记录先显示，失败和断网不清空。旧版没有日期的记录标注“观看时间未知”，不会伪造当天时间。

进度先落本机，后台补传历史与独立续播两份记录；两份都成功才确认。重试保护手机更新的真实观看时间，用户回看较低集数也按最近观看处理。账号切换保留各自片库，上传确认不会清除之后的新进度。

## 遥控器操作

普通播放：确定暂停/继续，左右快进退10秒，上键或菜单键打开底部快捷设置，下键选集。快捷条：左右选功能，确定展开直接选项；返回先收选项、再回画面，关闭后恢复原播放按键。选项有已选提示；画质是目标上限，实际清晰度还取决于片源和本机解码能力。全部季、画质、倍速、比例、自动连播和追剧均可遥控。短于五秒的位置也精确保留，退出前立即保存。

## 构建

需要 JDK 11、Gradle 7.5、Android SDK 33。工程使用纯 Java 与系统 View，仅 JNA 是第三方 Java 运行依赖。

仓库自带 GitHub Actions，检查独立发布合同并构建隔离 QA 包；正式发布继续使用维护者保存的原签名密钥。

```powershell
gradle :app:assembleRelease
```

Gradle 产物在 `app/build/outputs/apk/release/hongguo-tv-<版本>.apk`。正式签名使用本机 `keystore.properties` 和 `keystore/hongguo-tv.jks`，均排除在源码仓库之外。请覆盖安装，不要先卸载旧版。

安装包、入口图标和 TV banner 必须是 PNG；系统安装器不能使用固有尺寸无效的 shape 图标。LEANBACK_LAUNCHER 与 LAUNCHER 保持独立 intent-filter。签名上下文由 Application 统一初始化，直接启动账号、历史或播放器也可使用。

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

`.qa` 使用独立应用 ID 与数据，不操作已安装正式版的账号。设备测试包含真实 SQLite 1500 条分页、搜索、账号隔离、进度冲突、过期确认、删除隐藏，以及真实内容、遥控器焦点、解码播放、暂停与精确续播。新增返回首页、历史、追剧时的延迟取流失败回归、空剧集退出和九轮实际解码返回验收。单独复现生命周期用 `python tools/verify-player-lifecycle.py --install`；报告只覆盖写到 `_work/crash-qa/`。

季测试分为受控播放器集成、真实详情与真实解码续季三个入口，运行前自动将媒体音量设为零。真实解码测试要求独立 `.qa` 未登录，使用多季作品验证从季末自动进入下一季首集，并核对旧季进度归属；受控测试通过不等于真实媒体解码通过。报告固定写入 `_work/season-device/`，本轮结果和设备范围见 [验收记录](docs/verification.md)。

1.3.0 已通过 63 项 JVM 测试、4 项发布合同和 31 项静音设备测试，包含真实自动续季与播放器重建后恢复第二季。原签名覆盖安装保留已登录账号、1419 条完整历史、3 部收藏和设置，设备实际安装包与正式构建字节一致。

1.3.19 的自动测试规模、已确认实现事实及仍待主控最终填写/执行的源文件扫描、APK 构建/签名、ARM32/ARM64 设备与实体电视验收见 [验收记录](docs/verification.md)；未运行项不记为已验证。

## 许可、来源与兼容性说明

新增/接入便携 V5 播放签名组件；该组件包含按 GPL-3.0-only 处理的 THL portable 参考实现衍生代码，来源、对应源码与完整许可文本见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 和 [LICENSES/GPL-3.0-only.txt](LICENSES/GPL-3.0-only.txt)。

兼容性验证参考了第三方客户端 `yangbin1322/hongguo-player` 的公开行为；该仓库未声明 LICENSE，且只发布安装包、不含源代码。本项目未复制、修改或随包分发其代码、二进制、图标或其它资源。行为对照文件：`hongguo-v1.2.37-windows-amd64.exe`（Windows x64，33,005,056 字节，SHA-256 `1b139ffd28b34c71574721db0539a71e956bc9867f71faa00ac8b323fecc0297`），仅用于公开行为与协议兼容性验证，不随本项目分发。

## 发布

从同一份构建验收记录取出正式包路径、SHA-256 和构建时的 40 位 Git 提交号，分别填入 `$apk`、`$sha256` 和 `$commit`。先在对应的干净源码树执行离线预检。

```powershell
python tools/publish.py --check --apk $apk --sha256 $sha256 --source-commit $commit
```

预检核对提交号、APK 摘要、包名、版本、调试标志和原签名证书。安装包内 `assets/device.json` 必须是未注册标记。两套 ARM 架构都检查设备初始化和 JNI 所需的本地库，64 位额外检查 `libc++_shared.so`。预检不会读取发布凭据或访问 GitHub。设备迁移和播放仍需在设备上验收。

预检通过、完成设备验收并推送对应源码后，使用相同参数去掉 `--check` 执行发布。TV Release 标签为 `v<版本>`，安装资产使用 `hongguo-tv-<版本>.APK`。发布器先上传草稿并核对资产大小和 SHA-256，再公开。已公开版本不替换资产。发现修复应递增版本号。

更新清单只发布本仓库的 `platforms.android-tv` 与 TV 版本，无需读取 PC 版本或旧仓库；PC 与 TV 各自拥有源码、发行包、更新清单与版本线。旧仓库保留一份最终迁移清单，供旧安装读取，后续常规发布不再写入旧仓库。

源码与验证边界见 `docs/architecture.md`、`docs/verification.md`。
