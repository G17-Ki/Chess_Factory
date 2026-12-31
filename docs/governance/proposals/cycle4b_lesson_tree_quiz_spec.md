# Cycle 4B 产品与状态机规格：单讲「全讲变招树全局默写」（`SPEC-CYCLE4B-TREE-QUIZ`）

> 基线：`b065bd3`（`v0.1.0-beta.3`）｜决策依据：`DEC-015`（创始人实机反馈 `FB-004`）｜状态：已签发开工
> 目标版本：`versionCode = 4` / `versionName = "0.1.0-beta.4"`｜数据红线：`UserDatabase v1` & `schema_version = 1` 零迁移

## 0. 背景、痛点与产品北极星
- **创始人 `FB-004` 原话痛点**：当前黄丹青单变默写（`SkeletonSprintPane` / `SprintSession`）锁死单条 `moves[quizPly]` 逐着比对；同一局面下本讲明明有多路有效变招，棋友走出另一路却被强行判错，严重打断练谱心流，且无法一口气把一讲全部变招连贯默通。
- **`DEC-015` 四大核心拍板**：① 单讲工作台直达「全讲全局默写」（全变招统一前缀树，支持执红/执黑，保留单变默写，`C02` 0 变原理讲优雅免默写）；② 我方遇多变招自动识别课内任意有效分支、绝不误判走错；③ 对手遇多变招优先走本轮未默应法，单变通关累计 `k/M` 并 1 键 **「考下一路未默变招 →」** 直跳最近未默分叉口；④ 踩入 `❌反例/⚠️陷阱` 善意提示并演完对手反击、重走本轮已默通分支善意退回提示并提供 **「就重练这路」**。
- **外部参照与降维超越**：吸收 **Chessable MoveTrainer / Lichess Study** 的变例树全局复盘校验心流，针对中国象棋 9×10 名师讲谱补齐三项本土优势——**「就近分叉直跳」**（免重摆 15+ 步重复开局）、**「反例/陷阱不判错反击教学」**（把黄丹青 244 条误区反例变成深刻记忆点）、**「原声步评即时揭晓」**（走错/提示/收官即吐 `CourseStepNote` 大师走此着原因）。

---

## 1. 全库 48 讲 / 655 变例真实边界实查与处理裁决
基于 `b065bd3` 的 `core-data/src/main/assets/xiangqi_knowledge.db` 全量 SQLite 审计结果：

| 审计维度 | 全库真实数据（48 讲 / 655 变） | 关键样例 / 极值 |
| --- | --- | --- |
| 变招数分布 | 0 变 **1 讲**（`C02`）；1 变 **0 讲**；可考 **47 讲**（6–26 变，中位 14 变） | 最少 `C07`(6 变)、`C08`(12 变)、`C03`(13 变)、最多 `C33`(26 变) |
| 前缀树分叉 | 共 **469** 处分叉点（红方回合 **214** 处、黑方回合 **255** 处） | 最大扇出 **7**（`C03` ply 0）；`C08` 含 6 红/3 黑分叉 |
| 起始 FEN 与嵌套 | 多 `start_fen` 讲次 **0**（655/655 均为初始盘面）；完全重复谱 **0**；严格前缀嵌套 **0** | 未来大境象棋残局/中局讲次可能出现多 FEN 与短变嵌套 |
| 极短谱 & 分叉叶子 | `<=2` 步共 **10** 变；**4 条 1-ply** 变例黑方 0 步；**76** 个叶子直挂分叉点下一层 | `C03` `HDQ-C03-01/02/11/13` 仅红 1 步；`C38` `01/02/03` 黑 3 路即叶 |
| 左右镜像冲突 | 树内 **46** 个节点同时存在 `m` 与 `m.mirror()` 两条不同真变招；`ply == 0` **0 冲突** | `C03` ply 1 顺炮/列炮、屏风/反宫马；`C05` ply 3 3卒/7卒；33 讲中炮全为 `h2e2` |
| 反例/陷阱分布 | `✅292 / ⚠️235 / ⚖️42 / ⚔️42 / 🧭35 / ❌9`；`⚠️+❌` 共 **244 变（37.3%）**覆 46 讲 | 纯 `{⚠️,❌}` 子树首次入口：红方 **102** 处、黑方 **98** 处（0 讲全坏） |

