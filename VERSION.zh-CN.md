# 版本

[English](VERSION.md) | **简体中文**

## 1.0.5

SDK 内置引擎从 Chunker 1.22.0 升到 1.22.1。Java 存档转换为基岩版 1.26.60 或 1.26.70 时，现在会写入这两个
客户端要求的区块元数据版本与 blending 版本。SDK 同时新增普通中国版基岩存档（`0x80` XOR）的离线检测、解密与
加密接口 `ChineseArchive`。

### 变化

- 目标为基岩版 1.26.70 时，元数据版本写 8，不再退回 1.26.60 的 6。
- 1.26.60 的 blending 数据版本从 10 升到 11，1.26.70 从 10 升到 12。
- 方块、实体与物品映射、支持的格式列表及 SDK API 均未变；保留 Build 3 的性能调优。
- `ChineseArchive.inspect(File)` 将 ZIP 分为普通存档、普通中国版 XOR（`0x80`）、暂不支持的二次加密（`0x90`）、
  混合、损坏或不是基岩存档；检测不修改源文件。
- `ChineseArchive.decrypt` / `encrypt` 另写一个 ZIP 并流式处理文件内容。留空密钥时，加密使用普通默认密钥；
  解密先验证默认密钥解出的 `.ldb` 尾部，再尝试从 `CURRENT` 与 `MANIFEST` 文件名推导并作相同校验。非空十六进制
  密钥作为手动覆写；过短密钥沿用上游规则（取末 8 字节或右补 0）。`decryptWorldInPlace` / `encryptWorldInPlace`
  供宿主处理转换暂存区里的已解压世界目录。重复条目、越界路径与链接会被拒绝，不会覆盖。
- 二次加密（`0x90`、AES-128-CFB8）只能识别，**不会解密或加密**：密钥不在存档中，也未实现离线推导。混合、
  损坏或不支持的存档直接拒绝，不写出半成品。

### 验证

- 用 `:engine:engineCli` 将一份 Java 26.3 测试存档转换为基岩版 1.26.50、1.26.60、1.26.70，元数据版本分别为
  4、6、8，blending 版本分别为 10、11、12。三份输出的全部 1,830 个区块均通过 `:engine:metadataCheck` 的字典
  哈希与 blending 检查。
- `:engine:smokeTest`、`:engine:reverseSmoke`、`:engine:poseSmoke` 及 SDK 单元测试通过。
- 中国版存档 JVM 测试覆盖往返、错密钥、路径穿越、混合存档、自动推导、默认密钥优先回退、已解压目录转换及拒绝
  `0x90`；最后一次自动密钥修改后重新运行 `:library:testDebugUnitTest` 通过。

## 1.0.4

Java 存档转成基岩版后，村民保住职业、交易与年龄；转回 Java 时职业也原样回来。

### 变化

- 村民的组件组按裸名写入（`farmer`、`librarian`、`nitwit`、`adult`、`baby`）。基岩版不认带 `minecraft:`
  前缀的组，所以之前的村民一律无业。
- 除了组，还写 `Variant`（职业）与 `MarkVariant`（群系）：命令、刷怪蛋与游戏里的旧逻辑看的是数字，不是组。
- 年龄组显式写入（`+adult -baby` 或 `+baby -adult`）。村民没有年龄字段，少写一组就整批变成幼年。
- 反方向只认正向组（定义里的 `-baby` 不再被当成「是幼年」），组缺失时用 `Variant` / `MarkVariant` 兜底。
- 僵尸村民同样处理，它的组也是裸名。

### 验证

`:engine:smokeTest`（含新增的村民断言）、`:engine:poseSmoke`、`:engine:reverseSmoke`、`:library:testDebugUnitTest`，
以及一个有 2 个傻子、23 个无业村民的 Java 世界往返：基岩侧得到 `Variant:14` + `+nitwit`、`Variant:0` +
`+unskilled`、一个幼年；转回 Java 后 `minecraft:nitwit` / `minecraft:none` 与原幼年年龄都还原了。

### 仍然受限

- 基岩版存 14 种职业，Java 的每种职业都有对应项，但映射按名字走，模组职业会退化成 `unskilled`。
- 群系标签（`MarkVariant`）只写原版七种村民类型，其它一律按平原处理。

## 1.0.3

SDK 里的引擎从 Chunker 1.21.0 升到 1.22.0，带来 Java 26.4 与基岩版 1.26.70。

