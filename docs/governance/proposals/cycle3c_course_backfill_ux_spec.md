# Cycle 3C 产品与交互规格书：48 讲原声精讲全量回灌 + 每步变招感知与首屏零滚屏学谱重构（`SPEC-CYCLE3C`）

- **版本**：v1.0 · **日期**：2026-12-29 · **起草人**：首席产品经理 / 项目经理（PM & PjM）
- **关联决策**：`DEC-001`（内测零付费墙）、`DEC-002`（同一底盘 + 标准/Pro 双视角）、`DEC-008`（提交隔离归零）、`DEC-011`（GitHub Release 发版规范）、`DEC-012`（Cycle 3C 立项拍板）
- **代码与数据基线**：代码 `faeb32e` / 治理 `7be8337`（`v0.1.0-beta.1`） · 48 讲验收稿 `dc77e79`（1,218,472 字，655 条变例，11,178 个步槽）

---

## 0. 本轮要打透的创始人原话命题

> **「开始回灌，确保在学习黄丹青棋谱的时候能够知道每一步有多少变招，每一步走的原因是什么。优化用户体验」**

经过 Cycle 3B 收官，App 底盘与离线启发式解说（`FB-002`）已站稳，但 121.8 万字《布局一点通》48 讲大师原声逐着验收稿尚未进入棋盘，且当前课程打谱台仍存在 **4 处核心体验断层**：
1. **数据尚未入库**：`lines.comments` 全库 655 条课程变例仍为 `NULL`，`course_vars.quote` 仍含 197 处段落漂移与 ASR 错字，`course_vars.explanation` 仍是冷冰冰的「视频 xx:xx 逐帧核验」元数据。
2. **看不出每一步有多少变招**：`CoursePanels.CourseBar` 把全讲 12~26 条变例平铺成长横条，学到某一步时完全不知道「这一步共几变 / 下一步会不会分叉 / 哪里是分叉口」，也不能在当前局面一键原地切变。
3. **每走一步都要上下滚屏看原因**：收起视频（95% 离线学谱场景）时，`StudyScreen.kt:349` 将棋盘高度硬设为 `viewport - 52.dp`，导致整块「为什么走这步」卡片全部掉出首屏以下，每点一次「下一步」都得反复下拉再上划。
4. **多套解说叠床架屋、主次倒置**：`CourseNotesPanel`（整条变例综述 + 整讲长讲义）压在 `CurrentMovePanel` 上方，本末倒置；`CurrentMovePanel` 内又同时堆叠原始 `"棋谱注释：..."`、`CoachNarrator` 启发式解说与 `CourseNotesAnchor` 讲义框，极易重复或互相打架。

---

## 一、三层数据回灌规范（零 Schema 破坏、`schema_version = 1`、100% 可复现）

严格沿用仓库三层内容治理架构：**验收源（`docs/courses/`）→ 原始结构层（`content/`）→ App 只读离线库（`core-data/.../xiangqi_knowledge.db`）**，杜绝手工改库。

### 1.1 逐着双层评论与变例元数据编码协议（兼容 `schema_version = 1`）

实查 `KnowledgeDbWriter.lines()` 与 `KnowledgeBase.parseComments()` 可知：`lines.comments` 已原生存储为 `JSON Array<String?>`，按步下标 `0..moves.lastIndex` 映射到 `BookLine.comments` 和 `StudyGame.comments[ply]`（1-based），**无需任何表结构变更**。

