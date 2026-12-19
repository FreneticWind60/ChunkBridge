# Version

**English** | [简体中文](VERSION.zh-CN.md)

## 1.0.5

The bundled engine moves from Chunker 1.22.0 to 1.22.1. Converting a Java world to Bedrock 1.26.60 or 1.26.70 now
writes the chunk metadata and blending versions those clients expect. The SDK also gains offline inspection,
decryption and encryption of ordinary mainland-China Bedrock world archives (`ChineseArchive`).

### What changed

- Bedrock 1.26.70 targets write metadata version 8 instead of falling back to the 1.26.60 value (6).
- The blending data version is 11 for 1.26.60 and 12 for 1.26.70, up from 10 for both.
- Block, entity and item mappings, the supported format list and the SDK API are unchanged. The Build 3 performance
  tuning is retained.
- `ChineseArchive.inspect(File)` classifies a ZIP as an ordinary archive, ordinary China XOR (`0x80`), unsupported
  secondary encryption (`0x90`), mixed, damaged or not a Bedrock archive. It does not modify the source.
- `ChineseArchive.decrypt` / `encrypt` write a separate ZIP and stream file data. With no manual key, encryption uses
  the ordinary default key. Automatic decryption tries that default first (validating the `.ldb` footer), then
  derives a key from `CURRENT` and the `MANIFEST` name, accepting it only after the same check. A non-blank
  hexadecimal key is used as a manual override; short keys follow the upstream last-eight-bytes / zero-padding rule.
  `decryptWorldInPlace` / `encryptWorldInPlace` serve extracted world directories for the host app's conversion
  staging area. Duplicate entries, traversal paths and links are rejected rather than overwritten.
- Secondary encryption (`0x90`, AES-128-CFB8) is detected but **not decrypted or encrypted**. Its key is not in the
  archive and no offline derivation is implemented. Mixed, damaged and unsupported archives are refused without
  writing output.

### Verification

- A Java 26.3 fixture converted with `:engine:engineCli` to Bedrock 1.26.50, 1.26.60 and 1.26.70 produced metadata
  versions 4, 6 and 8, and blending versions 10, 11 and 12 respectively. All 1,830 columns in each output passed the
  dictionary hash and blending checks in `:engine:metadataCheck`.
- `:engine:smokeTest`, `:engine:reverseSmoke`, `:engine:poseSmoke`, and the SDK unit tests passed.
- The Chinese archive JVM suite covers round trips, wrong keys, traversal, mixed archives, automatic derivation, the
  default-key-first fallback, extracted-directory transforms and refusal of `0x90`; `:library:testDebugUnitTest`
  passed after the final automatic-key change.

## 1.0.4

Villagers keep their profession, their trades and their age when a Java world becomes a Bedrock one, and come back
with the same profession on the return trip.

### What changed

- Villager component groups are written with their bare names (`farmer`, `librarian`, `nitwit`, `adult`, `baby`).
  Bedrock ignores a group that carries the `minecraft:` prefix, which left every villager unemployed.
- `Variant` (profession) and `MarkVariant` (biome) are written alongside the groups, because commands, spawn eggs and
  the game's own older logic read the numbers rather than the groups.
- The age group is written explicitly (`+adult -baby` or `+baby -adult`); villagers have no age field, so a missing
  group made every one of them a baby.
- The reverse direction reads only positive groups (a definition of `-baby` no longer counts as "is a baby") and falls
  back to `Variant` / `MarkVariant` when the groups are missing.
- Zombie villagers get the same treatment, since their groups are bare names too.

### Verification

`:engine:smokeTest` (includes the new villager cases), `:engine:poseSmoke`, `:engine:reverseSmoke`,
`:library:testDebugUnitTest`, and a round trip of a Java world with two nitwits and twenty-three unemployed villagers:
the Bedrock side came out as `Variant:14` + `+nitwit`, `Variant:0` + `+unskilled`, one baby, and the return trip
restored `minecraft:nitwit` / `minecraft:none` plus the `Age` of that one baby.

### Still limited

- Bedrock stores fourteen professions; every Java profession has a Bedrock counterpart, but the mapping is by name and
  a modded profession falls back to `unskilled`.
