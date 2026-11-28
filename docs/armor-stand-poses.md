# 盔甲架姿势转换：Java ↔ Bedrock

这份文档总结 LiteChunk / ChunkBridge SDK 里盔甲架（`minecraft:armor_stand`）姿势转换的实现方式，供需要做同类转换的项目直接照搬。代码在 `sdk/engine/src/main/java/com/frenetic/litechunk/entities/ArmorStandPoses.java`（约 210 行，无第三方依赖，只依赖 Chunker 的 NBT 类）。

---

## 1. 为什么这件事不是"字段拷贝"

两个版本用完全相反的方式描述同一个东西：

| | Java Edition | Bedrock Edition |
| --- | --- | --- |
| 存放位置 | 实体 NBT 的 `Pose` 复合标签 | 实体 NBT 的 `Pose` 复合标签 |
| 内容 | 6 个部位 × 3 个欧拉角，任意度数 | 一个整数 `PoseIndex`（0–12）+ `LastSignal` |
| 表达能力 | 连续、任意姿势 | 13 个烘焙好的动画，离散 |
| 手臂显隐 | `ShowArms`（默认 0 = 不显示） | 永远有手臂，没有开关字段 |

所以方向不同、损失也不同：

- **Java → Bedrock 有损**：任意姿势必须压到 13 个里最近的一个。
- **Bedrock → Java 无损**（就姿势而言）：索引查表即可。
- **手臂只有单向**：Java 关手臂的架子转过去会有手臂，再转回来也回不到隐藏状态——基岩没有地方记录这个选择。

Java 实体长这样（1.9 之后每个盔甲架都有 `Pose`）：

```snbt
Pose: {
  Body:     [0.0f, 0.0f, 0.0f],
  Head:     [-15.0f, 0.0f, 0.0f],
  LeftArm:  [-110.0f, 35.0f, 0.0f],
  LeftLeg:  [5.0f, -3.0f, -3.0f],
  RightArm: [-110.0f, -35.0f, 0.0f],
  RightLeg: [-5.0f, 3.0f, 3.0f]
}
```

基岩实体长这样（注意**不是**根级的裸 `PoseIndex`，而是嵌在 `Pose` 里）：

```snbt
Pose: {
  PoseIndex: 5,
  LastSignal: 0
}
```

`LastSignal` 是"上一次被红石信号改姿势"的标记，转换时写 `0`（从未被驱动过）即可，客户端不拿它做姿势计算。

---

## 2. 十三个姿势的对照表

索引顺序**不是猜的**，它等于 Mojang 自己的 `animation_controllers/armor_stand.animation_controllers.json` 里 `variable.armor_stand.pose_index == N` 分支的顺序，也就是客户端实际 switch 的顺序。角度来自与基岩动画同源的 Java 数据包（`armor_stand.animation.json` 的换算结果），不是手工估的。

部位顺序固定为 `Body, Head, LeftArm, LeftLeg, RightArm, RightLeg`，每个三个分量是 `[x, y, z]` 角度（度）。

| Index | 姿势名 | Body | Head | LeftArm | LeftLeg | RightArm | RightLeg |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 0 | default_pose | 0,0,0 | 0,0,0 | -10,0,-10 | -1,0,-1 | -15,0,10 | 1,0,1 |
| 1 | no_pose | 0,0,0 | 0,0,0 | 0,0,0 | 0,0,0 | 0,0,0 | 0,0,0 |
| 2 | solemn_pose | 0,0,2 | 15,0,0 | -30,15,15 | -1,0,-1 | -60,-20,-10 | 1,0,1 |
| 3 | athena_pose | 0,0,2 | -5,0,0 | 10,0,-5 | -3,-3,-3 | -60,20,-10 | 3,3,3 |
| 4 | brandish_pose | 0,0,-2 | -15,0,0 | 20,0,-10 | 5,-3,-3 | -110,50,0 | -5,3,3 |
| 5 | honor_pose | 0,0,0 | -15,0,0 | -110,35,0 | 5,-3,-3 | -110,-35,0 | -5,3,3 |
| 6 | entertain_pose | 0,0,0 | -15,0,0 | -110,-35,0 | 5,-3,-3 | -110,35,0 | -5,3,3 |
| 7 | salute_pose | 0,0,0 | 0,0,0 | 10,0,-5 | -1,0,-1 | -70,-40,0 | 1,0,1 |
| 8 | riposte_pose | 0,0,0 | 16,20,0 | 4,8,237 | -14,-18,-16 | 246,0,89 | 8,20,4 |
| 9 | zombie_pose | 0,0,0 | -10,0,-5 | -105,0,0 | 7,0,0 | -100,0,0 | -46,0,0 |
| 10 | cancan_a_pose | 0,22,0 | -5,18,0 | 8,0,-114 | -111,55,0 | 0,84,111 | 0,23,-13 |
| 11 | cancan_b_pose | 0,-18,0 | -10,-20,0 | 0,0,-112 | 0,0,13 | 8,90,111 | -119,-42,0 |
| 12 | hero_pose | 0,8,0 | -4,67,0 | 16,32,-8 | 0,-75,-8 | -99,63,0 | 4,63,8 |

