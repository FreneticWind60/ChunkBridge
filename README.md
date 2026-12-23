# ChunkBridge SDK

一个面向 Android 应用的 Minecraft 存档转换库：把世界在 **Java 版与基岩版之间互相转换**。转换引擎裁剪自
[Hive Games Chunker](https://github.com/HiveGamesOSS/Chunker)（MIT），以自包含 AAR 发布：引擎 dex 与资源直接打进
AAR（约 1.7 MB），宿主应用不需要安装 Minecraft，也不需要网络。

```java
// Application.onCreate() 里初始化一次
ChunkBridge.initialize(context);

ChunkBridge.convert(
        new ConversionRequest.Builder()
                .inputUri(inputUri)                       // 世界目录、.zip 或 .mcworld
                .outputUri(outputUri)                     // ACTION_CREATE_DOCUMENT 创建的 URI，或 outputFile(File)
                .targetFormatId("BEDROCK_1.26.70")        // 来自 ChunkBridge.formats()
                .build(),
        new ConversionCallback() {
            @Override public void onProgress(double fraction, Stage stage) { /* 0.0 .. 1.0，主线程 */ }
            @Override public void onCompleted(ConversionResult result) { /* 输出已写出 */ }
            @Override public void onFailed(ChunkBridgeException error) { /* error.getCode() */ }
        });
```

## 核心能力

| 能力 | 入口 |
| --- | --- |
| 列出支持的版本与目标格式 | `ChunkBridge.formats()`、`ChunkBridge.formatGroup(id)` |
| 检测世界/压缩包的版本与 edition | `ChunkBridge.detect(File/Uri, DetectionCallback)` |
| 世界目录 / `.zip` / `.mcworld` / `.rar` / `.7z` / `.tar` / `.gz` 转换 | `ChunkBridge.convert(ConversionRequest, ConversionCallback)` |
| 取消正在进行的转换 | `ConversionHandle.cancel()` |
| 读写 `level.dat`（世界详情） | `ChunkBridge.inspectLevel(...)`、`ChunkBridge.applyLevel(...)` |
| 中国版基岩存档检测/加解密（离线） | `ChineseArchive`（普通 XOR `0x80`；`0x90` 仅识别） |

全部在设备本地完成。转换在独立的 `:chunkbridge` 前台服务（`dataSync`）进程中执行，一次一个转换，
其余请求返回 `BUSY`。要求 `minSdk` 27（Android 8.1）、`compileSdk` 35+、AGP 8.x+、JDK 17，无 JNI、无 NDK。

## 快速上手

完整步骤（初始化 → 选格式 → 检测 → 转换 → 取消 → level.dat）见
[docs/quickstart.md](docs/quickstart.md)；进程模型、线程、存储布局与失败处理见
[docs/INTEGRATION.md](docs/INTEGRATION.md)。

### 方式一：GitHub Releases 的本地 Maven 仓库（推荐）

从 [Releases](https://github.com/FreneticWind60/ChunkBridge/releases) 下载
`chunkbridge-sdk-<版本>-maven-repo.zip`，解压到工程里，把仓库指过去：

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("libs/chunkbridge-maven") }   // 解压后的仓库目录
    }
}