### 变化

- 基岩版 1.26.50 及以后会拿到游戏自己会写的区块元数据（level 里的 `LevelChunkMetaDataDictionary` 加上每列的
  `MetaDataHash`）。没有它，这些版本会把转换出来的区块当成过期数据重新生成或直接丢掉，存档看起来会缺一半。
- 基岩版只有当列上带有版本键时才读取，避免把写到一半的列读成空区块。
- 1.12 以前的存档里的头颅会保留 `Owner` 上的材质，不再退化成普通头。
- Java 26.4 的生物群系从 4×4×4 改成逐方块存储。写入端现在同时写新的 `noise_biomes` 调色板和逐方块 `biomes`
  调色板，读取端两者都接受；目标版本更老时仍然写 4×4×4。
- 基岩版 1.26.70 既是目标版本也是来源版本：脆冰、方解石与浮冰砖系列、雪砖、凿制变种、`MUSIC_DISC_FLURRY`、
  `ICE_BALL`、`FREEZING` 效果与药水、唱片机 `playlist_mode`、新的音符盒音色。
- 冻尸与冰球可以转换了。冻尸是 24 点生命的寒地僵尸，带模式切换属性；冰球是游戏自己管理的弹射物，actor 上
  只有标识符。
- 引擎负载报告 `1.22.0`。

### 验证

`:engine:smokeTest`（含两个新实体的实体表断言）、`:engine:poseSmoke`、`:engine:reverseSmoke`、在 Java 与基岩
存档上各跑一遍 `:engine:levelTest`、`:library:testDebugUnitTest`，以及用于 Android 负载的 `:engine:engineDex`。

### 仍然受限

- Java 的逐方块生物群系写进基岩版时会降采样到 4×4×4，因为基岩格式只存这个粒度。
- 1.22.0 的方块、物品与实体表来自 1.26.70.26 的行为包；冻尸与冰球这两行是唯一手写而不是生成的条目。

## 1.0.2

补上两个转换缺口，都不在方块数据上，而在存档详情这一侧。

### 变化

- `DataVersion`、`StorageVersion`、`NetworkVersion` 可以通过 `applyLevel` 写入。它们以前是只读的，理由是不升级
  区块数据——这一点仍然成立，字段也保留了解释性提示。`StorageVersion` 在基岩版文件头里而不是 NBT 里，所以写入
  路径在读回校验时会重新读文件头。`DataVersion` 只对 Java 版生效，另外两个只对基岩版生效，写错版本会被忽略。
- 盔甲架姿势双向转换。基岩版只存十三个预烘焙姿势中的一个（`Pose.PoseIndex`），Java 是六个部位各自旋转，所以
  写入时取角度距离最近的姿势；转回 Java 时会补上 `ShowArms`——不补的话姿势是对的，但两条手臂不会显示。
- 没有删除或改变公开 API 的形状；1.0.2 与 1.0.1 源码与二进制兼容。引擎负载仍然报告 `1.21.0`。

### 验证

`:engine:levelTest` 在两种版本上写入并读回 `DataVersion` / `StorageVersion`，`:engine:poseSmoke` 覆盖十三个
姿势、往返与 `ShowArms`；两者都在真机上用一个专门造的、含十三个盔甲架的世界验证过（Java 1.20.1 → 基岩版 → Java）。

## 1.0.1

补上存档详情所需的 level.dat 读写接口。LiteChunk 以前直接调引擎做这件事，现在可以直接去掉引擎模块、只留 SDK。

### 变化

- 新增 `ChunkBridge.inspectLevel(File, LevelCallback)` 与
  `ChunkBridge.applyLevel(File, Map<String, String>, LevelCallback)`，在 `:chunkbridge` 进程执行，原样返回引擎的
  `LevelInfo`（`LevelField`、`LevelNote`）。
- level 读写有独立的占用标志（`editing`）：转换进行中仍回 `BUSY`，但可以在 `LevelCallback` 里直接发起转换，
  反过来也一样——详情页正是这样用的。
- `LevelInfo` 以 `Bundle` 跨进程传递（`internal/LevelBundle`），因为 `api` 是纯 Java 库，不能实现 `Parcelable`。
- 没有删除任何公开 API；1.0.1 与 1.0.0 源码、二进制兼容。引擎负载没变（仍是 `1.21.0`），AAR 只多了这几个门面方法。