### 六大真实边界的精确裁决
1. **边界 ① · 同讲多 `start_fen`（前瞻兼容大境象棋）**：构树阶段按 `variation.line.startFen` 保序分组为 `QuizForest(trees: List<LessonQuizTree>)`（当前 47 讲均为单树）。单树可考变招全通后若仍有下一组局面，切入 `GROUP_FINISHED` 并给 1 键「进入本讲下一组局面 →」。
2. **边界 ② · 严格前缀嵌套、重复谱与 `C03` 4 条 1-ply 极短谱**：
   - **短变嵌套**：每个 `QuizNode` 同时持有 `terminalVarIds: List<String>` 与 `children: Map<Move, QuizNode>`。走到同时含终点与子分支的节点时，立即把 `terminalVarIds` 记入本轮已默通并弹轻条「✓ 已顺带默通短变招「xxx」，继续深水延续」，不中断向 `children` 推进。
   - **1-ply 无己方步变招（实库真边界）**：构建某一方考树时过滤 `testableVars = vars.filter { it.hasMoveFor(userSide) }`。由此 `C03` 执红考 **13/13 变**，执黑考 **9/9 变**（顶栏副文案/概览标明 `已自动跳过 4 条仅红方单步演示`，避免“对手走 1 步黑方未落子即判通关”的荒诞感）；其余 46 讲红黑均 100% 全量可考。
   - **分叉下直接叶子（76 处）**：跳回对手分叉点自动走出未默应法时，若落点直接是叶子（`children.isEmpty()`），直接平滑进入 `VARIATION_FINISHED` 展示「对手改走另一路应法「xxx」演示完成」并记通该变，杜绝越界或死循环。
3. **边界 ③ · 左右对称镜像（严禁全局折叠 + `ply == 0` 善意引导）**：
   - 全库存在 **46 处**左右镜像代表不同定式/变招的真分叉（顺炮 vs 列炮、屏风马 vs 反宫马、3 卒 vs 7 卒），因此树匹配**必须严格精确 UCI 匹配**，绝不做全局镜像折叠。
   - **唯一友好例外（仅 `ply == 0`）**：`ply == 0` 盘面完全对称且全库 0 镜像冲突（如 33 讲中炮全部为右侧 `炮二平五` `h2e2`）。若 `ply == 0 && move !in children && move.mirror() in children`，返回不计错的 `SYMMETRIC_START_HINT`：轻提示「本讲按课程右侧方位起手（如炮二平五），请走对应一侧以便精准对照左右变招」并画 1 条指向课程侧的轻提示箭头。
4. **边界 ④ · `❌反例 / ⚠️陷阱` 善意教学流（`DEC-015` 锁定）**：
   - 沿用 `VariationNature.parse(v.explanation)`，定义 `isBadNature(n) = (n == CAUTION || n == MISTAKE)`，子树判定 `node.isPureBadSubtree = node.subtreeVarIds.all { isBadNature(natureOf[it]) }`。
   - **我方主动首次踩入纯反例/陷阱子树**（父节点 `!parent.isPureBadSubtree` 且子节点 `child.isPureBadSubtree`）：**绝不判错、不加错数、不画红叉**；弹琥珀色柔和条「⚠️ 已步入本讲反例/陷阱变招，看对手如何反击」+ 本步原声摘要，继续由对手演完反击着法至叶节点并标通该变。
   - **对手主动首次踩入纯反例/陷阱子树**：轻提示「对手走出本讲误区/陷阱，请按课程走出反击正着」，由棋友亲手走完惩罚变招。
   - **提示优先级**：点「提示」或走错时**只画 1 条**推荐未默着法箭头，优先选 `!child.isPureBadSubtree` 的正着/激斗/均势分支，待好招全通后再提示反例分支。