1. **逐着 `comment` 双层编码格式（由共享纯函数 `CourseStepNote` 统一编解码）**：
   - 在 `core-training`（供 `app` 与 `tools/data_pipeline` 共用）新增 `CourseStepNote(source: StepNoteSource, summary: String, detail: String?)`：
     - **存储编码**：
       - 来源为 `[原声精讲]` → `"[原声] <精炼一句原因>\n\n<详细棋理与后续步骤拆解>"`
       - 来源为 `[基础承接]` → `"[基础] <精炼一句原因>\n\n<详细棋理与后续步骤拆解>"`
       - 若 `detail` 为空或与 `summary` 等价，则仅存前缀 + `summary`（不留尾部空行）。
     - **解析与向后兼容**：`CourseStepNote.parse(raw: String)` 自动剥离 `[原声] ` / `[基础] ` 标签为强类型枚举（`ORIGINAL_VOICE` / `OPENING_BASIS` / `PLAIN`），并按首个 `"\n\n"` 拆出 `summary` 与可展开的 `detail`；对用户自导入 PGN 的普通注释（无前缀、无双换行），自动降级为 `PLAIN(summary = raw, detail = null)`，**100% 兼容非课程棋谱**。
   - **硬性 Markdown 清洗规范（实查避坑！）**：
     - 全量扫描 48 份验收稿发现，表格「精炼版」列有 **350 处**、「详析」列有 **2,454 处** 含 `**加粗**` 或 `` `着法代码` `` 标记！
     - 回灌解析器必须在写入 JSON 前执行确定性纯文本清洗：剥离 `**...**`、`` `...` ``、`*...*`、首尾中文引号及多余连续空白，保留清晰中文招法引号「」与标点，**严禁任何裸 Markdown 符号（`**` / `` ` ``）泄露到 JSON、DB 或 UI！**
2. **变例级字段回灌（655 / 655 条变例全量替换）**：
   - `content/huangdanqing-moves/C03.json–C47.json` 中每条变例：
     - `source_quote` ← 验收稿 `精校版黄老师原话`（纯文本，零 Markdown 符号，彻底清零 197 处段落漂移与 ASR 错字）；
     - `source_explanation` ← `<性质标签>｜<实战要旨>`（例如 `✅ 核心原理演示｜演示第 8 回合必须补士而非飞象，防红车四进二抓炮`；保留 6 类全库实查已归一的前导符号 `✅` 311 条 / `⚠️` 225 条 / `⚖️` 41 条 / `⚔️` 39 条 / `🧭` 30 条 / `❌` 9 条，供 `CourseBranchTree` O(1) 提取性质色标，零新增列！）；
     - `moves[i].comment` ← 上述双层编码字符串（覆盖公共开局铺垫步 + 变例分支步全部 **11,178 / 11,178 步，0 遗漏**）。
3. **零改动 `C03..C47` `course_lessons.notes` + 精准升级 `C02`（0 变例原理讲）**：
   - **`C03..C47` 的 `course_lessons.notes` 保持原样不动**：保留其精简宏观讲义结构，确保 `CourseNotes.parse()`、`CourseNotesAnchor` 与既有 `CourseNotesAnchorTest` 100% 零破坏通过；
   - **`C02`（第 1 讲《布局三大原则课程简介》，0 变例纯导论课）**：将 `C02_布局三大原则课程简介.md` 提炼的三大原则精校原话、一句话口诀与正反例摘要同步进 `C02` 的 `course_lessons.notes`（严格使用 `CourseNotes.parse()` 支持的 `##`/`###`/`-`/段落格式，**禁止裸 Markdown 管道表格泄露**），并在 `CourseNotesPanel` 无变例视图下呈现清晰的三大心法导读。

### 1.2 `:tools:data_pipeline` 可复现增量回灌任务（零引擎重算）