- The biome label (`MarkVariant`) is written only for the seven vanilla villager types; anything else stays plains.

## 1.0.3

The engine inside the SDK moves from Chunker 1.21.0 to 1.22.0, which brings Java 26.4 and Bedrock 1.26.70.

### What changed

- Bedrock 1.26.50 and newer get the chunk metadata the game writes next to every column
  (`LevelChunkMetaDataDictionary` in the level plus a `MetaDataHash` per column). Without it those versions read the
  converted chunks as stale and re-generate or discard them, so a world could arrive looking half empty.
- Bedrock columns are only read when they carry a version key, which stops half-written columns from turning into empty
  chunks on the way back.
- Skulls from saves older than 1.12 keep their `Owner` texture instead of falling back to a plain head.
- Java 26.4 stores biomes per block rather than in 4×4×4 cells. The writer now emits the new `noise_biomes` palette
  plus the per-block `biomes` palette, and the reader accepts both; targeting an older Java version still writes the
  4×4×4 grid.
- Bedrock 1.26.70 is a target and source: brittle ice, the calcite and packed ice brick families, snow bricks, the
  chiseled variants, `MUSIC_DISC_FLURRY`, `ICE_BALL`, the `FREEZING` effect and potion, the jukebox `playlist_mode`
  and the new note block instruments.
- The frostbite and the ice ball convert. Frostbite is the cold zombie at 24 health with its mode switcher properties;
  the ice ball is a projectile the game owns, so its actor carries only the identifier.
- The engine payload reports `1.22.0`.

### Verification

`:engine:smokeTest` (including the entity table checks for both new entities), `:engine:poseSmoke`,
`:engine:reverseSmoke`, `:engine:levelTest` on a Java and a Bedrock world, `:library:testDebugUnitTest`, and
`:engine:engineDex` for the Android payload.

### Still limited

- Per-block Java biomes are downsampled to Bedrock's 4×4×4 cells, because that is what the Bedrock format stores.
- The 1.22.0 block, item and entity tables come from the 1.26.70.26 behaviour pack; the frostbite and ice ball rows are
  the only entries written by hand rather than generated.

## 1.0.2

Two conversion gaps, both on the world-details side rather than the block data.

### What changed

- `DataVersion`, `StorageVersion` and `NetworkVersion` are writable through `applyLevel`. They used to be exposed as
  read-only on the grounds that changing them does not upgrade the chunk data — which is still true, and the fields
  keep their explanatory hint. `StorageVersion` lives in the Bedrock file header rather than in the NBT, so the write
  path re-reads the header when verifying. `DataVersion` is accepted for Java worlds and the other two for Bedrock
  ones; a field sent to the wrong edition is ignored.
- Armor stand poses convert in both directions. Bedrock stores one of thirteen baked poses (`Pose.PoseIndex`), Java
  stores six independently rotated parts, so the nearest pose by angle distance is written and `ShowArms` is set when
  coming back — without it the stand would arrive with the right pose and no arms.
- No public API was removed or changed in shape; 1.0.2 is source- and binary-compatible with 1.0.1. The engine payload
  still reports `1.21.0`.

### Verification

`:engine:levelTest` writes and reads back `DataVersion` / `StorageVersion` on both editions, `:engine:poseSmoke`
covers the thirteen poses, the round trip and `ShowArms`, and both were checked on a device against a purpose-built
world with thirteen armor stands (Java 1.20.1 → Bedrock → Java).

## 1.0.1

Adds the world-details API LiteChunk used to reach through the engine directly, so a host app can drop the engine
module entirely and keep only the SDK.

### What changed

- `ChunkBridge.inspectLevel(File, LevelCallback)` and `ChunkBridge.applyLevel(File, Map<String, String>, LevelCallback)`
  run in the `:chunkbridge` process and hand back the engine's `LevelInfo` unchanged (`LevelField`, `LevelNote`).
- Level reads and writes take their own busy flag (`editing`): a running conversion still answers `BUSY`, but a
  conversion can be started from the `LevelCallback` and vice versa, which is what a details screen does.
