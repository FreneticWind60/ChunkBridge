# 版本迭代记录

> 本文件与 GitHub Releases（<https://github.com/FreneticWind60/ChunkBridge/releases>）同步维护；发布新版本时在此追加对应小节。
>
> 当前 GitHub 上已发布 **v1.0.1 – v1.0.4**。文末「未发布（本地开发中）」一节记录尚未发布的内容，以仓库 `gradle.properties` 的 `SDK_VERSION` 为准。

---

## 1.0.4（2026-12-01）

Java 存档转成基岩版后，村民保住职业、交易与年龄；转回 Java 时职业也原样回来。

### 变化

- **职业组用裸名**：基岩版的村民组件组是 `farmer`、`librarian`、`nitwit`、`adult`、`baby` 这样的裸名，
  带 `minecraft:` 前缀的组它不认。之前写成了 `+minecraft:farmer`，于是所有村民都没职业。
- **同时写 `Variant` / `MarkVariant`**：组决定行为与皮肤，数字决定命令、刷怪蛋和游戏里的旧逻辑，
  真实存档两者都有，现在两者都写。`MarkVariant` 只在非平原群系时写。
- **显式写年龄组**：村民没有年龄字段，靠 `+adult -baby` / `+baby -adult` 区分。少写一组就整批变幼年。
- **反方向只认正向组**：定义里的 `-baby` 不再被当成「是幼年」，组缺失时用 `Variant` / `MarkVariant` 兜底。
- 僵尸村民同样处理（它的组也是裸名）。

引擎仍是 Chunker 1.22.0（Java 26.4 / 基岩 1.26.70），这一版只动了村民这一块。

### 下载

| 文件 | 大小 | 用途 |
| --- | --- | --- |
| `chunkbridge-sdk-1.0.4-maven-repo.zip` | 2,137,470 B | 本地 Maven 仓库（AAR + api JAR + POM + sources），推荐 |
| `chunkbridge-1.0.4.aar` | 1,668,858 B | 单 AAR 安装 |
| `api-1.0.4.jar` | 7,653 B | 单 AAR 安装时必须一起放 |
| `chunkbridge-1.0.4-sources.jar` | 467,755 B | 源码包 |
| `api-1.0.4-sources.jar` | 9,752 B | 源码包 |

SHA-256：

```
6f989564bd33ef14bd60e2013963f192ea9751be195eaabc38d63d9eedb28938  chunkbridge-sdk-1.0.4-maven-repo.zip
72dd95bc19f2dd872901b2427e2fa1949c14c08ba2ee29fe3716ef8720c33964  chunkbridge-1.0.4.aar
3e813fd1bf165911ab0df389af12ddb757f82d908aa3da2917ae8c92c8a096ed  api-1.0.4.jar
3d3773ae2f37c4da06308588ae18f2d149faf17fa276d2e27a54f9574042b55e  chunkbridge-1.0.4-sources.jar
aba7fccaaa4db7fe1fb8adba96f8f92d706ffa781d4d5801cb158f1d00b19749  api-1.0.4-sources.jar
```

`api-1.0.4.jar` 与 1.0.3 逐字节相同——公开 API 没有变化。

### 用法

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        maven { url = uri("libs") }   // 解开的 maven-repo.zip
        google()
        mavenCentral()
    }
}

// app/build.gradle.kts
dependencies {
    implementation("com.frenetic.chunkbridge:chunkbridge:1.0.4")
}
```

```java
ChunkBridge.initialize(context);
ChunkBridge.Result result = ChunkBridge.convert(request -> request
        .source(save)
        .output(new File(getExternalFilesDir(null), "out.mcworld"))
        .format("BEDROCK_1.26.70"));