5. **边界 ⑤ · 重走本轮已默通变招的善意回退 +「就重练这路」（`DEC-015` 锁定）**：
   - `USER_TURN` 下走出合法课内着法 `m`，若 `!hasUnpassed(child) && !replayingCompletedBranch && hasUnpassed(currentNode)`：**绝不判错**，保持局面在 `currentNode` 不前进，置状态为 `ALREADY_PASSED_PROMPT(attemptedMove = m, remainingCount = countUnpassedChildren(currentNode))`，弹柔和条「这路本轮已默通，试试本步另一路变招（还剩 M 路未默）」并附按钮 **「就重练这路」**；用户既可直接改走另一路，也可点击「就重练这路」置 `replayingCompletedBranch = true` 完整复练该路至终点（结束后依然可 1 键跳回下一未默分叉）。
6. **边界 ⑥ · 对手选招确定性策略**：`OPPONENT_TURN` 下，若 `replayingCompletedBranch` 为真则沿当前重练分支下行；否则优先在 `children.values.filter { hasUnpassed(it) }` 中，按**子树内最早未默变例的 `sort`（原课序号）最小**确定性选取——既 100% 契合黄老师先主线后支线的讲课顺序，又确保 JVM 单测 100% 可复现、零随机抖动。

---

## 2. 纯 Kotlin 状态机契约（`LessonTreeQuizEngine`，零 Android/Compose 依赖）

建议置于 `app/src/main/kotlin/com/yijie/xiangqi/ui/screens/courses/LessonTreeQuizEngine.kt`（或 `core-training` 纯模块），与 UI 彻底解耦：

```kotlin
enum class QuizPhase {
    OPPONENT_TURN,         // 轮对手自动走一步（UI 约 420–520ms 动画后调用 stepOpponentMove）
    USER_TURN,             // 等待用户落子
    ALREADY_PASSED_PROMPT, // 用户走了本轮已默通分支，停在分叉口等待改走或点「就重练这路」
    VARIATION_FINISHED,    // 当前单条变招走到叶节点，展示变例总结 +「考下一路未默变招 →」
    GROUP_FINISHED,        // 当前 startFen 组全部可考变招通关，且本讲还有下一组 startFen
    LESSON_ALL_PASSED,     // 本讲全部可考变招 100% 通关
}

data class QuizNode(
    val ply: Int,
    val fen: String,
    val sideToMove: Side,
    val children: Map<Move, QuizNode>,     // 严格精确 UCI 键，保序 LinkedHashMap
    val terminalVarIds: List<String>,      // 在本节点终结的变例 ID（兼容前缀嵌套）
    val subtreeVarIds: Set<String>,        // 本节点及以下涵盖的全部可考变例 ID
    val isPureBadSubtree: Boolean,         // subtreeVarIds 全部属于 CAUTION/MISTAKE
    val minSortOrder: Int,                 // 子树最小原课序号，供对手确定性选招
)
```

### 核心转换与零死循环/零死锁证明
- **核心状态与辅助谓词**：
  - 状态：`userSide`、`forest`、`treeIdx`、`path: List<Move>`、`currentNode`、`phase`、`sessionPassedVarIds: Set<String>`（**每轮新开全局默写必从空集起步**，不受历史 `learnedCourseVars` 干扰，确保已学完的讲次随时可完整重考）、`skippedOnePlyCount: Int`、`replayingCompletedBranch: Boolean`、`stepWrongCount`、`totalWrongCount`、`wrongVarIds: Set<String>`、`cautionNotice: String?`、`alreadyPassedMove: Move?`、`lastMatchedVars: List<CourseVariation>`、`hintArrow: Move?`；
  - 统一谓词：`hasUnpassed(node) = node.subtreeVarIds.any { it !in sessionPassedVarIds }`（天然同时涵盖 `terminalVarIds` 与全部后代节点）。