在 `:tools:data_pipeline` 新增可独立执行的 Gradle 任务（如 `./tools/dev/gw.sh :tools:data_pipeline:backfillCourseFromDocs`），严禁手工写临时一次性 SQL：
1. **Step 1（MD → JSON 严校验回灌）**：解析 `docs/courses/huangdanqing_48_lessons/C03..C47.md` 的公共铺垫表 + 各变例元数据与分步表，按 `(course_id, variation_id, ply, chinese)` 与 `content/huangdanqing-moves/C03..C47.json` 逐一核对——**必须 11,178/11,178 步与 655/655 变例 100.00% 精确命中（`0 unmatched`）**，否则立刻 fail-fast 报错中断；校验通过后覆写更新 47 份 JSON（格式化稳定、diff 干净）。
2. **Step 2（JSON → `xiangqi_knowledge.db` 原子回灌）**：
   - 复用 `SeedContent(contentDir)` 加载并校验 47 份 JSON（逐着合法性 + 逐着 FEN 连续性 + 父线拓扑完整性）；
   - 复制现网 `xiangqi_knowledge.db` 到临时文件，在单事务中**仅更新**：
     - `lines.comments` 与 `lines.explanation`（严格按 `course_vars.id → course_vars.line_id` 精确匹配 `kind = 'course'` 的 655 行）；
     - `course_vars.quote` 与 `course_vars.explanation`（655 行）；
     - `course_lessons.notes`（仅 `id = 'C02'`，如已同步）；
     - `meta.built_at`（更新为当前 ISO 时间戳，触发老设备 `KnowledgeFileInstaller` 自动原子热替换旧库）；
   - **硬性隔离红线**：`positions`、`edges`、`systems`、`traps`、`puzzles`、`endgames`、`games`、非课程 `lines`（`kind != 'course'`）、`course_pos`、以及 `meta.schema_version = 1` **保持 100% 行级零改动**！
   - 执行 `VACUUM` 与 **`KnowledgeGate.verify(tmpDb)`（要求 `totalIllegal == 0`）**，通过后原子覆盖 `core-data/src/main/assets/xiangqi_knowledge.db`（预估库体积由 `10.83 MB` 温和增至 `~13.6–13.9 MB`）。

---

## 二、「每一步有多少变招」三层交互规范（`CourseBranchTree`）

### 2.1 纯逻辑层：`CourseBranchTree`（零 Android 依赖、100% 可单测）

鉴于全部 655 条课程变例均从 `START_FEN` 起步，每打开一讲时基于 `lessonVars: List<CourseVariation>` 一次性构建本讲前缀变招树（单讲 6~26 条线，耗时 `< 0.5 ms`；覆盖全库 **469 处分叉点**、单步最高 **7 变**如 `C03` 第 1 步）：

```kotlin
enum class VariationNature(val symbol: String, val label: String) {
    MAIN("✅", "正着"),
    SHARP("⚔️", "对攻"),
    BALANCED("⚖️", "均势"),
    PRINCIPLE("🧭", "原理"),
    CAUTION("⚠️", "误区"),
    MISTAKE("❌", "陷阱"),
}

data class CourseBranchOption(
    val move: Move,
    val chinese: String,                // 本步中文着法，如 "卒7进1"
    val representative: CourseVariation,// 代表变例（优先主线 / sort 最小者）
    val subtreeVarCount: Int,           // 该分支下涵盖的总变例条数（如 7 条）
    val nature: VariationNature,        // 由 representative.explanation 首位性质符号解析
    val shortTag: String?,              // 极短副标（如 "送卒对攻" / "吃中兵" / "贪吃陷阱"，<=6字）
    val isCurrent: Boolean,             // 是否属于当前正在看的变例路径
)

data class PlyBranchSnapshot(
    val ply: Int,
    /** 当前第 ply 步（ply >= 1）在同父局面下的所有兄弟变招（含自己）；size >= 2 说明本步本身就是分叉着。 */
    val siblingsAtPly: List<CourseBranchOption>,
    /** 站在当前第 ply 步盘面上，下一步（ply + 1）将面对的所有课程续着；size >= 2 说明前方立刻分叉。 */
    val nextBranches: List<CourseBranchOption>,
    /** 沿当前变例向前搜索的最近一个分叉步（nextBranches.size >= 2 时的目标步 ply+1）；若无则为 null。 */
    val nextForkTargetPly: Int?,
    val nextForkCount: Int,
    /** 沿当前变例向后回溯的最近一个分叉步（供末步一键退回分叉口探索另一路）。 */
    val prevForkPly: Int?,
)
```