```

### 要求

`minSdk 27`、`compileSdk 35+`、AGP 8.x、JDK 17；无 JNI；引擎在宿主进程之外的原生进程里跑。

### 验证

- `:library:testDebugUnitTest`、`:engine:smokeTest`（含村民用例）、`:engine:poseSmoke`、`:engine:reverseSmoke` 全绿。
- 一个有 2 个傻子、23 个无业村民的 Java 世界往返：基岩侧得到 `Variant:14` + `+nitwit`、`Variant:0` +
  `+unskilled`、一个幼年；转回 Java 后职业与那个幼年的 `Age` 都还原。
- 桌面 `engineCli` 与真机（Android 16）转换同一存档，产出与文件列表一致。

### 仍然受限

- 基岩版存 14 种职业，Java 每种都有对应项，但映射按名字走，模组职业会退化成 `unskilled`。
- 群系标签只写原版七种村民类型，其它按平原处理。
- 逐方块 Java 生物群系写到基岩仍降采样为 4×4×4（格式所限）。

许可：MIT。详见仓库里的 `LICENSE`、`THIRD-PARTY.md`。

---

## 1.0.3（2026-11-29）

转换引擎升级到 Chunker 1.22.0，目标版本补到 **Java 26.4** 与 **基岩 1.26.70**。这一版的重点是让转换后的基岩存档在
1.26.50 及以上版本里**真的能被识别**：那些版本会用存档里的区块元数据判断区块是否过期，缺少元数据时游戏会把
写进去的区块当成旧数据重新生成。

### 变化

- **基岩 1.26.50+ 的区块元数据**：写出 `LevelChunkMetaDataDictionary` 与每列一条 `MetaDataHash`
  （1.26.60 起字典内容不同，按目标版本选择）。不加这两样，新版本基岩客户端会重新生成区块，
  表现为「转换成功但进游戏是空世界」。
- **只读带版本键的列**：不再把只有半截数据的列当成有效列读进来，转换后不再出现空列或全空区块。
- **Java 26.4 的逐方块生物群系**：26.4 把 4×4×4 生物群系改存进 `noise_biomes`，逐方块生物群系存进 `biomes`。
  两个方向都支持，转换到更老的 Java 目标时仍写 4×4×4。
- **基岩 1.26.70**：新增 23 个冰/雪/方解石系方块、`MUSIC_DISC_FLURRY`、`ICE_BALL`、`FREEZING` 药水效果、
  唱片机的 `playlist_mode` 与音符盒音色；`WinterDrop2026` 不再被丢弃。
- **新实体**：冻尸（Frostbite，24 血、模式切换属性）与冰球（ice_ball）。数据取自 1.26.70.26 行为包，不是猜的。
- **老骷髅头材质**：1.12 之前的存档从 `Owner` 复合标签读皮肤，不再只写 `ExtraType`。

### 下载

| 文件 | 用途 |
| --- | --- |
| `chunkbridge-sdk-1.0.3-maven-repo.zip` | 本地 Maven 仓库（AAR + `api` JAR + POM + sources），推荐 |
| `chunkbridge-1.0.3.aar` | 单 AAR 安装，需同时加 `api-1.0.3.jar` |
| `api-1.0.3.jar` | 单 AAR 安装时必须同时加入 |
| `chunkbridge-1.0.3-sources.jar`、`api-1.0.3-sources.jar` | IDE 源码附件 |

SHA-256：

```
ccbd1a680e8cde802daa71667937978e13e9be032af722c009d8c7e958920334  chunkbridge-1.0.3.aar
3e813fd1bf165911ab0df389af12ddb757f82d908aa3da2917ae8c92c8a096ed  api-1.0.3.jar
99102f871964e14b1d6aff7dd29cbb60f924f87e73e598a74f826adbc3b6e6e5  chunkbridge-sdk-1.0.3-maven-repo.zip
```

### 用法

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        maven { url = uri("libs") }   // 解压 maven-repo.zip 到这个目录
        google()
        mavenCentral()
    }
}

// app/build.gradle.kts
dependencies {
    implementation("com.frenetic.chunkbridge:chunkbridge:1.0.3")
}
```

```java
ChunkBridge.initialize(context);
ChunkBridge.convert(source, target, "BEDROCK_1.26.70", (fraction, stage) -> { }, callback);
```

要求：minSdk 27，compileSdk 35+，AGP 8.x，JDK 17，无 JNI、无网络。

### 验证

- `:library:testDebugUnitTest` 8 个用例通过；`:engine:smokeTest`、`:engine:poseSmoke`、`:engine:reverseSmoke` 全绿。
- 桌面 JVM：Java 26.3 世界 → `BEDROCK_1.26.70` 3.2 s / 峰值 202 MB；→ `JAVA_26.4.0` 1.9 s；两者再互转一次均正常，
  检测回 1.26.70 / 26.4.0。