// app/build.gradle.kts
dependencies {
    implementation("com.frenetic.chunkbridge:chunkbridge:1.0.4")   // 以最新 Release 为准
}
```

坐标为 `com.frenetic.chunkbridge:chunkbridge`（AAR，传递依赖 `com.frenetic.chunkbridge:api`），
zip 里两者都有，不需要联网解析。

### 方式二：单个 AAR

把 `chunkbridge-<版本>.aar` 拷进 `libs/`，同时**必须**一并加入 `api-<版本>.jar`（引擎 dex 挂载前
`ChunkerEngine` 必须已存在于宿主类加载器）：

```kotlin
dependencies {
    implementation(files("libs/chunkbridge-1.0.4.aar"))
    implementation(files("libs/api-1.0.4.jar"))
}
```

### 方式三：`mavenLocal`

```bash
./gradlew :api:publishToMavenLocal :library:publishReleasePublicationToMavenLocal
```

然后依赖同样的坐标（`mavenLocal()` 加入仓库列表）。

### 方式四：git submodule + 复合构建

源码直编、无需发布，适合同时开发 SDK 与宿主应用（详见
[docs/INTEGRATION.md](docs/INTEGRATION.md) 末节）：

```kotlin
// settings.gradle.kts
includeBuild("chunkbridge") {
    dependencySubstitution {
        substitute(module("com.frenetic.chunkbridge:chunkbridge")).using(project(":library"))
        substitute(module("com.frenetic.chunkbridge:api")).using(project(":api"))
    }
}
```

---

## 贡献者指南

### 模块组成

| 模块 | 内容 |
| --- | --- |
| `api` | 转换契约：`ChunkerEngine` 接口与小型值类型，发布为 `com.frenetic.chunkbridge:api`（纯 Java JAR）。 |
| `engine` | 裁剪版 Chunker 引擎 + `EngineImpl`，R8 打包成 dex（`:engine:engineDex`）。不发布。 |
| `library` | 公开 SDK：门面 API、`:chunkbridge` 服务、引擎加载、压缩包处理（内置 arcana 解压库）、资源。发布为 `com.frenetic.chunkbridge:chunkbridge`。 |
| `sample` | 零依赖宿主示例应用（SAF 选文件、格式列表、检测、转换、取消、日志），也是参考集成实现。不发布。 |

代码导览见 [docs/map.md](docs/map.md)；相较上游 Chunker 的改动见 [docs/change.md](docs/change.md)。

### 构建

需要 `ANDROID_HOME`（或 `local.properties` 的 `sdk.dir`），R8 从 build-tools 取 `d8.jar`。

```bash
./gradlew :library:assembleRelease        # 发布 AAR（自动先跑 :engine:engineDex 与 :engine:dumpFormats）
./gradlew :sample:assembleDebug           # 示例宿主应用
./gradlew :engine:engineDex               # 单独生成引擎 dex（assets/chunkbridge/engine.jar）
```

生成的 `engine.jar` 与 `formats.json` 位于 `build/generated/engineAssets|engineFormats/chunkbridge/`，不入库。
版本号统一由根目录 `gradle.properties` 的 `SDK_VERSION` 管理。

### 测试与验证

桌面 JVM 即可运行的验证任务链（无需安卓设备，任务与 main 类在 `engine/`）：

```bash
./gradlew :library:testDebugUnitTest      # SDK JVM 单元测试（打包、容器识别、世界定位、中国版存档）
./gradlew :engine:smokeTest               # 引擎冒烟
./gradlew :engine:roundTrip               # Java -> 基岩 -> Java 往返（需 Chunker fixture，缺失则跳过）
./gradlew :engine:reverseSmoke            # 基岩 -> Java
./gradlew :engine:poseSmoke               # 盔甲架姿势
./gradlew :engine:metadataCheck           # 基岩 1.26.50+ 区块元数据核对
./gradlew :sample:assembleDebug && ./gradlew :library:connectedDebugAndroidTest   # 需设备/模拟器
```

### 文档索引

- [docs/version.md](docs/version.md) — 版本迭代记录（与 GitHub Releases 同步维护）。
- [docs/quickstart.md](docs/quickstart.md) — 集成快速上手。
- [docs/INTEGRATION.md](docs/INTEGRATION.md) — 集成细节：进程模型、线程、存储布局、失败模式、排错。
- [docs/map.md](docs/map.md) — 仓库结构地图：各目录/文件的职责。
- [docs/change.md](docs/change.md) — 相较于上游 Chunker 的改动。
- [docs/android-api-compat.md](docs/android-api-compat.md) — 引擎在 API 27 上必须避开的 Java 9+ API。
- [docs/armor-stand-poses.md](docs/armor-stand-poses.md) — 盔甲架姿势的双版本映射表。
- [THIRD-PARTY.md](THIRD-PARTY.md) — 第三方组件与许可（MIT / Apache-2.0）。

## 许可

MIT。转换引擎来自 Chunker（MIT，Hive Games）；压缩包解压使用 Arcana（Apache-2.0）。
详见 [LICENSE](LICENSE) 与 [THIRD-PARTY.md](THIRD-PARTY.md)。
