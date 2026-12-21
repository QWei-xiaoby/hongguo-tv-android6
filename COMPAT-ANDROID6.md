# 兼容低安卓版本 / 修复极米 Z6X 播放失败

让 hongguo-tv 能在 **Android 6.0（API 23）** 的电视盒子上运行并正常播放。

- 目标设备：极米 Z6X（`XGIMI_TV` / `synsepalum_R`，MStar 平台，Android 6.0 / SDK 23，arm64 兼容 32 位）
- 上游版本：**1.3.23**（`versionCode 39`，`minSdk 24`）
- 本改动：`minSdk 23`，共 9 个文件、+75/-33 行（基于 1.3.18 适配，已合并上游 v1.3.19~v1.3.23）

## 背景

上游 `minSdk 24`，官方 APK 的 dex 是 037，Android 6 只认 035，直接安装报 `INSTALL_FAILED_OLDER_SDK`。
源码编译时又遇到一批 **编译期不报错、运行期才崩** 的 API 24+ 调用。
适配后能启动、能进首页，但播放页一直 `MediaPlayer 错误 what=-38`，整集播不了。

本分支解决这两件事：**装得上 + 播得动**。

## 改动清单

### 1. `app/build.gradle` — 降 minSdk

```gradle
buildToolsVersion '33.0.0'   // AGP 7.4.2 探测不到时需显式指定
minSdk 23                    // 原 24
```

> 配套说明：构建 **release** 版而非 debug。
> debug 版不压缩，方法数超 65K 被拆成 12 个 dex，lambda 合成类落在 secondary dex，
> Android 6 ART 跨 dex 引用会 `NoClassDefFoundError`。
> release 经 R8 压缩后是单 dex（dex 035），问题自然消失。

### 2. `ApkInstaller.java` — 去掉 `java.util.function.Predicate`

`java.util.function` 是 API 24 引入的。API 23 上 D8 desugar 出的
`ApkInstaller$Handoff$$ExternalSyntheticLambda1` 加载失败，
表现为 `NoClassDefFoundError`（debug 版报全名，release 版被 R8 混淆成 `h.b`）。

改法：自定义 `PermissionCheck` 接口 + 匿名内部类替代方法引用 `ApkInstaller::install` / `::canInstall`。

### 3. `LibraryRepository.java` — 三处 API 24+

| 原写法 | 问题 | 改为 |
|---|---|---|
| `java.util.function.Consumer<T>`（2 处签名） | API 24 | 自定义 `ResultConsumer<T>`，调用方 lambda 自动适配，无需改 |
| `registerDefaultNetworkCallback()` | API 24 | API 21 的 `registerNetworkCallback(NetworkRequest, callback)` |
| `Map.getOrDefault()` | API 24 | `get()` + null 判断 |

### 4. `DeviceIdentityMigration.java` — `computeIfAbsent`

`ConcurrentHashMap.computeIfAbsent` 是 Java 8 默认方法，API 24 才进 Android。
改用 `get()` + `putIfAbsent()` 等价实现。

> 注意：`mutex` 是 final 字段，必须 if/else 双分支一次赋值，
> 写成「先赋值再在 if 里二次赋值」会编译报错（可能已分配变量）。

### 5. `Api.java` — 三处 API 24+

| 原写法 | 问题 | 改为 |
|---|---|---|
| `Map.getOrDefault()`（2 处） | API 24 | `get()` + 三元 |
| `keySet().stream().collect(Collectors.joining("&"))` | `java.util.stream` 是 API 24 | `StringBuilder` 循环 |
| `String.join("&", pairs)` | API 26 | `android.text.TextUtils.join()` |

### 6. `PlayerActivity.java` — 修复播放失败 -38（关键）

`applySpeed()` 里的 `player.setPlaybackParams()` 在本机会导致起播失败。

实测时序：

```
onInfo 1005 (AUDIO_NOT_SUPPORTED)
onPrepared (dur=161045 正常)
setPlaybackParams        ← 罪魁
start() 成功（"播放中"）
约 30ms 后 onError what=-38 extra=0（INVALID_OPERATION）
```

