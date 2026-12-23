# 集成快速上手

从零开始在一个 Android 应用里完成一次存档转换。本文只覆盖最常见的路径；进程模型、线程、存储布局、
前台服务规则与失败处理见 [INTEGRATION.md](INTEGRATION.md)。文中所有签名均来自 `library` 的公开 API
（`com.frenetic.litechunk.sdk` 包）与 `sample` 示例应用的真实代码。

## 1. 引入依赖

按 [README](../README.md) 的任一方式集成，例如用 Release 的本地 Maven 仓库：

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("libs/chunkbridge-maven") }   // 解压 chunkbridge-sdk-<版本>-maven-repo.zip
    }
}

// app/build.gradle.kts
dependencies {
    implementation("com.frenetic.chunkbridge:chunkbridge:1.0.4")   // 以最新 Release 为准
}
```

`com.frenetic.chunkbridge:api` 由 POM 传递引入，不需要显式声明。

## 2. 初始化

每个进程一次，通常放在 `Application.onCreate()`：

```java
public class MyApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        ChunkBridge.initialize(this);
    }
}
```

这一步只是把引擎 dex 与资源准备好，真正的引擎在服务进程首次 `detect`/`convert` 时才加载。
`initialize` 未调用时，后续调用会抛 `IllegalStateException`。

## 3. 选择目标格式

```java
for (FormatGroup group : ChunkBridge.formats()) {          // "JAVA"、"BEDROCK" 等分组
    for (FormatVersion version : group.getVersions()) {    // 新版本在前
        Log.i("ChunkBridge", version.getDisplayName() + " -> " + version.getFormatId());
    }
}
```

`formats()` 读内置目录，同步、开销极小，可在主线程调用。拿到的 `formatId` 就是稍后
`targetFormatId(...)` 要传的值；输出文件扩展名用 `ChunkBridge.defaultExtension(formatId)` 取。

## 4. （可选）检测输入

```java
ChunkBridge.detect(inputUri, new DetectionCallback() {
    @Override
    public void onFinished(DetectionResult result, ChunkBridgeException error) {
        if (error == null) {
            Log.i("ChunkBridge", result.getEditionLabel() + " " + result.getVersion());
        }
    }
});
```

检测支持世界目录、`.zip`、`.mcworld`、`.rar`、`.7z`、`.tar`、`.gz`。检测需要加载引擎，
因此在 `:chunkbridge` 服务进程中执行并异步回调。

## 5. 转换

下面是 `sample/src/main/java/com/frenetic/chunkbridge/sample/MainActivity.java` 中转换路径的简化版：

```java
ConversionRequest request = new ConversionRequest.Builder()
        .inputUri(inputUri)                    // 或 inputFile(File)：世界目录或压缩包
        .outputUri(outputUri)                  // 或 outputFile(File)：绝对路径，父目录须已存在
        .targetFormatId(selectedFormatId)      // 必填，来自 formats()
        .convertEntities(true)                 // 默认 true
        .build();

ConversionHandle handle = ChunkBridge.convert(request, new ConversionCallback() {
    @Override
    public void onStarted(String requestId) { /* 服务已接受任务 */ }

    @Override
    public void onProgress(double fraction, Stage stage) {
        // fraction 0.0..1.0；stage 是 TERRAIN/ENTITIES/COMPACT/FINISH/UNKNOWN 之一
        progressBar.setProgress((int) (fraction * 100));   // 回调在主线程，可直接操作视图
    }

    @Override
    public void onCompleted(ConversionResult result) {
        Log.i("ChunkBridge", result.getTargetVersion() + ", " + result.getOutputBytes() + " bytes, "
                + result.getElapsedMs() + " ms");
    }

    @Override
    public void onFailed(ChunkBridgeException error) {
        Log.e("ChunkBridge", "convert failed: " + error.getCode());
    }

    @Override
    public void onCancelled(String requestId) { /* 用户取消 */ }
});
```

所有回调都在调用进程的主线程按序投递；`onCompleted`/`onFailed`/`onCancelled` 有且只有一个会被调用。
取消在任意线程调用 `handle.cancel()` 即可。

Builder 每个输入/输出各只能设一个：`inputFile(File)`（世界文件夹或压缩包）、`inputUri(Uri)`
（content URI，来自 `ACTION_OPEN_DOCUMENT` 等）、`outputFile(File)`、`outputUri(Uri)`
（服务以 `"wt"` 模式流式写入）。其余可选项：`leanMode(boolean)`（低内存设备用更小缓冲）、
`overwriteExisting(boolean)`（仅对 `outputFile` 生效）、`deleteSourceArchiveAfterSuccess(boolean)`
（仅对压缩包输入生效）、`notificationTitle` / `notificationText`。

## 6. 前台服务注意事项

- 在 Activity 回调等**应用处于前台**的时机调用 `convert`；后台调用会立即以
  `FOREGROUND_NOT_ALLOWED` 失败。
- Android 13+ 申请 `POST_NOTIFICATIONS`，进度通知才可见。即使不在意通知也建议申请：
  部分厂商 ROM 会把「通知不可见的前台服务」判为保活滥用，数秒内杀掉进程。
- Android 15+ 对 `dataSync` 前台服务有每天 6 小时配额，单次转换远用不完。

## 7. （可选）读写 level.dat

```java
ChunkBridge.inspectLevel(worldDirectory, (info, error) -> {
    if (error != null) return;                 // 目录里没有 level.dat 时是 WORLD_NOT_FOUND
    for (LevelField field : info.fields) {
        // field.id 是 NBT 键；field.kind（KIND_TEXT/KIND_INT/...）决定怎么渲染
    }
});

Map<String, String> changes = new HashMap<>();
changes.put("LevelName", "新名字");
ChunkBridge.applyLevel(worldDirectory, changes, (info, error) -> {
    // info 是写入后重新读取的结果，无需再调一次 inspectLevel
});
```

`worldDirectory` 必须是含 `level.dat` 的目录；从压缩包取出、改完再写回由调用方负责。
值的细节（含三个可写的版本号字段及其风险）见 [INTEGRATION.md](INTEGRATION.md)。

## 8. 常见错误码

| 错误码 | 含义 |
| --- | --- |
| `INPUT_UNREADABLE` | 输入不存在、不可读，或 URI 授权已失效。 |
| `WORLD_NOT_FOUND` | 输入在三层目录内都找不到 `level.dat` 或基岩版 `db/`。 |
| `FORMAT_UNSUPPORTED` | `targetFormatId` 不在 `ChunkBridge.formats()` 中。 |
| `OUTPUT_EXISTS` | `outputFile` 已存在且 `overwriteExisting(false)`。 |
| `BUSY` | 已有转换在进行；结束后重试。 |
| `CANCELLED` | 请求被取消。 |
| `ENGINE_UNAVAILABLE` | 引擎 dex 无法加载（通常是 AAR 损坏或被打包规则裁剪）。 |
| `FOREGROUND_NOT_ALLOWED` | Android 拒绝启动前台服务（见第 6 节）。 |

完整错误码表与逐条排错见 [INTEGRATION.md](INTEGRATION.md)。

## 9. 下一步

- 完整的参考集成：`sample` 模块（`sample/src/main/java/com/frenetic/chunkbridge/sample/MainActivity.java`）。
- 集成测试自己的接入：[INTEGRATION.md](INTEGRATION.md) 的「Testing your integration」一节。
- API 细节：`library/src/main/java/com/frenetic/litechunk/sdk/` 下的 Javadoc。
