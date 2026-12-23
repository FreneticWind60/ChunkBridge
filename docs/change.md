# 相较于上游 Chunker 的改动

本仓库的 `engine/` 源自 [Hive Games Chunker](https://github.com/HiveGamesOSS/Chunker)
（当前合入上游 1.22.1）。本文按主题记录 SDK 对上游做的主要改动，每条附证据路径。
仅列有代码证据的改动；纯版本迭代（格式支持、映射修正）见 [version.md](version.md)。

## 1. 模块裁剪

- 只保留上游的七个包：`conversion`、`mapping`、`nbt`、`pruning`、`resolver`、`scheduling`、`util`
  （`engine/src/main/java/com/hivemc/chunker/` 的目录结构）；上游的 CLI、桌面端输出等模块未随裁剪版携带。
- R8 规则明确「Chunker 整体保留、不裁类」：类级裁剪在源码层面完成，打包层 `-keep class com.hivemc.chunker.** { *; }`
  是因为引擎经深层接口分发并对 `ChunkerLevelSettings` 反射，收缩会引入静默转换错误
  （`engine/engine.pro`）。
- 上游许可随源码保留：`engine/LICENSE-CHUNKER`。

## 2. Android 适配（leveldb 替换与 Guava 固定）

- leveldb 依赖 jar 在打包前被重打包，剔除桌面版 `org/iq80/leveldb/fileenv/ByteBufferSupport.class` 与
  `org/iq80/leveldb/util/ZLib.class`，改用 `engine/src/main/java/org/iq80/leveldb/fileenv/ByteBufferSupport.java`
  和 `engine/src/main/java/org/iq80/leveldb/util/ZLib.java` 的 Android 实现（`engine/build.gradle.kts`
  的 `repackJar`，日志 `engineDex: patched leveldb-... (ByteBufferSupport + ZLib -> Android replacements)`）。
- Guava 固定在 `33.4.0-jre`：33.4.8 起 `AbstractFuture` 改用 `VarHandle`（API 33 才有），而 leveldb 的
  `TableCache` 走 Guava `LocalCache` 会创建 `SettableFuture`，一条 `.ldb` 表即可杀死 API 33 以下的转换进程
  （`engine/build.gradle.kts` 依赖注释）。`engineDex` 在构建期扫描 dex，含 `VarHandleAtomicHelper` 直接失败。
- 引擎 dex 以 `--min-api 27` 打包，Android 上关闭 mmap（LevelDB/LZ4 与 app 同代码路径，
  `docs/version.md` 1.0.0「Engine」节）。

## 3. AWT 兼容层

- 新增 `com.frenetic.litechunk.compat`：`Color.java`、`Types.java`，替换上游对 `java.awt.Color` 等类型的引用。
  证据：上游类改为引用它，如 `engine/src/main/java/com/hivemc/chunker/mapping/identifier/states/StateValue.java:3`、
  `engine/src/main/java/com/hivemc/chunker/conversion/intermediate/level/map/ChunkerMap.java:7` 等 10+ 处。

## 4. 资源加载改造（离线、无 AWT 字体）

- 新增 `com.frenetic.litechunk.engine.Res` 承担引擎内嵌资源加载；上游字体度量改为从资源读取：
  `engine/src/main/java/com/hivemc/chunker/conversion/encoding/java/util/FontUtil.java:6`
  （`import com.frenetic.litechunk.engine.Res`）。资源随 AAR 资产分发（`docs/map.md` library 节），
  转换全程不触网。
- Java 侧等级写入同样从 `Res` 取资源：
  `engine/src/main/java/com/hivemc/chunker/conversion/encoding/java/v1_17/writer/LevelWriter.java:5`。

## 5. 实体转换二次 pass

- 上游主转换中实体被跳过，改为整个世界转完后由 `com.frenetic.litechunk.entities` 二次 pass 处理：
  `engine/src/main/java/com/hivemc/chunker/conversion/encoding/bedrock/base/writer/BedrockColumnWriter.java:88`
  （注释原文 `Entities can be converted in a second pass (com.frenetic.litechunk.entities) that runs after the whole`）。
- 该 pass 约 20 个类：`EngineEntities`、`EntityConversionPass`、`BedrockToJava`、`JavaRegionReader`、
  `ArmorStandPoses`、`EntityTrades` 等（`engine/src/main/java/com/frenetic/litechunk/entities/`）。

## 6. 指令重写（粒子指令跨版本）

- 新增 `com.frenetic.litechunk.commands.ParticleCommand` / `ParticleIds`，在命令方块两侧挂接重写：
  `engine/src/main/java/com/hivemc/chunker/conversion/encoding/bedrock/base/resolver/blockentity/handlers/BedrockCommandBlockBlockEntityHandler.java:3`、
  `engine/src/main/java/com/hivemc/chunker/conversion/encoding/java/base/resolver/blockentity/handlers/JavaCommandBlockBlockEntityHandler.java:3`。

## 7. 引擎入口与 level.dat 编辑

- `ChunkerEngine` 契约（`api/`）由新增的 `engine/src/main/java/com/frenetic/litechunk/engine/EngineImpl.java` 实现，
  SDK 经 DexClassLoader 挂载。
- 新增 `engine/src/main/java/com/frenetic/litechunk/engine/LevelEditor.java`：按键白名单读写
  `level.dat`（含文件头里的 `StorageVersion`），供 SDK 的 `inspectLevel`/`applyLevel` 使用。

## 8. 构建管线（R8 → dex → AAR 资产）

- `engine/build.gradle.kts`：`engineDex` 任务以 build-tools 内的 R8（`d8.jar`）把引擎打成 dex，
  产物写 `build/generated/engineAssets/chunkbridge/engine.jar`（zip 内多个 `classes*.dex`）；
  输入声明使无变化时跳过约 20 s 的 R8 运行。
- `dumpFormats` 任务用 `engine/src/test/java/com/frenetic/litechunk/engine/tools/FormatDump.java`
  从引擎真实 `EncodingType` 表生成 `formats.json`，使 `ChunkBridge.formats()` 无需加载引擎。
- `library/build.gradle.kts` 的 `MergeEngineAssets` 任务把两个生成目录并入 AAR 资产
  （Gradle 9 不允许跨项目写源码树，故生成物不进 `src/main/assets`）。

## 9. 新增验证任务链

桌面 JVM 即可运行（`engine/build.gradle.kts` 注册，main 类在 `engine/src/test/`）：
`smokeTest`、`roundTrip`（Java→基岩→Java）、`levelTest`、`particleSmoke`、`reverseSmoke`、`poseSmoke`、
`metadataCheck`（基岩 1.26.50+ 区块元数据字典/哈希）、`actorDump` / `actorDiff` / `javaActorDump` /
`blockEntityDump`（真机存档诊断）、`engineCli`（512 MB 堆上限下复现 `largeHeap` 行为）。

## 10. SDK 宿主层（library，非上游代码）

上游不含的部分，全部在 `library/`：`:chunkbridge` 前台服务进程（`internal/SdkConversionService`）、
DexClassLoader 引擎加载（`internal/EngineProvider`）、压缩包处理与解压限额
（`internal/Container|Extractor|Worlds|WorldPacker`，arcana 解压库 `be.stef.arcana`）、
内存规划（`internal/MemoryPlan`，含 `leanMode`）、中国版存档加解密（`ChineseArchive`）、
类型化错误（`ErrorCode`）。详见 `docs/map.md`。