- **精准语义区分（杜绝棋友困惑）**：
  - **`siblingsAtPly`（本步共 N 变）**：你刚走出第 18 步黑 `卒7进1`，此时同局面共有 **3 变**（`卒7进1` / `卒5进1` / `象3进5`）。点任一兄弟着法 → 调用 `vm.selectVariationKeepingPly(targetVar, targetPly = ply)`，**原地停在第 18 步**瞬间对比三路应法，不跳回开局也不丢步数！
  - **`nextBranches`（下步有 K 变）**：你站在第 17 步红 `兵五进一` 后，马上看到黑方下步有 **3 种变招**（`卒7进1 · 7线` / `卒5进1 · 2线` / `象3进5`）。点任一芯片 → 直接切换至该代表变例并步入 **`ply + 1`**！
  - **跨变例回溯栈**：`StudyViewModel` 维护轻量 `varBackStack: List<Pair<String, Int>>`（同讲内切变时压栈、切讲清空），行内条左侧提供一键 **`↩ 返回`**，让棋友看完一个陷阱分支（如 `C08-03`）一秒弹回主线分叉口继续学下一变！

### 2.2 三层视觉导航（克制、紧凑、零滚屏）

| 层级 | 组件落点 | 视觉形态与交互规则 |
|---|---|---|
| **第一层 · 走法条分叉徽标** | `MoveListStrip.kt`（新增可选参数 `branchCounts: Map<Int, Int> = emptyMap()`，向后兼容零破坏） | 对当前变例中任意 `siblingsAtPly.size >= 2` 的步数 `p`，在该步胶囊右侧附加极紧凑角标（如 **`3变`** 或暖金小圆点+数字；当前选中步为反白/高对比色）。棋友一扫横向走法条，整条线的全部关键分叉点一目了然！ |
| **第二层 · 棋盘下方行内变招分叉条** | `CourseForkBar`（新组件，紧贴 `MoveListStrip` 下方，严格控制单行高 **`36–40dp`**，仅 `lesson != null && !guessOn && !branched` 显示） | 按当前状态 4 选 1 极简展示，绝不撑高：<br>• **站在分叉口（`nextBranches.size >= 2`）**：左侧暖金/朱砂标 `下步 N 变` + 横滑变招胶囊 `[卒7进1 ✅·7] [卒5进1 ✅·2] [象3进5 ⚠️]`，点即进 `ply + 1`；<br>• **身处分叉着（`siblingsAtPly.size >= 2 && nextBranches.size <= 1`）**：标 `本步 N 变` + 兄弟胶囊（当前高亮），点即**原地切变**对比；<br>• **连续双分叉（两者均 `>= 2`）**：默认展示 `本步 N 变` 兄弟胶囊，最右侧附轻切换胶囊 `下步 K 变 ›` 一键互切；<br>• **单线延续 / 末步**：显示 `单线延续 · 前方第 X 步有 Y 变` + **`跳至分叉 ›`**（若已至末步则显示 `本变已至末步` + **`回第 X 步看他变 ↩`**）；右侧常驻 **`分支树 (N)`** 按钮。若 `varBackStack` 非空，最左显示 **`↩`**。 |
| **第三层 · 本讲变例分支树抽屉** | `CourseBranchTreeSheet`（ModalBottomSheet）+ 精简 `CourseBar` | **做减法重构 `CourseBar`**：用 **1 条 32dp 紧凑变例定位栏**（`[树标] 3/12 · 当前变例短标题 · 性质色标 · [分支树 ▾]`）替换原来臃肿平铺的 12~26 枚长横滑胶囊！点击定位栏或 `分支树` 按钮弹出分层缩进树抽屉：按 `parentId` 与 `branchPly` 绘制清晰树干线（`├─ / └─`），每节点展示分支步（如 `第9回合黑 卒7进1`）、性质色标、步数、视频时间戳及当前高亮，点选直达该变例 `branchPly`。 |

### 2.3 棋盘箭头优先级防打架规则（绝不同屏叠绘两套箭头）