去掉这段调用后同一文件播放完全正常（`onInfo what=3` = 视频开始渲染，截图确认画面）。

> **不能用 try/catch 兜住**——异常不在调用处抛出，播放器是在 `start()` 之后才崩的。
> 外面包一层 catch 只会在日志里留下一句"倍速设置失败"，播放照样挂。

当前实现保留方法签名，只打一条日志，倍速固定 1.0×。

## 关于音频：1005 只是警告，不是根因

排查时看到 `onInfo 1005 (AUDIO_NOT_SUPPORTED)` 和日志里
`ChannelConfig=17 / Decode Sample Rate(1) diff with Config Sample Rate(17)`，
一度判断是片源音频（HE-AACv2 / 22050Hz 单声道）不被 MStar 硬解支持。

**这个判断是错的。** 对照实验：

| 文件 | 结果 |
|---|---|
| 原始（HE-AACv2） | 系统播放器正常播放，**有声，声画同步** |
| ffmpeg 转 AAC-LC 44100 stereo | 同上 |
| ffmpeg remux（不重编码） | 同上 |
| 去掉音轨 | 同上 |
| **红果 App 播转码后文件** | **仍然 -38** |

极米自带播放器收到 1005 照样播（`onInfo 702` = 音频渲染开始），说明 1005 是警告不是致命错误。
红果播同一个转码文件仍失败，证明音频根本不是原因。

## 验证

设备实测（极米 Z6X）：

- 产物：单 dex、dex **035**、minSdk 23、包名 `cn.hongguo.tv`、so 含 `armeabi-v7a` + `arm64-v8a`
- 安装 `Success`
- 启动：进程存活、MainActivity 前台、无 FATAL
- 首页：导航栏 + 推荐大图 + 卡片墙完整渲染
- **播放**：PlayerActivity 前台、无 `MediaPlayer 错误`、`onInfo what=3`、画面正常渲染、自动连播正常

## 已知限制

- **倍速失效**：固定 1.0×。要恢复需换实现（自行控制音视频时钟），代价较大。
- **自签名**：构建用自签 keystore，与官方版签名不同。以后官方出新版，覆盖安装会报签名冲突，需先卸载。
- **构建环境**：本分支用 AGP 7.4.2 + Gradle 7.5 + JDK 17 编译（上游 README 写需 JDK 11，实测 JDK 17 正常）。
  release 构建需要 `keystore.properties`（不在 git 里），否则只能构建 debug。

## 复现构建

```bash
git clone https://github.com/dddmiku/hongguo-tv.git
cd hongguo-tv

# 1) 改 minSdk（见上方 build.gradle）
# 2) 准备 keystore
mkdir -p keystore
keytool -genkeypair -v -keystore keystore/hongguo-tv.jks -alias hongguo \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass <你的口令> -keypass <你的口令> \
  -dname "CN=hongguo-tv, O=yourname, C=CN"

cat > keystore.properties <<EOF
storeFile=keystore/hongguo-tv.jks
storePassword=<你的口令>
keyAlias=hongguo
keyPassword=<你的口令>
EOF

# 3) 编译
./gradlew :app:assembleRelease
```

需要 SDK 33 + build-tools 33.0.0。

## 排查方法论（供后来者参考）

这次踩的坑比改动本身更有价值：

1. **API 24+ 的 Java 8 库方法在 minSdk 23 上编译期不报错、运行期才 `NoSuchMethodError`**。
   必须主动 grep 一遍，别等崩溃逐个试：
   `java.util.function` / `getOrDefault` / `computeIfAbsent` / `stream()` / `String.join` / `registerDefaultNetworkCallback`

2. **R8 + lambda 合成类 + 老 ART 是雷区**。源码里的 `::` 方法引用在老设备上容易出问题，改匿名内部类最稳。

3. **dex 037 → 035 的正解不是转格式**，而是 `compileSdk` 保持 33 + `minSdk 23` + R8 压缩成单 dex，D8 自动出 035。