- `LevelInfo` crosses the process boundary as a `Bundle` (`internal/LevelBundle`) because `api` is a plain Java
  library and cannot implement `Parcelable`.
- No public API was removed; 1.0.1 is source- and binary-compatible with 1.0.0. The engine payload is unchanged
  (still `1.21.0`), so the AAR only grows by the new facade methods.

### Consuming it

Both supported ways are documented in the README: published AAR / `mavenLocal`, or a Git submodule with
`includeBuild` — the latter is how LiteChunk consumes the SDK and it needs no publishing step.

## 1.0.0

First standalone release of the SDK, split out of the LiteChunk app.

### What it is

- An Android library (`com.frenetic.chunkbridge:chunkbridge`) that converts Minecraft worlds between Java Edition and
  Bedrock Edition, with the conversion engine embedded in the AAR. The host app does not need LiteChunk or Minecraft
  installed, and no network access is used.
- A stable contract artifact (`com.frenetic.chunkbridge:api`) whose `ChunkerEngine` interface is loaded by the host
  class loader before the engine dex is attached.
- Public surface: format catalog, edition/version detection, asynchronous conversion with progress and cancellation,
  typed errors. No UI, no `level.dat` editing, no file browser, no import intents.

### Engine

- Chunker-based engine (`com.frenetic.litechunk.engine.EngineImpl`), engine version `1.21.0`, covering Java Edition
  and Bedrock Edition formats up to the newest versions known to the bundled Chunker sources (Java 26.3.0 /
  Bedrock 1.26.60 at the time of writing).
- Packaged with R8 for `min-api 27`: the engine dex and its resources are assets (`chunkbridge/engine.jar`,
  `chunkbridge/engine-res/`), loaded inside a `:chunkbridge` foreground service through a `DexClassLoader`.
- The LevelDB and LZ4 code paths are the ones used by the app; mmap is disabled on Android, and the dex is checked for
  `VarHandle` references at build time.

### Changes relative to the LiteChunk app

- New module `library` holding the public API, the `:chunkbridge` service, engine loading, archive handling and
  resources; the app no longer shares these classes.
- Engine asset paths namespaced to `chunkbridge/` and generated into `build/generated/` instead of being written into
  `src/main/assets`, so a host app's own assets cannot collide and no generated file is committed.
- New `:engine:dumpFormats` task produces `formats.json`, so `ChunkBridge.formats()` never loads the engine in the host
  process.
- The `:chunkbridge` service is a foreground service (`dataSync`) started with `startForegroundService`, one
  conversion at a time, with a progress notification and a cancel action. The app's queue model is not part of the
  SDK. Detection and conversion have separate busy flags, so a `convert` issued from `DetectionCallback` works.
- Cancellation kills the `:chunkbridge` process (the engine has no abort API); job directories under
  `cacheDir/chunkbridge/jobs` are swept on service start. The service lingers for two seconds after a job so that a
  follow-up detect/convert is not dropped by an idle stop, and `onDestroy` reports `CANCELLED` for a job it had to
  abandon.
- Output can be a content URI or an absolute `File`; files are written through `<name>.part` and renamed.
- Archive extraction is capped at 500,000 entries, 8 GiB per entry and 32 GiB total, with the same zip-slip guard as
  the app.
- Errors are reported as `ErrorCode` values instead of display strings; the engine still returns stable stage codes,
  which the SDK maps to `Stage`.
- The progress notification no longer assumes that the host has a launcher activity; a host without one (kiosk apps,
  instrumentation processes) previously crashed while building the notification.
- The `sample` module is a zero-dependency host app used for manual verification.

### Known limitations

- Android 12+ requires the foreground service to be started while the app is in the foreground; otherwise the request
  fails with `FOREGROUND_NOT_ALLOWED`.
- Android 13+ requires `POST_NOTIFICATIONS` for the progress notification to be visible. Request it even when the
  notification is not interesting to the user: some vendor ROMs (verified on Vivo OriginOS / API 36) treat a foreground
  service whose notification cannot be seen as a keep-alive abuse and kill the package within seconds
  (`am_kill ... due to WithOutCancelNoti`). For the same reason, a long conversion started while the host app is in the
  background may be killed by such ROMs; keep the host visible for the duration.