### 接入方式

README 里写了两种：发布 AAR / `mavenLocal`，或 git submodule + `includeBuild`——LiteChunk 用的是后者，
不需要任何发布步骤。

## 1.0.0

SDK 的首个独立版本，从 LiteChunk 应用中拆分而来。

### 这是什么

- 一个 Android 库（`com.frenetic.chunkbridge:chunkbridge`），把 Minecraft 世界在 Java 版与基岩版之间互转，转换引擎
  直接内嵌在 AAR 中。宿主应用无需安装 LiteChunk 或 Minecraft，也不使用网络。
- 一个稳定的契约产物（`com.frenetic.chunkbridge:api`）：`ChunkerEngine` 接口必须先由宿主类加载器加载，之后才会
  挂载引擎 dex。
- 公开能力：版本目录、版本检测、带进度与取消的异步转换、类型化错误。不含 UI，不含 `level.dat` 编辑，不含文件
  浏览器，不处理导入 Intent。

### 引擎

- 基于 Chunker 的引擎（`com.frenetic.litechunk.engine.EngineImpl`），引擎版本 `1.21.0`，覆盖所捆绑 Chunker 源码
  已知的最新 Java 版与基岩版版本（撰写时为 Java 26.3.0 / 基岩 1.26.60）。
- 使用 R8 按 `min-api 27` 打包：引擎 dex 及其资源作为 asset（`chunkbridge/engine.jar`、
  `chunkbridge/engine-res/`），通过 `DexClassLoader` 加载到 `:chunkbridge` 前台服务进程中。
- LevelDB 与 LZ4 使用与应用相同的代码路径；Android 上关闭 mmap，并在构建时检查 dex 是否仍引用 `VarHandle`。

### 相对 LiteChunk 应用的变化

- 新增 `library` 模块，承载公开 API、`:chunkbridge` 服务、引擎加载、压缩包处理与资源；应用不再共享这些类。
- 引擎 asset 路径加上 `chunkbridge/` 前缀，并生成到 `build/generated/` 而不是写进 `src/main/assets`，避免与宿主
  应用的 asset 冲突，也不会有生成文件被提交。
- 新增 `:engine:dumpFormats` 任务生成 `formats.json`，因此 `ChunkBridge.formats()` 不会在宿主进程中加载引擎。
- `:chunkbridge` 是 `dataSync` 前台服务，通过 `startForegroundService` 启动，一次只做一个转换，带进度通知和取消
  按钮。应用里的队列模型不属于 SDK。检测与转换使用各自独立的忙标志，因此在 `DetectionCallback` 里直接发起
  `convert` 可以成功。
- 取消即结束 `:chunkbridge` 进程（引擎没有中止 API）；`cacheDir/chunkbridge/jobs` 下的作业目录会在服务启动时
  清理。作业结束后服务会多存活两秒，避免紧随其后的检测/转换被空闲停机丢掉；`onDestroy` 会为被迫放弃的作业
  回报 `CANCELLED`。
- 输出可以是 content URI 或绝对路径 `File`；文件先写 `<name>.part` 再重命名。
- 解压上限为 50 万条目、单条目 8 GiB、总计 32 GiB，并保留与应用相同的 zip-slip 防护。
- 错误以 `ErrorCode` 而非展示字符串返回；引擎仍返回稳定的阶段码，由 SDK 映射成 `Stage`。
- 进度通知不再假设宿主存在 launcher Activity；此前没有 launcher 的宿主（kiosk 应用、instrumentation 进程）在
  构造通知时会崩溃。
- `sample` 是一个零依赖的宿主示例应用，用于手动验证。

### 已知限制

- Android 12+ 要求在前台启动前台服务，否则请求会以 `FOREGROUND_NOT_ALLOWED` 失败。
- Android 13+ 需要 `POST_NOTIFICATIONS` 权限，进度通知才可见。即使并不在意通知也建议申请：部分厂商 ROM
  （已在 vivo OriginOS / API 36 上验证）会把“通知不可见的前台服务”判为保活滥用，数秒内杀掉包
  （`am_kill ... due to WithOutCancelNoti`）。同理，应用在后台时开始的长转换可能被这类 ROM 杀掉，转换期间请
  保持宿主可见。
