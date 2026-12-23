# 仓库地图

本仓库（<https://github.com/FreneticWind60/ChunkBridge>）是 ChunkBridge SDK：一个把 Minecraft 世界在
Java 版与基岩版之间互转的安卓引擎库，宿主应用通过 Maven 产物（或 Gradle `includeBuild` 复合构建）引用。
根 Gradle 工程名 `ChunkBridgeSDK`（`settings.gradle.kts`），包含 `:api` `:engine` `:library` `:sample`
四个模块。

## 顶层结构

| 路径 | 职责 |
| --- | --- |
| `api/` | 转换契约模块，发布为 `com.frenetic.chunkbridge:api`（纯 Java JAR）。 |
| `engine/` | 裁剪版 Chunker 引擎，R8 打包成 dex，不发布。 |
| `library/` | 公开 SDK（Android AAR），发布为 `com.frenetic.chunkbridge:chunkbridge`。 |
| `sample/` | 极简宿主示例应用，用于手动验证。 |
| `docs/` | SDK 文档（见文末索引）。 |
| `local-worlds/` | 开发用本地测试存档，整个目录被 `.gitignore` 忽略，不进 git。 |
| `build.gradle.kts` | 根构建：AGP 9.4.1，统一 `group = com.frenetic.chunkbridge`，版本取 `SDK_VERSION` 属性。 |
| `settings.gradle.kts` | 仅 include 上述四个模块；仓库 google()/mavenCentral()。 |
| `gradle.properties` | `SDK_VERSION=1.0.5`（library 与 api 共用；引擎版本独立、运行时上报）。 |
| `gradle/`、`gradlew(.bat)` | Gradle wrapper。 |
| `LICENSE`（MIT）、`LICENSE-APACHE-2.0` | 许可文本。 |
| `THIRD-PARTY.md` | 第三方组件清单（Chunker MIT、Arcana Apache-2.0 等）。 |
| `README.md` | 项目说明与文档索引。 |

仓库**不含任何签名材料**（无 `*.keystore` / `*.jks` 文件）：SDK 只产出 AAR/JAR，签名属于宿主应用的事。

## api/

`api/src/main/java/com/frenetic/litechunk/api/` — 宿主类加载器先加载的契约，约 10 个类：

- `ChunkerEngine` — 引擎接口（转换、检测的契约入口），由引擎 dex 实现并在挂载前必须已存在。
- `ConversionOptions` — 转换参数（实体开关等）。
- `Detection` — 检测结果值类型。
- `FormatGroup` / `FormatVersion` — 支持的版本目录（如 `JAVA`、`BEDROCK_1.26.60`）。
- `LevelInfo` / `LevelField` / `LevelNote` — `level.dat` 读写的返回结构（字段、提示）。
- `ProgressListener` — 进度回调。

## engine/

- `engine/src/main/java/com/hivemc/chunker/` — 上游 Chunker 的**裁剪版**源码（约 983 个 Java 文件），
  仅保留 `conversion`、`mapping`、`nbt`、`pruning`、`resolver`、`scheduling`、`util` 七个包；
  上游的 CLI、桌面输出等部分未随裁剪版携带。上游为 Hive Games Chunker（1.22.1），许可见 `engine/LICENSE-CHUNKER`。
- `engine/src/main/java/com/frenetic/litechunk/` — 本仓库自有的引擎层代码：
  - `engine/EngineImpl.java` — `ChunkerEngine` 实现，SDK 与引擎的接缝。
  - `engine/LevelEditor.java` — `level.dat` 读取/写入（键白名单）。
  - `engine/Res.java` — 引擎内嵌资源（映射表、字体宽度等）的加载。
  - `engine/EngineCli.java` — 桌面 JVM 诊断入口（512 MB 堆上限，模拟 Android `largeHeap`）。
  - `compat/Color.java`、`compat/Types.java` — 替换上游对 `java.awt` 类型的引用（Android 无 AWT）。
  - `commands/ParticleCommand.java`、`ParticleIds.java` — 粒子指令跨版本重写。
  - `entities/`（约 20 个文件）— 实体转换二次 pass：`EngineEntities`、`EntityConversionPass`、
    `BedrockToJava`、`ArmorStandPoses`、`EntityTrades`、`EntityVariants`、`JavaRegionReader` 等。
- `engine/src/main/java/org/iq80/leveldb/` — leveldb 的 **Android 替换实现**：
  `fileenv/ByteBufferSupport.java`、`util/ZLib.java`（打包时会剔除依赖 jar 里的桌面版同名类，见下）。
- `engine/engine.pro` — R8 规则：不混淆不优化；保留 `com.frenetic.litechunk.engine.**`、
  `com.hivemc.chunker.**`、`org.iq80.leveldb.**`、`net.jpountz.**`；保留 Gson 反射目标、
  `TypeToken` 子类的 Signature 属性。
- `engine/build.gradle.kts` — 关键任务：
  - `engineDex`：R8 以 `--min-api 27` 打 dex，剔除 leveldb jar 的 `ByteBufferSupport`/`ZLib` 后重打包，
    校验 dex 不含 `VarHandleAtomicHelper`（Guava 固定 33.4.0-jre），产物
    `build/generated/engineAssets/chunkbridge/engine.jar`。
  - `dumpFormats`：`FormatDump` 从引擎真实 `EncodingType` 表生成 `build/generated/engineFormats/chunkbridge/formats.json`。
  - 桌面验证任务：`smokeTest`、`roundTrip`、`levelTest`、`particleSmoke`、`reverseSmoke`、`poseSmoke`、
    `blockEntityDump`、`metadataCheck`、`actorDump`、`actorDiff`、`javaActorDump`、`engineCli`。