- 新加的 `:engine:metadataCheck` 对转换产物逐列核对：1830 列全部带 `MetaDataHash` 且与字典哈希一致，
  字典含 `NeighborAwareBlockUpgradeVersion=6`。
- 真机（Android 14 模拟器）：1.22.0 build5 pr3 的 APK 用内置引擎转换同一世界，产物 `:engine:metadataCheck`
  同样 ALL CHECKS PASSED，Java 26.4 产物的 `DataVersion` 为 5128、基岩产物的 `NetworkVersion` 为 2259
  （1.26.70 的协议号）。

### 仍然受限

- 逐方块生物群系转换到基岩会降采样回 4×4×4（基岩侧没有对应表示）。
- 1.26.50 以前的基岩目标不写区块元数据（那些版本不需要）。
- 冻尸与冰球的两个数据表是手写的，只覆盖转换用到的字段。
- 输出不是逐字节确定的；跨大版本降级仍需完整转换。

许可：MIT。

---

## 1.0.2（2026-11-27）

补上两个转换缺口，都不在方块数据上，而在存档详情与实体这一侧。

### 变化

- **`level.dat` 的三个版本号可写**：`DataVersion`、`StorageVersion`、`NetworkVersion` 以前只读，理由是改它们不会
  升级区块数据。这个理由仍然成立（字段也保留了解释性提示），但「写一个不匹配的版本号」确实有真实用途。
  `StorageVersion` 在基岩版**文件头**里而不是 NBT 里，写入后引擎会重新读文件头校验；`DataVersion` 只对 Java 版
  生效，另外两个只对基岩版生效，写错版本会被忽略。
- **盔甲架姿势双向转换**：基岩版只存十三个预烘焙姿势中的一个（`Pose.PoseIndex`），Java 是六个部位各自旋转，
  所以写入时取角度距离最近的姿势；转回 Java 时补上 `ShowArms`，否则姿势是对的、两条手臂却不显示。

没有删除或改变公开 API 的形状：1.0.2 与 1.0.1 源码与二进制兼容。引擎负载仍然报告 `1.21.0`。

### 下载

| 文件 | 大小 | 用途 |
| --- | --- | --- |
| `chunkbridge-sdk-1.0.2-maven-repo.zip` | 2,131,467 B | 本地 Maven 仓库（AAR + `api` JAR + POM + sources），推荐 |
| `chunkbridge-1.0.2.aar` | 1,662,814 B | 只用单 AAR 的装法，需要同时放 `api-1.0.2.jar` |
| `api-1.0.2.jar` | 7,653 B | 单 AAR 装法必需；走 Maven 仓库时由 POM 传递 |
| `chunkbridge-1.0.2-sources.jar` | 467,754 B | 给 IDE 挂 SDK 源码 |
| `api-1.0.2-sources.jar` | 9,752 B | 给 IDE 挂契约源码 |

SHA-256：

```
d8799ab0a5cff9f62ad434c09e89cc43b480ae3849665a808844891c4c0dcd91  chunkbridge-1.0.2.aar
3e813fd1bf165911ab0df389af12ddb757f82d908aa3da2917ae8c92c8a096ed  api-1.0.2.jar
816060ad8c92a4b28ab0de39b1ae9cffad6dc520469f0b7b0984c559c57c0427  chunkbridge-sdk-1.0.2-maven-repo.zip
```

`api-1.0.2.jar` 与 1.0.1 逐字节相同（本次没有动契约）。

### 用法

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("libs") }   // 解压 maven-repo.zip 到这里
    }
}

// app/build.gradle.kts
dependencies {
    implementation("com.frenetic.chunkbridge:chunkbridge:1.0.2")
}
```

```java
ChunkBridge.initialize(context);
ChunkBridge.formats((catalog, error) -> { /* 版本目录 */ });