为彻底杜绝“课程分叉箭头 + 引擎多 PV 箭头”在棋盘上乱成一团，确立唯一严格优先级：
1. **猜招模式（`guessOn == true`）**：严禁剧透！仅显示提交/揭晓后的猜招对比箭头，**绝不画课程分叉箭头**。
2. **用户关闭箭头（`!arrowsOn`）**：返回空列表。
3. **课程主线未脱谱（`lesson != null && !branched && report == null`）**：
   - 当 `nextBranches.size >= 2`（分叉口）：
     - **默认（`courseArrowMode == COURSE`）**：绘制 **课程分叉箭头**（最多 4 条：当前变例续着 `PRIMARY` 翡翠金、其余正向/均势变招 `SECONDARY` 青蓝、标记为 `❌` 陷阱/明显错着的变招可用 `THREAT` 朱砂红），让棋友在棋盘上一眼看穿分叉方向！
     - **Pro 模式或手动展开引擎多变时**：在 `箭头 开/关` 旁给 1 枚轻量双态胶囊 **`课程箭头｜引擎箭头`**（默认 `课程箭头`，用户点切 `引擎箭头` 则完全隐藏课程箭头、仅画引擎多 PV）。
   - 当 `nextBranches.size <= 1`（单线步）：无分叉时不乱画多余课程箭头；标准模式保持盘面极净，Pro/展开多变时按需显示引擎多 PV 箭头。
4. **自由变着（`branched == true`） / 非课程棋谱 / 已跑整盘复盘（`report != null`）**：自动切回引擎多 PV 箭头。

---

## 三、「每一步走的原因是什么」首屏 C 位与全链路体验重构

### 3.1 首屏高度预算（以 1080×2480 手机为基准，彻底消灭每步滚屏）

现网收起视频态（`videoOpen == false`）`StudyScreen.kt:349` 将棋盘设为 `viewport - 52.dp`，导致主卡完全沉底。Cycle 3C 精准划分双态预算：

| 屏幕形态 | `boardHeight` 分配规则 | 首屏（零滚动）同框可见内容 |
|---|---|---|
| **展开视频态**（`videoOpen == true`） | 维持 `(viewport - 2.dp).coerceAtLeast(180.dp)`（不退化视频区 + 棋盘体验） | 视频播放器 + 紧凑控制条 + 完整棋盘 + 30dp `MiniPlyBar`（下拉即见分叉条与精讲主卡） |
| **收起视频学谱态**（`!videoOpen && lesson != null && !guessOn`） | **`(viewport * 0.56f).coerceIn(248.dp, 336.dp)`**（在典型 `viewport ≈ 520–560dp` 手机上，棋盘约 `295–315dp` 高，9×10 棋子依然锐利清晰可点可划） | **4 大核心元素 100% 首屏同框**：<br>① 清晰可交互棋盘（`~305dp`）<br>② `MoveListStrip` 走法条 + 分叉徽标（`38dp`）<br>③ `CourseForkBar` 行内变招分叉条（`38dp`）<br>④ **「为什么走这步」黄丹青精讲主卡（`~135–160dp` 可见区，完整呈现精炼原因 + 展开详析入口）！** |
| **收起视频 · 非课程打谱 / 猜招态** | 保持宽松大棋盘（如 `(viewport - 52.dp)` 或猜招所需高度） | 不影响名局/自导入复盘与猜招的大棋盘视觉体验 |

### 3.2 单一权威解说层级（彻底根治重复与打架）

重排 `StudyScreen` 棋盘下方卡片顺序，**将「当前步精讲主卡（`CurrentMovePanel`）」提到最高优先级（置顶 C 位）**，将「本条变例综述 + 整讲讲义（`CourseNotesPanel`）」下移到 `CurrentMovePanel` 之后（默认折叠讲义，避免喧宾夺主）：