- `engine/src/test/java/com/frenetic/litechunk/` — 上述验证任务对应的 main 类（13 个），
  含 `tools/FormatDump.java`。
- 依赖：Guava 33.4.0-jre（固定）、gson、fastutil、lz4、`com.hivemc.leveldb:leveldb(-api):1.1.0`。

## library/

`library/src/main/java/` 三部分：

**门面 `com.frenetic.litechunk.sdk`（公开 API）**

- `ChunkBridge.java` — SDK 单例门面：`initialize` / `formats` / `detect` / `convert` / `inspectLevel` / `applyLevel`。
- `ConversionRequest` / `ConversionHandle` / `ConversionResult` — 请求构建、取消句柄、结果。
- `ConversionCallback` / `DetectionCallback` / `LevelCallback` — 各异步回调。
- `DetectionResult` — 检测结果（edition 标签、版本）。
- `FormatCatalog` / `FormatGroup` / `FormatVersion` — 从 `formats.json` 资产读取的版本目录。
- `Stage` — 转换阶段（`TERRAIN`/`ENTITIES`/`COMPACT`/`FINISH`/`UNKNOWN`）。
- `ErrorCode` / `ChunkBridgeException` — 类型化错误码与异常。
- `ChineseArchive` — 中国版基岩存档的检测/解密/加密（普通 XOR `0x80`；`0x90` 仅识别）。

**内部实现 `com.frenetic.litechunk.sdk.internal`**

- `SdkConversionService.java` — `:chunkbridge` 前台服务（`dataSync`），一次一个转换。
- `EngineProvider.java` — 从 AAR 资产解出 `engine.jar` 并以 `DexClassLoader` 挂载引擎。
- `Protocol.java` — 宿主进程与服务进程间的请求/应答协议。
- `LevelBundle.java` — `LevelInfo` 的 `Bundle` 跨进程载体（`api` 是纯 Java 库，不能用 `Parcelable`）。
- `MemoryPlan.java` — 依设备内存（含 `leanMode`）规划引擎缓冲。
- `Container.java` — 压缩包魔数识别（zip/mcworld/tar/gz 等）。
- `Worlds.java` — 在解压结果中定位世界根目录（`level.dat` / 基岩 `db/`）。
- `WorldPacker.java` — 把转换结果打包回 zip 等容器。
- `Extractor.java` — 解压调度，限额 50 万条目 / 单条 8 GiB / 总 32 GiB，zip-slip 防护。
- `JobWorkspace.java` — `cacheDir/chunkbridge/jobs` 作业目录管理与清理。

**arcana 解压库 `be.stef.arcana`（约 180 个类）**

- 根：`ArcanaEntry`、`ArcanaFormat`、`extractor/ArchiveExtractor` 及 `Gzip/Rar/SevenZ/Tar` 各提取器。
- `exceptions/` — `ArcanaException` 及损坏/加密/超限/不支持等子类。
- `formats/rar/` — `Unrar5j`（Rar5）+ `rar4/`（头解析、Huffman/LZ77 解压、加密）、
  `rar5/`（`Rar5Reader`、加密块、分卷）、`util/`（`Blake2sp`、`VInt` 等）、`ppmd/`、`bzip2/`、`deflate64/`。
- `formats/sevenz/` — `SevenZFile`、Coder/LZMA2/BCJ2/AES 解码链（源自 commons-compress 裁剪）。
- `formats/tar/` — `TarInputStream`、稀疏条目支持。
- `formats/xz/` — XZ/LZMA2 全套（`LZMA2InputStream`、`lz/`、`lzma/`、`rangecoder/`、BCJ `simple/` 过滤器）。
- `util/` — `ExtractionLimits`、`ExtractionGuard`、`SafePathBuilder`、`ParallelRunner` 等。

**资源与测试**

- `library/src/main/assets/chunkbridge/engine-res/` — 提交进库的引擎资源（映射数据、
  `CavesAndCliffsHeightPack.zip`、`default_font_width_codepoints.json` 等）；`engine.jar` 与 `formats.json`
  由 `:engine:engineDex`/`:engine:dumpFormats` 生成、经 `library/build.gradle.kts` 的 `MergeEngineAssets`
  任务并入 AAR（不写进 `src/main/assets`）。
- `library/src/main/java` 外：`consumer-rules.pro`（宿主混淆规则，保住 `ChunkerEngine`/`SdkConversionService`）。
- `library/src/test/` — JVM 单测（`WorldPacker`、`Container`、`Worlds`、中国版存档套件）。
- `library/src/androidTest/` — `ConversionEndToEndTest`（API 27/30）与 `RealWorldConversionTest`
  （从外部存储读真实存档，缺文件自动跳过）；`androidTest/assets/README.md` 说明测试存档来源。

## sample/

- `sample/src/main/java/com/frenetic/chunkbridge/sample/MainActivity.java`、`SampleApplication.java`
  — 零依赖宿主示例：SAF 选文件、格式列表、检测、转换、取消、日志。

## local-worlds/

- `README.md` — 说明目录用途（开发用本地测试存档，不进 git）。
- `real_world.zip` — 真实玩家存档，供 `RealWorldConversionTest` 手动 `adb push` 验证。

## docs/

- `INTEGRATION.md` — 集成细节：进程模型、初始化、线程、存储布局、前台服务规则、取消、排错。
- `quickstart.md` — 集成快速上手：依赖引入、初始化、检测、转换、取消、level.dat。
- `android-api-compat.md` — 引擎在 API 27 上必须避开的 Java 9+ API 清单。
- `armor-stand-poses.md` — 盔甲架姿势 Java↔基岩映射表。
- `version.md` — 版本迭代记录（与 GitHub Releases 同步）。
- `map.md` — 本文件。
- `change.md` — 相较于上游 Chunker 的改动清单。