几个容易踩错的地方：

- 索引 1 是 `no_pose`（真正的全零），索引 0 是 `default_pose`（带一点自然下垂）——两者不相等，别把 0 当"无姿势"。
- 索引 8（riposte）和 10/11（can can）的分量有大于 180 的值（237、246），这是原始动画数据，不是笔误；比较时必须做角度归一化，否则会被算成远处姿势。
- 总共 13 个，`PoseIndex = 13` 不是有效姿势，不要 clamp 到 12。

---

## 3. Java → Bedrock：最近姿势匹配

### 3.1 算法

对每个 Java `Pose`，把 18 个数字（6 部位 × 3 轴）与 13 个候选逐一比较，取平方角度距离最小的索引：

```
distance(javaPose, candidate) = Σ_bones Σ_axes (wrap(java[bone][axis]) - wrap(candidate[bone][axis]))²
nearest = argmin(distance)
```

要点：

1. **先归一化再作差**。`350°` 和 `-10°` 是同一个角度，必须折到 `(-180, 180]` 再减，否则两个工具写出的等价姿势会被判成相差 360°。
2. **不做加权**。头部和手臂错一点在视觉上比腿错一点更明显，但加权会引入调参和主观判断；纯平方距离的结果与游戏自带的"循环切换姿势"行为一致（它也是取最近烘焙姿势）。
3. **平手取最小索引**（用严格 `<` 比较），保证同样输入永远得到同样输出——转换结果需要可复现。
4. 距离用 `long` 累加（18 项、每项最大约 32400），避免 `int` 在极端输入下溢出。

### 3.2 代码骨架

```java
static int nearest(CompoundTag javaPose) {
    int best = 0;
    long bestDistance = Long.MAX_VALUE;
    for (int index = 0; index < POSES.length; index++) {
        long distance = distance(javaPose, POSES[index]);
        if (distance < bestDistance) {
            bestDistance = distance;
            best = index;
        }
    }
    return best;
}

private static long distance(CompoundTag javaPose, float[][] candidate) {
    long total = 0L;
    for (int bone = 0; bone < BONES.length; bone++) {
        float[] actual = readBone(javaPose, BONES[bone]);
        for (int axis = 0; axis < 3; axis++) {
            float delta = wrap(actual[axis]) - wrap(candidate[bone][axis]);
            total += (long) (delta * delta);
        }
    }
    return total;
}

private static float wrap(float degrees) {
    float wrapped = degrees % 360F;
    if (wrapped > 180F) {
        wrapped -= 360F;
    } else if (wrapped <= -180F) {
        wrapped += 360F;
    }
    return wrapped;
}
```

### 3.3 写出基岩标签

```java
static void toBedrock(CompoundTag actor, CompoundTag javaEntity) {
    Tag<?> raw = javaEntity.get("Pose");
    if (!(raw instanceof CompoundTag pose)) {
        return;                     // 没有 Pose 就不写，让基岩用自己默认的姿势
    }
    CompoundTag written = new CompoundTag(2);
    written.put("PoseIndex", nearest(pose));
    written.put("LastSignal", 0);
    actor.put("Pose", written);
}
```

注意"没有 `Pose` 就什么都不写"这个选择：正常 Java 存档一定有 `Pose`，但手改的、或被别的工具裁过的存档可能没有。这时候**保留基岩默认**比凭空塞一个姿势更安全——存档从没要求过那个姿势。

---

## 4. Bedrock → Java：查表 + 手臂修复