- **`start(lessonVars, userSide)`**：按 `startFen` 构建 `QuizForest`，过滤本方 `testableVars`（统计 `skippedOnePlyCount`）；从 `trees[0].root` 起步，若 `root.sideToMove == userSide` 则 `phase = USER_TURN`，否则（如执黑起步 `ply == 0` 轮红先手）置 `phase = OPPONENT_TURN`。
- **`stepOpponentMove()`**：仅在 `phase == OPPONENT_TURN` 调用；选边策略：若存在 `hasUnpassed(child) == true` 的子边则取 `minSortOrder` 最小者；否则（如 `replayingCompletedBranch == true` 重练已通分支时）在全部子边中取 `minSortOrder` 最小者，确保 100% 确定性。每次严格推进至 `ply + 1`（深度受限于最长变例 `<= 60`）；若落点含 `terminalVarIds` 则记入 `sessionPassedVarIds`；若 `nextNode.children.isEmpty()` 则转 `VARIATION_FINISHED` / `GROUP_FINISHED` / `LESSON_ALL_PASSED`；因中国象棋红黑严格交替，非叶节点必有 `nextNode.sideToMove == userSide`，故**必在 1 步内落入叶子或 `USER_TURN`，零死循环**。
- **`submitUserMove(move)`**（`USER_TURN` 与 `ALREADY_PASSED_PROMPT` 均可直接落子，无需先关提示条）：
  1. `child == null` → 若 `ply == 0 && move.mirror() in currentNode.children` 返回 `SYMMETRIC_START_HINT`（不计错 + 绘正确侧单箭头）；否则 `stepWrongCount++`、`totalWrongCount++`、将当前子树待考首变记入 `wrongVarIds`，绘 1 条推荐未默分支箭头（优先 `!isPureBadSubtree`），保持 `USER_TURN`；
  2. `!hasUnpassed(child) && !replayingCompletedBranch && hasUnpassed(currentNode)` → **不计错**，转 `ALREADY_PASSED_PROMPT(alreadyPassedMove = move)` 并停在 `currentNode`；
  3. 否则清 `alreadyPassedMove` 并进入 `child`（`ply + 1`）：若 `!currentNode.isPureBadSubtree && child.isPureBadSubtree` 置柔和反例提示；记通 `child.terminalVarIds`；若 `child.children.isEmpty()` 转通关态（若 `replayingCompletedBranch` 为真展示「本路重练完成」但仍保留跳下一未默分叉按钮），否则转 `OPPONENT_TURN`。
- **`confirmReplayCompletedBranch()`**：校验 `alreadyPassedMove` 有效后置 `replayingCompletedBranch = true`，立即落入该子边继续演练；`requestHint()` 同样支持在 `USER_TURN` / `ALREADY_PASSED_PROMPT` 下调用，仅返回 1 条未默优先箭头。
- **`jumpToNextUnfinishedFork()`（直跳最近未默分叉口）**：
  - 前置：`!allPassedInCurrentTree`，故 `hasUnpassed(root) == true` 恒成立；
  - 算法：沿当前根到叶路径节点列表 `nodes[0..k]` **自底向上**寻找最大深度 `d`（`d in (k - 1) downTo 0`）使 `hasUnpassed(nodes[d]) == true`；因 `d = 0`（根节点）必满足条件，**必存在唯一最优解，零死锁、零退回无效步**；
  - 重置 `path = path.take(d)`、`currentNode = nodes[d]`、`replayingCompletedBranch = false`、`stepWrongCount = 0`、`cautionNotice = null`、`alreadyPassedMove = null`；
  - 若 `nodes[d].sideToMove == userSide` → 转 `USER_TURN`，返回轻提示「已跳回第 `${d / 2 + 1}` 回合分叉口，本步还剩 `M` 路未默」（不剧透着法）；
  - 若 `nodes[d].sideToMove != userSide` → 转 `OPPONENT_TURN`，UI 动画自动由对手改走下一未默分支并提示「已跳回第 `${d / 2 + 1}` 回合分叉口 · 对手改走「xxx」」。

---

## 3. 入口整合、单变关系、零剧透红线与零迁移持久化

1. **入口与导航栈（`CoursesViewModel` / `CoursesScreen`）**：
   - 新增 `CoursePage.TreeQuiz(seriesId: String, lessonId: String, side: Side = Side.RED)`，支持在页内一键切红/黑重开；
   - **`CourseLessonDetailPane`（单讲工作台）**：多变招讲次顶部总览卡在主按钮「一键连学 / 续学」紧下方新增醒目并列/全宽 CTA **「全讲全局默写 · 全 N 变」**（带轻量 `执红 / 执黑` 选择弹窗或胶囊，默认取本讲多数变招 `userSide` 或 `RED`）；`C02` 0 变原理讲不展示该按钮；
   - **`CourseStudyPane` 与 `SkeletonSprintPane`（彻底消灭单变误判）**：保留单变快默方便局部精练，同时：
     - `CourseStudyPane` 顶栏/底栏「默写」提供清晰双选（「全讲全局默写」/「仅默当前单变」）；
     - 升级 `SkeletonSprintPane` 课内单变模式（`courseVar != null && lessonVars.size > 1`）：当用户在当前步走中**同讲另一条变例的合法课内着法**而非当前变例预期着法时，**绝不判错/不扣错**，改弹柔和提示「这是本讲另一路有效变招，可按本变继续或改用全讲全局默写」并附 1 键 **「切换全讲全局默写」** 按钮！