- Android 15+ caps `dataSync` foreground services at six hours per day; the SDK runs one conversion per request, so a
  large batch needs a user-visible flow and its own scheduling.
- One conversion per process at a time (`BUSY` otherwise); a detection requested during a conversion fails with `BUSY`
  immediately instead of waiting, and a request sent right after a cancellation may see `BUSY` for about a second
  while the old process exits.
- Cancellation is a process kill, so a `.part` output may be left behind and the callback is best-effort.
- No per-world progress detail beyond `Stage`; no estimated remaining time.
- LevelDB-backed Bedrock worlds are written with the bundled leveldb library; worlds produced by very new Bedrock
  versions may use formats newer than the bundled Chunker sources and are rejected by the engine.
- The SDK does not set `android:largeHeap`; the host must if it expects large worlds (the engine's buffers adapt, but
  a larger heap reduces retries).
- `:engine:roundTrip` needs external Chunker fixtures and skips cleanly when they are absent; `:engine:engineDex` is a
  `JavaExec` task, so Gradle discards its configuration cache entry (the build still succeeds).
- Armor stand poses are a **nearest match**: Bedrock stores one of thirteen baked poses (`Pose.PoseIndex`) while Java
  keeps six independently rotated parts, so the closest pose by angle distance is written and the Java angles are not
  preserved. `:engine:poseSmoke` checks the thirteen canonical rotations, out-of-range indices and the round trip.

### Verification

- `:engine:smokeTest` and `:engine:roundTrip` (with local Chunker fixtures) pass.
- `:library:testDebugUnitTest`: 8 JVM tests for `WorldPacker`, `Container` sniffing and `Worlds` lookup.
- Instrumentation (`ConversionEndToEndTest`, 5 tests: catalog, detect, non-world rejection, Java -> Bedrock -> Java
  round trip, cancel) passes repeatedly on API 27 and API 30 emulators. API 27 is the `minSdk` floor and has no
  foreground service type APIs; API 30 covers the legacy `startForeground` path.
- A host app built with R8 (`:sample:assembleRelease`) keeps `ChunkerEngine` and `SdkConversionService` (checked with
  `dexdump`), so the consumer rules work when minified.
- The AAR contains `assets/chunkbridge/{engine.jar,formats.json,engine-res/}` and no engine classes in `classes.jar`
  (the engine must only live in the dex asset).
- Real saves on a physical device (Vivo V2505A, Android 16 / API 36), run through `RealWorldConversionTest`:
  - Java 1.20.1 world, 1.4 GB zip (1,418,765,922 bytes) -> `JAVA_1.20.0`: 562 s, output 504,112,174 bytes with 302
    entries (`level.dat`, `region/*.mca`, `DIM1/`, `DIM-1/`); the written `level.dat` reports `DataVersion` 3463,
    i.e. Minecraft 1.20.0.
  - Java 26.3 world, 1.1 MB zip -> `BEDROCK_1.26.60`: 5.2 s, output 589,082 bytes containing `db/*.ldb`,
    `db/CURRENT`, `db/MANIFEST-*` and `level.dat`.
- The `dataSync` six-hour cap (Android 15+) is still documented from the platform rules, not from a device run: the
  runs above stay well under it.

### Repository layout

| Path | Contents |
| --- | --- |
| `api/` | Published contract: `ChunkerEngine`, `ConversionOptions`, `Detection`, format types. |
| `engine/` | Chunker sources, `EngineImpl`, `level.dat` editor, desktop test mains, R8 packaging. |
| `library/` | Published SDK: public API, `:chunkbridge` service, engine loader, archive handling, resources, tests. |
| `sample/` | Minimal host app used for manual checks. |
| `docs/` | `INTEGRATION.md` and `android-api-compat.md`. |

### Artifacts

- `library/build/outputs/aar/library-release.aar` — AAR with the engine payload.
- `build/repo/` — Maven repository produced by `:api:publish` / `:library:publish`.
- `~/.m2/repository/com/frenetic/chunkbridge/` — artifacts from `publishToMavenLocal`.