4. **`proguard-android-optimize.txt` 默认带 `-assumenosideeffects android.util.Log`**，会删掉所有 `Log.i/d/v`（`Log.e` 幸存）。
   排查期加的日志一行都看不到，会让人误判「代码没生效」。
   临时加 `-keepclassmembers` + `-dontoptimize` 放开，定位完记得恢复。

5. **logcat main 缓冲区默认只有 256KB**。错误刷屏会环形覆盖掉开头的关键日志，
   表现为「起播日志一行没有、只有错误在刷」——差点据此得出「代码不在运行的 APK 里」的错误结论。
   排查前先 `adb shell logcat -G 16M`，查完恢复 `logcat -G 256K`。

6. **多组对照实验比推理可靠**。「音频不支持」这条线索看起来证据充分（1005 + 解码器配置报错），
   但转码对照一做就推翻了。省掉这一步会往错误方向改半天。


---

## 合并上游 v1.3.19 ~ v1.3.23 后的补充（2026-12-21）

上游 8 个提交（v1.3.19~v1.3.23）引入了约 1.1 万行新代码，`minSdk` 仍是 24。
合并时 `Api.java` 有 3 处冲突（都是「上游新逻辑 + 我们的 API 23 降级」叠加），解决方式：
**保留上游逻辑，只把 API 24+ 调用换成兼容写法**。

### 上游新增代码里新出现的 API 24+（本次一并修掉）

| 文件 | 原写法 | 问题 | 改为 |
|---|---|---|---|
| `api/PlaybackV5.java` | `headers.keySet().stream().anyMatch(...)` | `java.util.stream` 是 API 24 | `for` 循环 |
| `ui/RankingsActivity.java` | `java.util.function.Consumer<FilterChoice>` | API 24 | 自定义 `FilterConsumer<T>` 接口（调用方 lambda 自动适配） |
| `cache/CatalogRepository.java` | `Comparator.comparingLong(File::lastModified)` | API 24（上游原有） | 匿名 `Comparator<File>` |

### 一个重要收获：上游 v1.3.19 修掉了「取流 200+空体」

v1.3.19 引入**便携 V5 播放签名器 + 新的 V5 原始 JSON 多模型接口**，正是为了修「`video_model` 返回 HTTP 200 但 body 0 字节」这个问题。
实测 1.3.23 在 Z6X 上：`v5MultiVideoModel <vid> code=0 tracks=5`，取流恢复正常，视频能播。

### 编译注意（本机环境）

- 内存紧张时（可用 < 2GB）Gradle 的 R8 阶段会 **JVM 崩溃**：`EXCEPTION_ACCESS_VIOLATION` in `C2 CompilerThread`。
  这是 JDK 17 C2 JIT 编译 R8 字节码的已知问题，加重试无用。
  解法：`-Dorg.gradle.jvmargs="-Xmx1024m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8"`（禁用 C2，用 C1）。
- 本机编译命令：
  ```bash
  export JAVA_HOME="E:/CodeV26/adbFast/tools/android-build/jdk-17.0.2"
  GRADLE="E:/CodeV26/adbFast/tools/android-build/sdk33/gradle-7.5/bin/gradle.bat"
  "$GRADLE" --stop
  "$GRADLE" :app:assembleRelease --no-daemon \
      -Dorg.gradle.jvmargs="-Xmx1024m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8" \
      -x lintVitalRelease
  ```
- 上游新增 `PrepareLicenseAssets` 任务（读取仓库根 `LICENSES/GPL-3.0-only.txt` 注入 assets），本地 clone 缺该文件会构建失败。

### 验证（1.3.23 装到 Z6X）

- 单 dex、dex 035、minSdk 23、包名 `cn.hongguo.tv`、`versionCode 39`
- 覆盖安装 `-r` 成功（同签名，数据保留，从 1.3.18 升到 1.3.23）
- 启动无 FATAL；播放页恢复上次进度正常播放（截图确认画面 + 进度推进）
- 日志：`v5MultiVideoModel ... code=0 tracks=5`、`播放中（续播）`、`倍速在当前设备上不可用，按 1.0× 播放`