2. **100% 零剧透红线（严格承接 `4A-P2-1`）**：
   - 处于 `USER_TURN` / `OPPONENT_TURN` / `ALREADY_PASSED_PROMPT` 时：顶栏仅显示 `第XX讲 · 全讲默写（执红/黑）` + `本轮 k/M 变`（及 `C03` 执黑时的 `已略 4 条红方单步`）；棋盘不画任何预设变招箭头；底部步数条隐藏分叉数徽标；不展示任何变例标题、目标着法名或原声讲评；
   - 仅在 **走错/点「提示」**（1 条单箭头 + 隐藏招法名或当步棋理摘要）、**踩入 `❌/⚠️` 善意条**、**单变完成 `VARIATION_FINISHED`**、**全讲通关 `LESSON_ALL_PASSED`** 时揭晓对应变例标题、性质徽标与黄丹青原声讲评（`CourseStepNote.parse` / `explanation` / `quote`）。
3. **持久化与非污染 FSRS 策略（零迁移 `UserDatabase v1` & `schema_version = 1`）**：
   - 每当状态机新标通任一变例 `varId`（含前缀顺带默通），立即回调 `coursesVm.markVariationLearned(lesson, lessonVars, varId)` 持久化到 `Settings.learnedCourseVars`；全讲全部 `N/N` 变招集齐时自动点亮 `watchedLessons` 与 `lastLessonWatchedDay`（注：`C03` 执黑 9/9 仅标通该 9 变，不虚标全讲 13/13）；
   - **FSRS 防队列爆炸**：不把 26 变强行全量塞入每日新卡队列；若默通变招对应的 `line.id` 已在武器库有开局卡则静默回写复盘记录，并在 `LESSON_ALL_PASSED` 汇总卡提供可选 1 键 **「将本讲错步变招（X 变）收入 FSRS 复习」**（若 0 错则支持自选「收录全讲」）。

---

## 4. 量化验收门禁（JVM 单测 + 红魔真机 `v0.1.0-beta.4`）
1. **JVM 纯逻辑单测全绿（`./tools/dev/gw.sh test`）**：
   - 多变招自动识别（任意课内分支均不判错）；走课外错招计错且仅 1 条非反例优先箭头；
   - 对手分叉确定性优先走未默分支 + 76 处分叉下直达叶子的平滑收官；
   - 最近未默分叉直跳（分别验证跳回我方分叉口与跳回对手分叉口，省去前序公共步）；
   - `❌/⚠️` 子树我方踩入不计错柔和提示 vs 对手踩入反击提示；已默通分支不计错退回 +「就重练这路」通关；
   - `C03` 执黑自动过滤 4 条 1-ply 得 9/9 变、`C03` 执红得 13/13 变；`ply == 0` 镜像善意提示不计错 vs 树内 46 处镜像冲突精确匹配；合成多 `start_fen` 与严格前缀嵌套用例；零剧透标题断言；**全库 47 讲真实数据冒烟遍历**（每讲红/黑各自动打通 100% 变招，断言 0 死循环、0 异常、通关数 == `testableVars.size`）。
2. **红魔真机发布态验证（`versionCode = 4` / `0.1.0-beta.4` V1+V2+V3 同签原地升级 `3 → 4`）**：
   - 同签覆盖升级无损保留原进度；`C08` 执红/执黑完整跑通自动识别、反例提示、重走已通分支回退与「就重练这路」、直跳最近未默分叉省掉重复开局步；`C03` 执黑 9 变提示清晰；`C02` 免默写；单变默写走兄弟变招不误判；默写态零剧透；胡桃木 × 宣纸双主题无裁切，0 Crash / 0 ANR。