```java
static void toJava(CompoundTag javaEntity, CompoundTag actor) {
    javaEntity.put("ShowArms", (byte) 1);       // 见下

    Tag<?> raw = actor.get("Pose");
    if (!(raw instanceof CompoundTag pose)) {
        return;
    }
    Object index = pose.contains("PoseIndex") ? pose.get("PoseIndex").getBoxedValue() : null;
    if (!(index instanceof Number number)) {
        return;
    }
    int value = number.intValue();
    if (value < 0 || value >= COUNT) {
        return;                                  // 越界不 clamp
    }
    CompoundTag javaPose = new CompoundTag(BONES.length);
    for (int bone = 0; bone < BONES.length; bone++) {
        ListTag<FloatTag, Float> rotation = new ListTag<>(TagType.FLOAT, 3);
        for (int axis = 0; axis < 3; axis++) {
            rotation.add(new FloatTag(POSES[value][bone][axis]));
        }
        javaPose.put(BONES[bone], rotation);
    }
    javaEntity.put("Pose", javaPose);
}
```

`ShowArms` 那行是**必须的**，也是这个功能最容易漏的一步：基岩盔甲架永远有手臂、没有开关；Java 的 `ShowArms` 默认是 0（不显示）。只写姿势不写这个字段，结果就是"腿会动，手臂没了"——姿势完全正确，看起来却像转换坏了。

这个方向不可逆：Java 里关掉手臂的架子转过去会有手臂，再转回来仍然是 `ShowArms: 1`。基岩没有字段能记录"原本是隐藏的"，所以只能选更接近原貌的那一边。

越界索引（比如 `PoseIndex: 20`）**直接返回、不 clamp**：写出这种值的工具本来就没按格式来，把它悄悄改成 12 会把"这个存档有问题"的事实藏起来。

---

## 5. 接入点

转换流程里只需要两处调用，都在"按 identifier 分派"的位置：

**Java → Bedrock**（`BedrockActorBuilder.build`，在按 identifier 的 else-if 链里加一支）：

```java
} else if (ArmorStandPoses.ARMOR_STAND.equals(identifier)) {
    ArmorStandPoses.toBedrock(actor, javaEntity);
} else if (COMMAND_BLOCK_MINECART.equals(identifier)) {
    ...
```

**Bedrock → Java**（`BedrockToJava.translate`，在其它实体属性处理之前）：

```java
String identifier = actor.getString("identifier", null);
if (identifier == null || identifier.isEmpty()) {
    identifier = id.get();
}
if (ArmorStandPoses.ARMOR_STAND.equals(identifier)) {
    ArmorStandPoses.toJava(javaEntity, actor);
}
JavaEntityStates.apply(javaEntity, actor, identifier, version, source, target);
...
```

放的位置有讲究：必须在通用的状态/装备/变种处理**之前**写 `Pose` 和 `ShowArms`，否则后写的通用逻辑可能覆盖（本项目的通用逻辑不碰这两个字段，但别的项目不一定）。

注意 Bedrock 的 identifier 不总是在实体 NBT 里——有的存档靠实体类型表推断。本项目的做法是"先读 NBT 的 `identifier`，没有就用映射表算出来的 id"，两个位置都判一次。

---

## 6. 边界情况清单

| 情况 | 处理 | 原因 |
| --- | --- | --- |
| Java 实体没有 `Pose` | Java→Bedrock 不写 `Pose` | 保留基岩默认，不发明数据 |
| `Pose` 不是化合物 | 直接返回 | 格式不对，宁可不动 |
| Java `Pose` 缺某个部位 | 该部位按 `[0,0,0]` 参与距离计算 | Java 自身的默认值就是零旋转，野外半截存档很常见 |
| 部位里元素不足 3 个 | 缺的轴按 0 | 同上 |
| Java 角度是 `350` / `-370` | 归一到 `(-180,180]` 再比较 | 等价角度不能因为书写方式被判成不同姿势 |
| 基岩 `PoseIndex` 越界 | 不生成 `Pose` | 来源数据本身不合法，不替它掩盖 |
| 基岩没有 `Pose` 标签 | 不生成 `Pose`（但仍写 `ShowArms`） | 姿势未知，手臂仍应可见 |
| 距离平手 | 取最小索引 | 结果可复现 |
| 输出确定性 | 只依赖输入数值，无哈希/时间/随机 | 同一存档两次转换结果一致（本项目的其它实体排序不保证，但姿势是确定的） |

---

## 7. 怎么验证

### 7.1 单元级（桌面 JVM，不需要游戏）

本项目用 `main()` 程序而不是 JUnit（`sdk/engine/src/test/java/com/frenetic/litechunk/entities/PoseSmoke.java`，约 220 行），`./gradlew :engine:poseSmoke` 跑。断言覆盖：