1. **场景 A · 课程主线步且命中回灌精讲（`lesson != null && !branched && stepNote != null`）**：
   - **主标题行**：`第 9 回合 黑 卒7进1` + 来源胶囊（`黄丹青原声` 朱砂/暖金底，或 `开局承接` 松青底）+ 变例性质胶囊（仅在 `ply == currentVar.branchPly` 拐点步亮出）+ 胜势简标（Pro 模式显数值 cp）。
   - **首屏主角（精炼核心原因）**：直接以 `15sp`、高对比墨色渲染 `stepNote.summary`（2~3 行，零滚屏一眼读完“为什么走这步”！）。
   - **一键展开深度拆解**：若 `stepNote.detail != null`，下方呈现清晰轻按钮 **`展开详细棋理与后续步骤 ▾`**；
     - **标准私教模式（默认）**：默认收起，保证翻步零滚屏与极低认知负担（`DEC-002`）；用户点开后展示完整棋理与后续推演（切换步数时按需重置或记住偏好，建议默认按步收起以保持首屏定高）。
     - **Pro 模式**：可默认展开详析（或单卡内直接展示精炼加粗首句 + 详析正文），满足硬核棋手一步看透。
   - **强克制去重（硬规则）**：此场景下**不再重复渲染** `CoachNarrator` 的启发式长段文案，也**不再重复弹出** `CourseNotesAnchor` 讲义框！仅在下方保留最多 3 枚轻战术标签胶囊（如 `过河车` `亮车邀兑`）与默认折叠的 `引擎辅助` 栏，做到**信息密度高而不杂乱**。
2. **场景 B · 课程开局局面（`ply == 0`）**：
   - 在 C 位主卡中直接展示本条变例的 **性质标签与实战要旨（`v.explanation`）** + **精校版黄老师原话（`v.quote`）** + `从第 1 步开始` / `本讲开局变招提示`（如 `C03` 提示首步 7 变）；`C02`（0 变例原理讲）则在首屏直接亮出三大布局原则精讲卡片。
3. **场景 C · 自由变着（`branched == true`） / 非课程棋局 / 整盘引擎复盘（`report != null`）**：
   - 无缝切回 Cycle 3B 的 **`CoachNarrator` + `OpeningIntentExplainer`**（复盘大漏仍坚持结果优先“先点破惩罚再讲补救”），能力零退化！
4. **场景 D · 猜招模式（`guessOn == true`，严格零剧透红线）**：
   - 猜招等待期间：**彻底隐藏** `CourseForkBar`、`MoveListStrip` 中当前步之后的着法与分叉徽标、棋盘课程箭头以及 `CurrentMovePanel` 的黄老师精讲；
   - 仅在用户落子或点「揭晓」后的 `GuessPanel` 结果区，允许附带 1 行 **`大师走此着原因：<summary>`**，既零剧透又深化猜招复盘收获！

### 3.3 双入口一致升级：Tab 1「学谱与速背 → 布局一点通」（`SkeletonSprintPane`）

同步打通 Tab 1 的《布局一点通》速背导读，杜绝“学 Tab 有大师原声、开局 Tab 还在读旧模板”的割裂感：
- **`SkeletonSprintPane.LearnNotes`（`SprintPhase.LEARN` 导读态）**：
  - 使用同一套 `CourseStepNote.parse(line.comments.getOrNull(ply - 1))`；
  - 命中回灌精讲时，以 **「黄丹青原声精讲」/「开局承接」**（`summary` + 可点击展开 `detail`）取代原本的 `NoteBlock(info.headline, info.text)` 与 `anchoredNote`（杜绝两条重复解说卡片！非课程通用骨架线仍走 `CoachNarrator` + `OpeningIntentExplainer`）；
  - 当 `courseVar != null` 且在 `LEARN` 导读态时，基于 `model.courseVars.filter { it.lessonId == courseVar.lessonId }` 计算本步分叉数——若本步存在 `>=2` 变招，在步数标题行旁亮出轻胶囊 **`本步 N 变`**（点开可直接原地切换或跳至「学」Tab 树状对比）；进入 **`QUIZ` 默写态**时严格隐藏全部变招与讲解提示！
  - `ply == 0` 直接展示升级后的 `courseVar.explanation`（性质与要旨）与精校 `courseVar.quote`（无需再依赖旧 ASR 清洗补丁即可干净无错字）。

### 3.4 双主题适配 & 顺手清零 Cycle 3B 遗留 1 处 P3

