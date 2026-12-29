# Cycle 3C 开发任务书：48 讲原声精讲回灌 + 每步变招感知 + 首屏零滚屏学谱重构（高放权作战简报）

> 周期：Cycle 3C（零 Schema 破坏、100% 纯离线） · 关联决策：`DEC-001`、`DEC-002`、`DEC-008`、`DEC-011`、`DEC-012`
> 基线：代码 `faeb32e` / 治理 `7be8337`（`v0.1.0-beta.1`） · 使用方式：下方代码块可直接原样签发给 AI 开发团队。

```markdown
# 作战任务：Cycle 3C（48 讲原声逐着精讲全量回灌 + 每步变招感知与一键切变 + 学谱首屏体验重构）

`v0.1.0-beta.1`（`faeb32e`）已通过终审封版，48 讲 121.8 万字原声逐着验收稿（`docs/courses/huangdanqing_48_lessons/C02..C47.md`）也已全部通过审核并入库！创始人正式拍板 `DEC-012`：
> **「开始回灌，确保在学习黄丹青棋谱的时候能够知道每一步有多少变招，每一步走的原因是什么。优化用户体验」**

请围绕下面**三大核心战场 + 1 处 P3 顺手清零**，把 121.8 万字高纯度大师精讲真正“活”在每一步棋盘交互里！

---

## 一、我们要打赢什么（痛点 & 理想体感）

### 1. 主战场 ① · 三层架构可复现全量回灌（`schema_version = 1`，零非课程表改动）
- **严格走三层架构**：`docs/courses/huangdanqing_48_lessons/C02..C47.md` → `content/huangdanqing-moves/C03.json–C47.json` → `core-data/src/main/assets/xiangqi_knowledge.db`。
- **在 `:tools:data_pipeline` 新增可复现回灌任务**（如 `backfillCourseFromDocs`，无需重跑 Pikafish 全库构建）：
  1. 精确解析 47 讲验收稿，**100.00% 匹配 655/655 条变例与 11,178/11,178 步（`0 unmatched`，遇失配立即 fail-fast）**；
  2. **彻底剥离 Markdown 符号**：验收稿表格中含数百处 `**` 与 `` ` ``，写入前必须清洗干净，**严禁任何裸 `**` / `` ` `` 泄露到 JSON、DB 或 UI**；
  3. **双层逐着评论编码**：共享纯函数 `CourseStepNote` 统一编解码 `lines.comments`（如 `[原声] <精炼一句原因>\n\n<详细棋理与后续步骤拆解>` / `[基础] ...`，天然兼容普通用户 PGN 注释，零 DB Schema 改动）；同步全量替换 655 条 `source_quote`（精校原话，清零 197 处段落漂移与 ASR 错字）与 `source_explanation`（`<性质符号 ✅/⚔️/⚖️/🧭/⚠️/❌>｜<实战要旨>`）；
  4. **增量原子更新知识库**：复用 `SeedContent` 校验全部 655 条线合法性与 FEN 连续性，在单事务中**仅更新** `lines(kind='course')`、`course_vars`、以及 `C02`（0 变例原理讲）的 `course_lessons.notes`（**保持 `C03..C47` `course_lessons.notes` 原样不动**，确保 `CourseNotesAnchor` 零破坏），同步刷新 `meta.built_at`（触发老真机 `KnowledgeFileInstaller` 自动原子热换库），通过 `VACUUM` + `KnowledgeGate.verify()`（0 非法着）后覆写正式库。**非课程表（positions/edges/systems/traps/puzzles/endgames/games/非课程 lines/course_pos）必须 100% 零改动！**

### 2. 主战场 ② · 「每一步有多少变招」三层无摩擦分支导航（`CourseBranchTree`）
- **纯逻辑前缀变招树**：每讲由 `lessonVars` 即时构建前缀树（覆盖 469 处分叉点、最高单步 7 变），精准区分 **`本步可选变招`（同父局面兄弟着，点选原地切变、不丢步数）** 与 **`下步将面临的变招`（当前盘面续着，点选直进 `ply + 1`）**，提供前方最近分叉点雷达、子树变例数、性质色标，以及跨变例回溯栈（一键 `↩ 返回上一变`）。
- **视觉三层落地**：
  1. **`MoveListStrip` 分叉徽标**：新增可选 `branchCounts: Map<Int, Int>` 参数，凡 `>=2` 变的步数在走法胶囊上挂极紧凑 `2变 / 3变` 徽标；
  2. **棋盘下方单行「行内变招分叉条」（`CourseForkBar`，高 `36–40dp`）**：站在分叉口展示 `下步 N 变` 招法胶囊（含性质色标与子树线数）；身处分叉着展示 `本步 N 变` 支持原地切换对比；单线步展示 `单线延续 · 前方第 X 步有 Y 变` + `跳至分叉 ›`（末步可一键回溯至最近分叉口）；
  3. **本讲「变例分支树抽屉」（`CourseBranchTreeSheet`）**：将 `CourseBar` 原来平铺难找的 12~26 枚长胶囊精简为 **1 条 32dp「当前变例 X/N · 标题 · 性质 · 分支树 ▾」定位栏**，点开抽屉按 `parentId` 与 `branchPly` 分层缩进展示完整分支树。
- **棋盘箭头防打架**：课程主线分叉口默认画课程分叉箭头（最多 4 条），绝不同屏叠绘引擎多 PV 箭头；Pro 或展开引擎多变时提供 `课程箭头｜引擎箭头` 轻切；自由变着/复盘自动切引擎箭头；**猜招模式严禁画任何课程箭头**。

### 3. 主战场 ③ · 「每一步走的原因是什么」首屏 C 位与全链路学谱重构
- **首屏零滚屏布局**：收起视频学谱态（`!videoOpen && lesson != null && !guessOn`）下，将棋盘高度重算为 `(viewport * 0.56f).coerceIn(248.dp, 336.dp)`，确保在 1080×2480 手机上 **「棋盘 + 分叉走法条 + 行内变招条 + 为什么走这步精讲主卡」首屏同框可见**，点「下一步」无需反复下拉滚屏！（展开视频态维持原高度体验不退化。）
- **单一权威解说主次重排**：将 `CurrentMovePanel` 提到 `CourseNotesPanel` 之上；课程主线步命中回灌精讲时，以 **「为什么走这步 · 黄丹青原声精讲」**（来源徽标 + 2~3 行精炼核心原因 + `展开详细棋理与后续步骤 ▾`，标准模式默认收起保清爽、Pro 模式可默认展开）作为**唯一正文权威**，**不再重复堆叠 `CoachNarrator` 启发式长文或 `CourseNotesAnchor` 讲义框**（仅保留 ≤3 枚轻战术标签与折叠引擎多变）；`ply == 0` 展示变例性质要旨与精校原话；自由变着 / 非课程谱 / 整盘复盘无缝保留 `CoachNarrator` + `OpeningIntentExplainer`；**猜招模式必须零剧透**（揭晓后可附 1 行精炼原因）。
- **同步升级 Tab 1「学谱与速背 → 布局一点通」**：`SkeletonSprintPane.LearnNotes` 复用 `CourseStepNote` 优先展示大师原声精讲（消除与旧 `NoteBlock` 重复），导读态亮出 `本步 N 变` 并支持看分支，**默写（`QUIZ`）态严格零剧透**。
- **双主题 + 顺手清零 Cycle 3B 遗留 P3**：全量适配胡桃木金漆 / 宣纸古韵 / 墨玉夜三主题；将 `DailyDuelLogic.revengeLossLabel()` 在 `cpLoss >= 1200` 时统一返回 `"中绝杀"`（修复标准模式首页复仇卡 `中绝杀/…` 截断，勿破坏 `CoachNarratorTest`）。

---

## 二、参考线索（起点地图，不限范围）

- **完整细化规格与决策**：`docs/governance/proposals/cycle3c_course_backfill_ux_spec.md`、`docs/governance/DECISION_LOG.md`（`DEC-012`）。
- **已核对的关键源码落点**：
  - 回灌管线：`docs/courses/huangdanqing_48_lessons/C02..C47.md`、`content/huangdanqing-moves/C03.json–C47.json`、`tools/data_pipeline/src/main/kotlin/com/yijie/xiangqi/pipeline/`（`SeedContent.kt`、`Courses.kt`、`KnowledgeDb.kt`、`KnowledgeGate.kt`、`build.gradle.kts`）、`core-data/.../knowledge/KnowledgeBase.kt`（`parseComments`）。
  - 课程打谱与分支 UI：`ui/screens/study/StudyScreen.kt`、`StudyViewModel.kt`、`StudyGame.kt`（`fromCourse`）、`StudyPanels.kt`（`CurrentMovePanel`）、`CoursePanels.kt`（`CourseBar`、`CourseNotesPanel`）、`ui/board/MoveListStrip.kt` & `BoardModels.kt`。
  - 速背与 P3：`ui/screens/openings/SkeletonSprintPane.kt`（`LearnNotes`）、`CourseOpeningsPane.kt`、`DailyDuelLogic.kt:181`。

---

## 三、充分放权与高标准期待

行内变招条的视觉精致度、分支树抽屉的树干缩进美学、精讲主卡的留白节奏与展开微动效、以及解析 48 讲验收稿的健壮代码结构，**全部交由你按 98 分质感自主打磨**！让棋友打开黄丹青任意一讲，一进屏就有“大师就在对面指着棋盘讲：这步有三种走法，为什么走这步、下步接什么”的震撼通透感！

---

## 四、仅有的硬底线 & 验证方式

1. **红线与零破坏**：`schema_version = 1`、`UserDatabase version = 1`、零第 6 个底栏 Tab、零付费墙/云账号（`DEC-001/002`）、**严禁改动 `docs/governance/`**、非课程数据库表零变动。
2. **硬性单测 + 全量构建**：
   - 运行回灌任务并确保 `KnowledgeGate`（0 非法着）、`ShippedKnowledgeDbTest`、`PipelineUnitTest` 全绿；
   - 补齐并全绿通过：**`RealKnowledgeDbTest` 全量回灌断言**（655 变例、11,178/11,178 非空评论、655 条非空清洁 `quote`/`explanation`、0 裸 `**`/`` ` `` 泄露、非课程表行数不变、`built_at` 刷新）、**`CourseStepNoteTest`**、**`CourseBranchTreeTest`**（含 `C03` 7 变与 `C08` 多层分叉/原地切变）、以及 **`DailyDuelLogicTest`** P3 断言；
   - 运行 `./tools/dev/gw.sh test :app:assembleDebug` 100% 全绿。
3. **红魔真机全链路自验（含拉图查验）**：
   - 覆盖装包确认 `KnowledgeFileInstaller` 自动换库生效；实测 `C08` / `C03` 收起视频态**首屏零滚屏**同框展示「棋盘 + 分叉走法条 + 行内变招条 + 为什么走这步主卡」并 `adb pull` 核验；
   - 实测分叉口课程箭头、原地切变、返回上一变、分支树抽屉、展开详细棋理、`C02` 三大心法、Tab 1 速背导读同步、猜招/默写严格零剧透、胡桃木/宣纸双主题与首页 P3 `中绝杀` 不截断，恢复胡桃木标准态后提交干净 commit 移交「用户角度」独立验收！
```