Map<String, String> changes = new HashMap<>();
changes.put("GameType", "1");
ChunkBridge.applyLevel(worldDirectory, changes, (info, error) -> {
    // 三个版本号也可以写，但宿主应当像 LiteChunk 一样在保存前警告
});
```

转换跑在 AAR 清单声明的 `:chunkbridge` 进程里，宿主不需要自己写 Service，也不需要网络。

### 要求

Android 8.1+（minSdk 27）、compileSdk 35+、AGP 8.x、JDK 17；无 JNI，无额外依赖。

### 验证

- `:library:testDebugUnitTest` 8 个用例、`:engine:smokeTest` / `:engine:roundTrip` / `:engine:reverseSmoke` 全部通过。
- `:engine:levelTest` 在 Java 与基岩两种世界上写入并读回 `DataVersion` / `StorageVersion`，白名单外的字段仍被拒绝。
- `:engine:poseSmoke` 覆盖十三个姿势、角度环绕、越界索引、往返一致性与 `ShowArms`。
- 真机（vivo V2505A / Android 16）：专门造的、含十三个盔甲架的世界走了一遍 Java 1.20.1 → 基岩版 → Java；
  `level.dat` 改版本号后另存为，压缩包条目一致、`level.dat` 只有一个字节变化。
- Android 8.1（API 27）与 Android 16（API 37）模拟器上双向转换均正常。

### 已知限制

- 盔甲架姿势是**就近匹配**：Java 侧的原始角度不保留；Java 里关掉手臂的盔甲架转到基岩会有手臂，
  再转回来也无法恢复「关掉」。
- 改三个版本号只改声明、不升级区块数据；值不匹配时游戏可能直接判定存档损坏。
- 输出不是逐字节确定的（实体顺序每次不同），验收口径是区块数据一致。
- 压缩格式支持 `zip` / `.mcworld` / RAR 4·5 / 7z / tar / tar.gz；不含 bz2 / xz / lzh / cab / iso、
  分卷与加密压缩包。
- 不做剩余空间预检，宿主应当自己检查（LiteChunk 用「源大小 × 2」粗估）。
- `level.dat` 只开放常用字段，其余字段只读。

许可：MIT。

---

## 1.0.1（2026-11-27，首次公开发布）

ChunkBridge 是 Android 上的 Minecraft 存档转换库：Java 版世界 ⇄ 基岩版世界，纯 Java + 引擎 dex，不依赖 JNI，
转换跑在库自带的独立进程里。对应提交
[b7acf2a](https://github.com/FreneticWind60/ChunkBridge/commit/b7acf2a)。

### 下载

| 文件 | 说明 |
| --- | --- |
| `chunkbridge-1.0.1.aar` | 公开 API + 转换服务 + 引擎 dex 与资源，一个文件包含全部运行时 |
| `api-1.0.1.jar` | `chunkbridge` 的编译期依赖（`LevelField` 等契约类型），由 POM 传递 |
| `chunkbridge-1.0.1-sources.jar` / `api-1.0.1-sources.jar` | 源码包 |
| `chunkbridge-sdk-1.0.1-maven-repo.zip` | 整棵本地 Maven 仓库（`com/frenetic/chunkbridge/**`），解压后直接当仓库用 |

SHA-256：

```
ac87cb93f25bb51e2c42562889b975d30d25fcd8678ba035977a2e1d5f197d8e  chunkbridge-1.0.1.aar
3e813fd1bf165911ab0df389af12ddb757f82d908aa3da2917ae8c92c8a096ed  api-1.0.1.jar
41d87e9dfaebbad890b4f45ca3eefe05681e1d13d52972b90dad2d56df51be55  chunkbridge-sdk-1.0.1-maven-repo.zip
```

### 用法

把 `chunkbridge-sdk-1.0.1-maven-repo.zip` 解压到工程里（或任意位置），然后：

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("<解压目录>/chunkbridge-sdk-1.0.1-maven-repo") }
    }
}

// app/build.gradle.kts
dependencies {
    implementation("com.frenetic.chunkbridge:chunkbridge:1.0.1")
}
```

```java
ChunkBridge.initialize(context);          // 通常在 Application.onCreate()
ChunkBridge.formats();                    // 可选目标格式与版本目录
ChunkBridge.convert(request, callback);   // 转换；跑在库自己的 :chunkbridge 进程里
```

清单里的 `:chunkbridge` 服务随 AAR 合并进 APK，宿主不用自己写 Service；转换过程有进度回调、可取消，
进程崩溃也不会把宿主界面带下去。

### 要求

- `minSdk 27`（Android 8.1），`compileSdk 35` 及以上
- AGP 8.x / JDK 17 构建
- 不需要 JNI、不需要 NDK、不需要额外下载引擎

### 验证

- JVM 单元测试 8 个全通过（`ContainerTest`、`WorldPackerTest`、`WorldsTest`）。
- 模拟器 **API 27（Android 8.1）** 与 **API 37** 上各跑一遍真实转换，日志无异常：
  - Java 1.21 世界 → 基岩 1.20.40（API 37，854,569 B）与 1.26.60（API 27，833,757 B），产物含 `level.dat` +
    LevelDB，头部版本号正确；
  - 反向：上一步的基岩产物 → Java 1.26/26.3 存档（1,536,145 B），含 `dimensions/minecraft/overworld/region/*.mca`
    与 gzip 压缩的 `level.dat`。
- 宿主接入侧也验证过：一个只加 `implementation("com.frenetic.chunkbridge:chunkbridge:1.0.1")` 的最小工程能编译
  打包，合并后的清单里出现 `:chunkbridge` 服务。

### 已知限制

- 输出不是逐字节确定的（实体顺序、`actorprefix` 等每次略有不同），验收只保证区块数据一致。
- 版本支持的边界取决于引擎内置的方块与实体映射表；跨大版本（例如 1.21 → 1.12）会有内容降级。
- `level.dat` 只暴露常用字段（名称、游戏模式、难度、作弊、种子、出生点、时间等），其余字段只读。
- 压缩包支持 zip / mcworld / rar4·5 / 7z / tar / tar.gz；不支持 bz2、xz、lzh、cab、iso、分卷与加密包。
- 不做剩余空间预检，宿主需要自己先确认磁盘够用。

许可：MIT。引擎部分来自 Chunker（MIT）与 Arcana（Apache-2.0），详见仓库内的 `THIRD-PARTY.md` 与 `LICENSE`。

---

# 未发布（本地开发中）

以下条目尚未发布到 GitHub Releases，内容以仓库当前源码为准；正式发布时会移入上方正式版本列表。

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

## 1.0.0

SDK 的首个独立版本，从 LiteChunk 应用中拆分而来；未在 GitHub 上单独发布（首次公开发布为 1.0.1）。

### 这是什么

- 一个 Android 库（`com.frenetic.chunkbridge:chunkbridge`），把 Minecraft 世界在 Java 版与基岩版之间互转，
  转换引擎直接内嵌在 AAR 中。宿主应用无需安装 LiteChunk 或 Minecraft，也不使用网络。
- 一个稳定的契约产物（`com.frenetic.chunkbridge:api`）：`ChunkerEngine` 接口必须先由宿主类加载器加载，
  之后才会挂载引擎 dex。
- 公开能力：版本目录、版本检测、带进度与取消的异步转换、类型化错误。不含 UI，不含 `level.dat` 编辑，
  不含文件浏览器，不处理导入 Intent。

### 引擎

- 基于 Chunker 的引擎（`com.frenetic.litechunk.engine.EngineImpl`），引擎版本 `1.21.0`，覆盖所捆绑 Chunker 源码
  已知的最新 Java 版与基岩版版本（撰写时为 Java 26.3.0 / 基岩 1.26.60）。
- 使用 R8 按 `min-api 27` 打包：引擎 dex 及其资源作为 asset（`chunkbridge/engine.jar`、
  `chunkbridge/engine-res/`），通过 `DexClassLoader` 加载到 `:chunkbridge` 前台服务进程中。
- LevelDB 与 LZ4 使用相同的代码路径；Android 上关闭 mmap，并在构建时检查 dex 是否仍引用 `VarHandle`。

### 相对 LiteChunk 应用的变化

- 新增 `library` 模块，承载公开 API、`:chunkbridge` 服务、引擎加载、压缩包处理与资源；应用不再共享这些类。
- 引擎 asset 路径加上 `chunkbridge/` 前缀，并生成到 `build/generated/` 而不是写进 `src/main/assets`，
  避免与宿主应用的 asset 冲突，也不会有生成文件被提交。
- 新增 `:engine:dumpFormats` 任务生成 `formats.json`，因此 `ChunkBridge.formats()` 不会在宿主进程中加载引擎。
- `:chunkbridge` 是 `dataSync` 前台服务，通过 `startForegroundService` 启动，一次只做一个转换，带进度通知和
  取消按钮。应用里的队列模型不属于 SDK。检测与转换使用各自独立的忙标志，因此在 `DetectionCallback` 里直接
  发起 `convert` 可以成功。
- 取消即结束 `:chunkbridge` 进程（引擎没有中止 API）；`cacheDir/chunkbridge/jobs` 下的作业目录会在服务启动时
  清理。作业结束后服务会多存活两秒，避免紧随其后的检测/转换被空闲停机丢掉；`onDestroy` 会为被迫放弃的作业
  回报 `CANCELLED`。
- 输出可以是 content URI 或绝对路径 `File`；文件先写 `<name>.part` 再重命名。
- 解压上限为 50 万条目、单条目 8 GiB、总计 32 GiB，并保留 zip-slip 防护。
- 错误以 `ErrorCode` 而非展示字符串返回；引擎仍返回稳定的阶段码，由 SDK 映射成 `Stage`。
- 进度通知不再假设宿主存在 launcher Activity；此前没有 launcher 的宿主（kiosk 应用、instrumentation 进程）在
  构造通知时会崩溃。
- `sample` 是一个零依赖的宿主示例应用，用于手动验证。

### 已知限制

- Android 12+ 要求在前台启动前台服务，否则请求会以 `FOREGROUND_NOT_ALLOWED` 失败。
- Android 13+ 需要 `POST_NOTIFICATIONS` 权限，进度通知才可见。即使并不在意通知也建议申请：部分厂商 ROM
  （已在 vivo OriginOS / API 36 上验证）会把「通知不可见的前台服务」判为保活滥用，数秒内杀掉包
  （`am_kill ... due to WithOutCancelNoti`）。同理，应用在后台时开始的长转换可能被这类 ROM 杀掉，
  转换期间请保持宿主可见。
- Android 15+ 对 `dataSync` 前台服务限制每天 6 小时；SDK 每个请求只跑一次转换，超大批量需要自己的可见流程与
  调度。
- 每个进程同一时间只做一个转换（否则 `BUSY`）；转换期间发起的检测会立即返回 `BUSY` 而不是排队；取消之后
  紧接着发出的请求可能约一秒内仍看到 `BUSY`，因为旧进程尚未退出。
- 取消是杀进程，可能留下 `.part` 输出，回调也是尽力而为。
- 除 `Stage` 外没有更细的世界级进度，也没有剩余时间预估。
- 基于 LevelDB 的基岩版世界由捆绑的 leveldb 库写出；更新的基岩版可能使用比捆绑 Chunker 源码更新的格式，
  会被引擎拒绝。
- SDK 不设置 `android:largeHeap`；如果预期处理大世界，需要宿主自行开启（引擎缓冲区会自适应，但更大的堆可以
  减少重试）。
- `:engine:roundTrip` 需要外部 Chunker fixture，缺失时会干净跳过；`:engine:engineDex` 是 `JavaExec` 任务，
  Gradle 会丢弃其配置缓存条目（构建仍然成功）。
- 盔甲架姿势是**近似**映射：基岩版只存 13 个烘焙姿势（`Pose.PoseIndex`），Java 是 6 个部位任意旋转，转换时取
  角度距离最近的姿势，Java 侧的原始角度不保留。`:engine:poseSmoke` 校验这 13 个姿势的既定角度、越界索引与
  往返一致性。

### 验证情况

- `:engine:smokeTest` 与 `:engine:roundTrip`（配合本地 Chunker fixture）通过。
- `:library:testDebugUnitTest`：8 个 JVM 测试，覆盖 `WorldPacker`、`Container` 魔数识别与 `Worlds` 查找。
- Instrumentation（`ConversionEndToEndTest`，5 个用例：目录、检测、非世界文件拒绝、Java -> 基岩 -> Java 往返、
  取消）在 API 27 与 API 30 模拟器上反复通过。API 27 是 `minSdk` 下限，没有前台服务类型 API；API 30 覆盖旧的
  `startForeground` 路径。
- 用 R8 构建的宿主应用（`:sample:assembleRelease`）仍保留 `ChunkerEngine` 与 `SdkConversionService`（用
  `dexdump` 检查），说明 consumer 规则在混淆下有效。
- AAR 内含 `assets/chunkbridge/{engine.jar,formats.json,engine-res/}`，且 `classes.jar` 中没有引擎类
  （引擎只能存在于 dex asset 中）。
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