1. **三主题视觉一致性**：新增的 `MoveListStrip` 分叉徽标、`CourseForkBar` 性质色标、`CourseBranchTreeSheet` 树干线与「为什么走这步」精讲卡片，必须全量使用 `MaterialTheme.colorScheme` + `LocalBoardPalette` + `redSideAccent()`，在 **胡桃木金漆（默认）、宣纸古韵、墨玉夜** 下均达到高对比度、不刺眼、不截断。
2. **顺手清零 Cycle 3B 遗留 P3（1 行精准修复）**：
   - 定位：`app/src/main/kotlin/com/yijie/xiangqi/ui/screens/openings/DailyDuelLogic.kt:181`（`revengeLossLabel`）；
   - 改动：`cpLoss >= 1200 -> "中绝杀"`（标准模式与 Pro 模式统一使用极简 `"中绝杀"`，彻底消除首页连杀复仇卡标题 `「炮二平一」中绝杀/…` 尾部省略号截断，同时保持 `CoachNarrator.cpToShortLoss()` 与 `CoachNarratorTest` 零破坏）。

---

## 四、硬性量化验收门禁

1. **数据回灌与知识库单测门禁（`core-data` + `tools:data_pipeline`）**：
   - `KnowledgeGate.verify()` 必须 **`0` 非法着**；`ShippedKnowledgeDbTest` 与 `PipelineUnitTest` 100% 通过；
   - 新增 **`RealKnowledgeDbTest` 全量回灌断言**：
     - 全部 **655 / 655 条**课程变例的 `line.comments.size == line.moves.size`，**11,178 / 11,178 个步槽** `isNotBlank()`（覆盖率 `100.00%`），且每步经 `CourseStepNote.parse()` 解析后 `summary` 非空；
     - 全部 **655 / 655 条** `course_vars.quote` 与 `course_vars.explanation` 均非空、不含旧元数据 `"逐帧核验"`、不含典型旧 ASR 脏词（`视角炮 / 反攻马 / 足邻居 / 两桶水 / 窝心帽`）；
     - 全部回灌文本（11,178 条 `comments` + 655 条 `quote` + 655 条 `explanation`）**零裸 Markdown 符号泄露**（不含 `**`、不含 `` ` ``）；
     - 非课程表行数（`positions`、`edges`、`traps`、`puzzles`、`endgames`、`games`、`systems`、非课程 `lines`、`course_pos`）与回灌前完全一致，`meta.schema_version == 1` 且 `meta.built_at` 已刷新。
2. **纯逻辑单测门禁（`app` + `core-training`）**：
   - **`CourseStepNoteTest`**：覆盖 `[原声]` / `[基础]` 双层编解码、无 detail 退化、普通 PGN 注释兼容；
   - **`CourseBranchTreeTest`**：以真实 `C03`（`ply = 0` 7 变）、`C08`（`ply = 16` 2 变、`ply = 17 → 18` 3 变、`ply = 19` 2 变、`ply = 22` 2 变）验证 `siblingsAtPly`、`nextBranches`、`nextForkTargetPly`、`branchCountByPly`、原地切变不丢步数与性质色标解析；
   - **`DailyDuelLogicTest`**：验证 `revengeLossLabel(9999, proMode = false) == "中绝杀"`。
3. **红魔真机核心自检剧本（含拉图实证）**：
   - 升级安装覆盖旧版本后，确认 `KnowledgeFileInstaller` 自动替换新库（`built_at` 生效）；
   - 打开 `C08`（急进中兵）与 `C03`（布局四大体系）收起视频态：验证首屏**零滚屏**同框可见「棋盘 + 分叉走法条 + 行内变招条 + 为什么走这步精讲主卡」；
   - 验证在 `C08` 第 17 步见 `下步 3 变` + 棋盘课程箭头、点 `卒5进1` 直进第 18 步、再在行内条原地切换 `卒7进1 / 象3进5` 并点 `↩` 回到上一变，弹出「分支树抽屉」核验缩进层次；
   - 验证点「展开详细棋理与后续步骤」展开完整拆解、且无重复套话叠床架屋；验证 `C02` 原理讲显示三大心法无裸表格；
   - 验证「猜招模式」零剧透、Tab 1「学谱与速背 → 布局一点通」导读同步显示原声精讲且默写零剧透；
   - 验证胡桃木 + 宣纸古韵双主题、标准/Pro 双模式、以及首页 P3 `中绝杀` 不再截断。