- 13 个索引的 Java 角度 → `nearest()` 必须回到自身索引（反向验证表没抄错）；
- `350°`/`359°` 等价于 `-10°`/`-1°`（归一化生效）；
- 任意姿势算出的索引落在 `0..12`；
- 13 个索引 Java→Bedrock→Java 往返完全一致（角度逐位相等）；
- 越界 `PoseIndex` 不产生 Java `Pose`；
- 无 `Pose` 的 Java 实体不产生基岩 `Pose`；
- 部分部位缺失也能解析、不抛异常；
- 真正调用 `BedrockActorBuilder.build(javaStand, 1L)` 时输出的 `PoseIndex` 正确，且无 `Pose` 的架子输出里没有 `Pose`；
- 每次往返都检查 `ShowArms == 1`（这条就是"手臂丢失"那个 bug 的回归测试）。

### 7.2 端到端（真机）

造一个"姿势样本存档"，让视觉一次看全 13 个姿势，比逐个摆要快得多：

1. 起一个原版 Java 服务器（1.20.1 即可），世界设为超平坦、`difficulty=peaceful`、关结构生成。
2. 放一个数据包，`load` 函数里 `forceload` 一片区域，然后 13 条 `summon` 命令生成盔甲架，x 按 `-18, -15, …, 18` 排开，名字写成 `0 default`、`1 no_pose` 等，`Pose` 直接写成第 2 节表格里的角度，并加 `NoGravity:1b, Invulnerable:1b, ShowArms:1b`。
3. `save-all flush` 后关闭，把世界打成 zip。
4. 手机端转换 Java→基岩，导入游戏看 13 个架子是否各自保持姿势（而不是全部变成同一个默认姿势）。
5. 再把基岩世界的存档转回 Java，看姿势是否还原、手臂是否还在。

用服务器而不是手搓 NBT 的好处：`Pose` 由游戏自己写一遍，顺便验证了我们的角度写法和游戏解析一致。踩过的坑：数据包第一次跑完不要立刻删配置，要先确认 `entities/r.0.0.mca` 不是 0 字节——世界没存下来时转换结果会是空的，容易误判成转换 bug。

---

## 8. 移植清单（给同类项目）

1. 先确认目标项目的实体分派层在哪儿：Java→基岩、基岩→Java 各一个"按 identifier 分支"的点。
2. 抄第 2 节的表（**照抄索引顺序**，不要按字母或按出现顺序重排）。
3. 实现 `wrap` → `distance` → `nearest` → `toBedrock` / `toJava`。
4. Java→基岩：只在源实体有 `Pose` 时写 `Pose:{PoseIndex, LastSignal:0}`。
5. 基岩→Java：**无条件写 `ShowArms:1`**，再查表写六个部位；索引越界就不写。
6. 补一条回归测试断言 `ShowArms`——否则这个 bug 一定会再出现一次。
7. 端到端用服务器 + 数据包批量生成 13 个架子，一次看全，比单个摆快十倍。
8. 明确告诉用户这是**近似**：任意 Java 姿势转基岩会落到最近的烘焙动画，且不可逆。

### 本次实现没有覆盖的部分

- 其它开关属性（`Invisible`、`Marker`、`Small`、`NoBasePlate`、`DisabledSlots`）：本项目没处理，移植时按目标版本各自核对，基岩侧对应的字段和默认值都不一样。
- 装备与手持物：由通用的装备转换逻辑负责，和姿势无关。
- 自定义模型/皮肤：`SkinID` 等属于另一个话题。

---

## 9. 数据来源

- 索引顺序：Mojang `bedrock-samples` 仓库的 `resource_pack/animation_controllers/armor_stand.animation_controllers.json`（`variable.armor_stand.pose_index == N` 分支）。
- Java 角度：与基岩动画同源的 Java 数据包（`armor_stand.animation.json` 换算），核对过 13 个姿势与游戏内表现一致。
- 上游 Chunker（本项目引擎的基础）没有姿势支持，这一层是本项目补的。

代码位置：

- `sdk/engine/src/main/java/com/frenetic/litechunk/entities/ArmorStandPoses.java`
- `sdk/engine/src/test/java/com/frenetic/litechunk/entities/PoseSmoke.java`
- 接入点：`sdk/engine/src/main/java/com/frenetic/litechunk/entities/BedrockActorBuilder.java:193`、`sdk/engine/src/main/java/com/frenetic/litechunk/entities/BedrockToJava.java:117`