- Android 15+ 对 `dataSync` 前台服务限制每天 6 小时；SDK 每个请求只跑一次转换，超大批量需要自己的可见流程与
  调度。
- 每个进程同一时间只做一个转换（否则 `BUSY`）；转换期间发起的检测会立即返回 `BUSY` 而不是排队；取消之后紧接着
  发出的请求可能约一秒内仍看到 `BUSY`，因为旧进程尚未退出。
- 取消是杀进程，可能留下 `.part` 输出，回调也是尽力而为。
- 除 `Stage` 外没有更细的世界级进度，也没有剩余时间预估。
- 基于 LevelDB 的基岩版世界由捆绑的 leveldb 库写出；更新的基岩版可能使用比捆绑 Chunker 源码更新的格式，会被
  引擎拒绝。
- SDK 不设置 `android:largeHeap`；如果预期处理大世界，需要宿主自行开启（引擎缓冲区会自适应，但更大的堆可以
  减少重试）。
- `:engine:roundTrip` 需要外部 Chunker fixture，缺失时会干净跳过；`:engine:engineDex` 是 `JavaExec` 任务，
  Gradle 会丢弃其配置缓存条目（构建仍然成功）。
- 盔甲架姿势是**近似**映射：基岩版只存 13 个烘焙姿势（`Pose.PoseIndex`），Java 是 6 个部位任意旋转，
  转换时取角度距离最近的姿势，Java 侧的原始角度不保留。`:engine:poseSmoke` 校验这 13 个姿势的既定角度、
  越界索引与往返一致性。

### 验证情况

- `:engine:smokeTest` 与 `:engine:roundTrip`（配合本地 Chunker fixture）通过。
- `:library:testDebugUnitTest`：8 个 JVM 测试，覆盖 `WorldPacker`、`Container` 魔数识别与 `Worlds` 查找。
- Instrumentation（`ConversionEndToEndTest`，5 个用例：目录、检测、非世界文件拒绝、Java -> 基岩 -> Java 往返、
  取消）在 API 27 与 API 30 模拟器上反复通过。API 27 是 `minSdk` 下限，没有前台服务类型 API；API 30 覆盖旧的
  `startForeground` 路径。
- 用 R8 构建的宿主应用（`:sample:assembleRelease`）仍保留 `ChunkerEngine` 与 `SdkConversionService`（用
  `dexdump` 检查），说明 consumer 规则在混淆下有效。
- AAR 内含 `assets/chunkbridge/{engine.jar,formats.json,engine-res/}`，且 `classes.jar` 中没有引擎类（引擎只能
  存在于 dex asset 中）。
- 实机真实存档（vivo V2505A，Android 16 / API 36），通过 `RealWorldConversionTest` 验证：
  - Java 1.20.1 世界，1.4 GB 压缩包（1,418,765,922 字节）-> `JAVA_1.20.0`：562 秒，输出 504,112,174 字节、
    302 个条目（`level.dat`、`region/*.mca`、`DIM1/`、`DIM-1/`）；写出的 `level.dat` 的 `DataVersion` 为
    3463，即 Minecraft 1.20.0。
  - Java 26.3 世界，1.1 MB 压缩包 -> `BEDROCK_1.26.60`：5.2 秒，输出 589,082 字节，含 `db/*.ldb`、
    `db/CURRENT`、`db/MANIFEST-*` 与 `level.dat`。
- `dataSync` 每天 6 小时配额（Android 15+）仍来自平台文档而非实机验证：上述运行远未触及该上限。

### 仓库结构

| 路径 | 内容 |
| --- | --- |
| `api/` | 对外契约：`ChunkerEngine`、`ConversionOptions`、`Detection`、格式类型。 |
| `engine/` | Chunker 源码、`EngineImpl`、`level.dat` 编辑器、桌面测试 main、R8 打包。 |
| `library/` | 对外 SDK：公开 API、`:chunkbridge` 服务、引擎加载、压缩包处理、资源、测试。 |
| `sample/` | 极简宿主示例，用于手动验证。 |
| `docs/` | `INTEGRATION.md` 与 `android-api-compat.md`。 |

### 产物

- `library/build/outputs/aar/library-release.aar` —— 含引擎负载的 AAR。
- `build/repo/` —— `:api:publish` / `:library:publish` 生成的 Maven 仓库。
- `~/.m2/repository/com/frenetic/chunkbridge/` —— `publishToMavenLocal` 的产物。
