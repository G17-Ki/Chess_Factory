# Cycle 4C 产品与全量审计规格：48 讲正着双源重审 & 全局默写全套升级（`SPEC-CYCLE4C`）

> 代码基线：`9307a98` / 治理基线：`3ef0575`（`v0.1.0-beta.4`）｜决策依据：`DEC-016`（`FB-005` + `FB-006`）
> 目标版本：`versionCode = 5` / `versionName = "0.1.0-beta.5"`｜数据红线：`schema_version = 1` & `UserDatabase version = 1` 零迁移

---

## Part A · 全库 48 讲 / 655 变例 / 3,898 节点「正着 / 警告」双源重审规范（`FB-006`）

### A.1 实库病灶与重审范围
实查 `core-data/src/main/assets/xiangqi_knowledge.db`（48 讲、**655 变例**、**11,178 步**、**3,898 个全局唯一前缀树节点**，8,677 `[原声]` + 2,501 `[基础]`）：
1. **双面变招视角盲区**：现有 292 条 `✅` 变例中高达 **112+ 条（38.4%）** 属红/黑双面变招（全库带 `/` 双面头共 155 条），如 `HDQ-C08-10`「`✅ 黑现代好棋 / ⚠️ 红贪打中卒陷阱`」（第 23 步红 `炮五进三` 实为致命丢子陷阱），因 `VariationNature.parse()` 仅读首字符 `✅`，执红走入陷阱也被错标为 `✅ 正着`；
2. **粗粒度单图标失真**：变例级单一标签无法刻画“前半段双方正着 → 某步一方走亏 → 另一方精准反杀”的真实逐着对错，须下沉至**单步级 × 执方级**定性并同步纠偏变例总标。

### A.2 Pikafish NNUE + 黄丹青原声双源交叉判定协议
- **引擎基线**：调用本机原生 `/home/gaoyq/xq_build/release/Pikafish-Linux-x86-64-universal` + `/home/gaoyq/xq_build/release/pikafish.nnue`（兜底 `tools/engine/bin/pikafish`），20 核并发对去重后的 **3,898 个全局唯一节点**做固定深度评测（`depth = 16`、`MultiPV = 2`、`Hash = 128`，约 1–2 分钟；严禁不稳定的限时搜索）；
- **单步指标**：对每条着法 `(posBefore → m → posAfter)`（走子方 `S`），记录步前最佳分 `evalBefore`（`S` 视角 cp）、步后评估 `evalAfter`（`= -evalNextSide`）、分差损失 `cpLoss = max(0, evalBefore - evalAfter)` 及变例终盘评估 `endEval`；
- **六档单步棋着定性（`StepQuality`）与交叉判定阈值**：

| 定性档位 | 编码图标 | Pikafish + 黄丹青原声双源判定标准 |
| --- | --- | --- |
| 正着 | `✅` | `cpLoss <= 45` 且原声正面/常规评价（主线正着、准确应招、精准反杀步） |
| 激斗 | `⚔️` | 弃子/对攻/飞刀高对抗着法：`cpLoss <= 85`（或原声力挺“弃子对攻/流行激斗”且 `evalAfter >= -120`） |
| 均势 | `⚖️` | `cpLoss <= 70` 且局面平稳（`|evalAfter| <= 100`），原声定性稳健/均势定式 |
| 棋理 | `🧭` | `cpLoss <= 70` 的公共开局骨架或阵势导览演示步（无实质失着） |
| 疑着·误区 | `⚠️` | ① 引擎 `80 <= cpLoss < 180` 或走后显著转劣（`evalAfter <= -120` 且 `cpLoss >= 65`）；或 ② 原声直指“误区/缓手/次序欠妥/陷阱诱着”且引擎未证为最优 |
| 反例·败着 | `❌` | ① 引擎 `cpLoss >= 180` 或走入明显败势（`evalAfter <= -260` 且 `cpLoss >= 120` / 遭强制丢子绝杀）；或 ② 原声直指“致命失着/贪吃丢子/崩盘”且引擎证实 `cpLoss >= 100` 或 `evalAfter <= -180` |

- **四大冲突裁决铁律**：
  1. **绝不误杀大师激斗正着**：弃马、弃兵等人类高对抗招若原声明确肯定且 `evalAfter >= -120`、`cpLoss <= 100`，定 `⚔️激斗` 而非 `❌`；
  2. **双面变招精确落步拆解**：如 `HDQ-C08-10`，第 22 步黑 `炮2平5` 标 `✅`，第 23 步红 `炮五进三` 标 `❌`，第 24–30 步黑反杀步标 `✅`，红黑视角彻底分离；
  3. **客观坏棋误标 `✅` 强制纠偏**：原声或旧头标为 `✅`，但 Pikafish 证实 `cpLoss >= 150` 且 `evalAfter <= -180` 的坏棋，一律降级为 `⚠️`（中度亏 `120–179cp`）或 `❌`（严重亏 `>=180cp`），并在步评尾部克制附注客观风险提示；
  4. **原声战略警告保真**：原声批为“缓手/隐患”但引擎 `cpLoss < 80` 时，标 `⚠️`（疑着·误区，不夸大为 `❌`），保留大师教学意图；
  5. **严禁反例标签向前污染公共开局步**：同一反例变例的前序公共正着（如前 15 步标准布局）按本步实际 `cpLoss` 与原声定性标 `✅/⚖️/🧭`，仅在真正走出疑着/败着的具体那一手打 `⚠️/❌`，确保分叉判性与「只考我方正着」手术刀级精准。

### A.3 零迁移编解码、三层同步与可追溯审计报告
- **`CourseStepNote` 向后兼容扩展（`core-training`，严守 `schema_version = 1`）**：
  - 协议：`[原声|✅] <精炼一句>\n\n<详细拆解>` 与 `[基础|✅] <精炼一句>\n\n<详细拆解>`（支持 `✅/⚔️/⚖️/🧭/⚠️/❌` 六档并容错无变体选择符 `⚔/⚖/⚠`）；
  - 解码新增 `quality: StepQuality?`，100% 兼容旧格式 `[原声] ` / `[基础] `（解析为 `quality = null`）与 `PLAIN` 普通 PGN 注释，确保 `RealKnowledgeDbTest` 全部既有断言零破坏；
  - 编码覆盖全部 11,178 步（至少 100% 关键分叉步与全部 11,178 步均写入规范 `StepQuality`，零 `null` 遗漏）。
- **`course_vars.explanation` 视角消歧规范**：保留首图标规范前缀；凡以反例/陷阱教学为主或含执方致命亏招的变例，首标严禁误用单边 `✅` 掩盖风险，双面变招统一明确冠以 `红... / 黑...` 主语（如 `⚠️ 红贪打中卒陷阱 / ✅ 黑现代好棋｜...`），同时为 `VariationNature` 增加执方感知解析 `parseForSide(explanation, side)`。
- **三层原子同步**：直接以 `content/huangdanqing-moves/C03.json..C47.json` 为结构化源写回单步 `[原声|X]`/`[基础|X]` 与纠偏 `source_explanation`（无需改动 121.8 万字历史验收稿 `.md`），复用 `SeedContent` + `KnowledgeGate` 管线原子更新 `xiangqi_knowledge.db`（`lines.comments`、`lines.explanation`、`course_vars.explanation`、**刷新 `meta.built_at`** 触发老设备 `KnowledgeFileInstaller` 自动热更新），严格校验非课程表 0 改动 + `KnowledgeGate` 0 非法着。
- **可追溯审计产物**：在仓库落盘可复现审计脚本与逐条审计报告 **`docs/governance/audits/cycle4c_variation_nature_audit.md`**，写明：全量统计（重审前后六档分布、改判数、各讲红/黑「只考我方正着」数量表）+ **每条改判变例及全部关键 `⚠️/❌` 分叉步的 `旧标 → 新标`、执方、步数、Pikafish `evalBefore → evalAfter (cpLoss)` 与原声依据**。

---

## Part B · 全局默写与课程体验全套 6 项升级规格（`FB-005` + 全套 1~5）

### B.1 分叉落子后即时「正着 / 警告」提示 + 根治踩陷阱绿勾/成功音 Bug（`FB-005`）
- **零剧透铁律**：落子前（`USER_TURN`）严禁透露任何分支性质、分叉角标或箭头；**仅在落子命中课内着法后瞬间判性**。
- **单步优先判性规则**：对用户所走合法边 `m`（`parent → child`）：① 优先读取该边在活跃子树各变例中第 `parent.ply` 步的 `CourseStepNote.quality`（多变例共享公共好步取非坏优解；若该边本身被全部共享变例标为 `⚠️/❌`，取最严级别 `❌ > ⚠️`）；② 仅当 `quality == null` 时回退至 `child.isPureBadSubtree` / 代表变例 `VariationNature`。
- **防闪消状态设计**：在 `TreeQuizSnapshot` 新增持久字段 `lastUserMoveVerdict: UserMoveVerdict?`（包含 `ply`、`move`、`chinese`、`quality`、`wasFork: Boolean`、`stepNote: CourseStepNote?`），**不因 440ms 后 `stepOpponentMove()` 而清空**，仅在下次用户落子、悔棋、分叉直跳或重开时刷新，确保棋友从容读完点评。
- **四阶即时反馈矩阵（同步修复 `CourseTreeQuizPane.kt:238-261`）**：
  - 🟢 **`✅ 正着` / `🧭 棋理`**：绿角标 `MoveBadge.GOOD` + `feedback.move()` + `feedback.success()`；若 `wasFork`（`parent.children.size >= 2`）展示紧凑绿卡「✅ 正着分支 · 「xxx」」+ 1 句黄丹青原声原因；非分叉普通步保持清爽不刷屏；
  - 🔵 **`⚔️ 激斗` / `⚖️ 均势`**：`MoveBadge.STRIKE`（激斗）或 `MoveBadge.GOOD`（均势）+ `feedback.move()` + `feedback.success()`；分叉口展示靛蓝卡「⚔️ 激斗变招 / ⚖️ 稳健定式 · 「xxx」」+ 1 句原声原因；
  - 🟠 **`⚠️ 疑着·误区`**：**禁止** `MoveBadge.GOOD` 与 `feedback.success()`！改打 **`MoveBadge.INACCURACY` (`?!`)** + 新增 `GameFeedback.warning()` 温和提示音（轻低音柔和双顿，区别于刺耳 `error()` 与胜利 `success()`）+ 琥珀警示卡「⚠️ 警告：误区·陷阱 · 「xxx」」+ 1 句原声警示 + 内置 **`悔一步改走正着`** 按钮；
  - 🔴 **`❌ 反例·败着`**：**禁止** `MoveBadge.GOOD` 与 `feedback.success()`！改打 **`MoveBadge.BLUNDER` (`??`)** + `GameFeedback.warning()` + 朱红警示卡「❌ 警告：反例·败着 · 「xxx」」+ 1 句原声警示 + 内置 **`悔一步改走正着`** 按钮；仍不判错扣分，棋友若不点悔棋可继续看对手演完反击加深记忆。
- **单变默写同步升级（`SkeletonSprintPane`）**：`findSiblingVariationMatch` 同步返回该兄弟着法的 `StepQuality`（及 1 句原声摘要），兄弟变招提示卡直观标明「`「xxx」是本讲另一路变招（✅ 正着 / ⚠️ 误区·陷阱），不计错`」。

### B.2 选边开考可选「全讲全量（含反例）」（默认）vs「只考我方正着」
- 新增 `enum class TreeQuizMode { ALL, USER_GOOD_ONLY }`（默认 `ALL`，严守 `DEC-014` 全量默认）。
- **执方精确过滤规则**：在 `USER_GOOD_ONLY` 下，保留变例 `v` 当且仅当 `hasMoveForSide(v, userSide)` 且 **`v` 中所有属于 `userSide` 的步均未标为 `⚠️` 或 `❌`**。由此：**对手踩陷阱、我方走出反杀正着的实战必考线 100% 保留**（如 `C08` 执黑保留 `HDQ-C08-10`、`C17` 执红保留惩罚黑方一子多动的正着线），仅剔除需我方主动走亏棋的线。
- **实库边界实测与零死胡同兜底**：实查全库发现 **`C17`（布局大忌一子多动，执黑全为黑车一子多动反例，执红 10/12 正着、执黑 0–1/12）** 与 **`C30`（巡河炮进攻龟背炮，执红 9/9 正着、执黑 0–1/9）** 在执黑视角可能出现 `goodOnlyCount == 0`：
  - 选边弹窗实时展示双模式数量；若所选执方 `goodOnlyCount == 0`，该执方的「只考我方正着」置灰并标注 `本讲该方均为反例警示，请用全量模式`；
  - 若在默写页内点击顶栏 `执红 ⇄ 执黑` 切到 `goodOnlyCount == 0` 的一方，自动平滑回落为 `ALL` 模式并弹轻提示，确保 47 讲 × 红/黑零空页、零异常。
- **进度诚实性**：`USER_GOOD_ONLY` 通关 `K/K` 时如实将这 `K` 变写入 `Settings.learnedCourseVars`；仅全讲 `N/N` 集齐才点亮整讲 `watchedLessons`。

### B.3 「悔一步」与步数条点击任意历史步无损回退重走
- **无损红线**：任何悔步/回退**绝不扣减 `sessionPassedVarIds`**、**绝不增加 `totalWrongCount`/`stepWrongCount`**，并自动清除当前 `hintArrow`、`alreadyPassedMove`、`forkJumpBanner`、`lastUserMoveVerdict` 与 `replayingCompletedBranch`。
- **`undoLastUserMove()`（工具栏「悔一步」& 警告卡「悔一步改走正着」）**：
  - 若当前在 `OPPONENT_TURN`（我方刚落子、对手未应，例如刚踩陷阱在 440ms 内点「悔一步改走正着」）：退 **1 步**直回我方刚落子的 `USER_TURN` 局面；
  - 若当前在 `USER_TURN` / `ALREADY_PASSED_PROMPT` / `VARIATION_FINISHED`（包括对手已应着后点击警告卡上的「悔一步改走正着」）：自当前步向上退回**最近一个属于 `userSide` 落子的祖先节点**（通常 2 步，正好精准回到刚走错/踩陷阱那一手之前；无更早我方步则按钮置灰）。
- **`rewindToPly(targetPly: Int)`（`MoveListStrip` 历史步点击）**：
  - 允许点击 `0 <= targetPly < path.size` 任意已走步（不可前跳，0 剧透）；
  - 若目标节点 `sideToMove == userSide` → 直接转 `USER_TURN` 等待重走；
  - 若目标节点 `sideToMove != userSide` → 转 `OPPONENT_TURN`（经正常 ~440ms 动画由对手从该步按未默优先自动应着进入下一我方步；通过 `rewindNonce` 确保 `LaunchedEffect` 取消旧协程、零竞态）。

### B.4 顶栏 `k/N` 进度胶囊点击展开「本轮通关清单」零剧透抽屉
- 将顶栏右上角 `StatusPill("k/N")` 升级为可点击胶囊（`k/N ▾`），弹出 `ModalBottomSheet`：
  - **已默通变招**：完整展示变例标题、执方性质徽标、本轮状态（`零错通关 ✓` / `有误通关`）与 1 键 **「去精读 ›」**；
  - **未默通变招**：严格打码为 **`待解锁变招 #序号`** + 锁形徽标 + `默通本路后揭晓标题与精讲`，**严禁泄露标题、步数、招法名或性质图标**。

### B.5 单变切全讲断点续考（`4B-P3-2`）+ 大讲中途断点暂存恢复
- **单变切全讲断点续考（`4B-P3-2`）**：在 `SkeletonSprintPane` 命中兄弟变招点「切换全讲全局默写 →」时，以 `mode = ALL` 携带 `initialPath = playedPrefix + attemptedMove` 传入 `CoursePage.TreeQuiz`（即使所走兄弟招为 `⚠️/❌` 也能在全量树中无缝承接）；`LessonTreeQuizEngine.restorePrefix(moves)` 沿根节点校验推进至目标局面并触发最后一步的即时性质提示，无缝续考不重走前序步。
- **大讲中途退出断点暂存（零 Room 迁移，`UserDatabase version = 1`）**：
  - 在 `SettingsRepository` DataStore 新增轻量化 JSON 键 `course_tree_quiz_checkpoints`（保留最近最多 10 条未完断点；`BackupRepository` v1 旧备份无此字段自动默认空集合，100% 兼容）；
  - 断点键 `"${lessonId}:${side.name}:${mode.name}"`，记录 `passedVarIds`、`wrongVarIds`、`totalWrongCount`、`hintCount`、`pathUci`、`treeIndex`、`elapsedMs`、`updatedAtMs`；
  - 每新默通 1 变或退出页面且 `0 < passedCount < totalTestableCount` 时自动写入；通关 `LESSON_ALL_PASSED` 或点「重头考」时自动清除；
  - 再次进入该讲该执方与模式时，若断点全部 `passedVarIds` 仍有效，弹出清爽选择：**「继续上次进度（已默通 k/N 变）→」** vs **「重头新考」**（若保存时的 `pathUci` 已在叶节点则自动执行 `jumpToNextUnfinishedFork()` 直达下个分叉口）。

### B.6 顺手清零 `4B-P3-1` / `4B-P3-3` / `4B-P3-4`
1. **`4B-P3-1`**：进入 `ALREADY_PASSED_PROMPT` 时同步置 `forkJumpBanner = null`，消除双蓝卡短时堆叠；
2. **`4B-P3-3`**：`CourseSeries.kt` 中黄丹青《布局一点通》`tagline` 末尾「单变默写」更新为 **「全讲/单变默写」**；
3. **`4B-P3-4`**：`CourseStudyPane.kt` 双选弹窗次按钮改为简洁 **`仅默当前单变（变例 ${idx + 1}/${total}）`**，彻底消除长标题省略号截断。

---

## Part C · 量化验收门禁（JVM 单测 + 红魔真机 `v0.1.0-beta.5`）
1. **数据与审计门禁**：`docs/governance/audits/cycle4c_variation_nature_audit.md` 完整落盘；`RealKnowledgeDbTest` 断言 11,178 步 100% 通过 `CourseStepNote` 解码且非空 `StepQuality`、双面变招 `HDQ-C08-10` 第 23 步红 `炮五进三` 为 `⚠️/❌` 且第 24–30 步黑反杀为 `✅`、`meta.built_at` 已刷新、非课程表 0 改动、`KnowledgeGate` 0 非法着。
2. **纯逻辑 JVM 单测（`./tools/dev/gw.sh test` 全绿）**：覆盖 `CourseStepNote` 新旧协议编解码；落子后四阶 `UserMoveVerdict` 持久留存；`USER_GOOD_ONLY` 保留对手踩陷阱反杀并过滤我方亏棋 + `0` 条兜底；`undoLastUserMove` & `rewindToPly` 无损不扣分；`restorePrefix` 与断点序列化恢复；`4B-P3-1` 清横幅；**全库 47 讲 × 红黑 × 全量/只考我方正着（188 组）自动冒烟遍历**（0 死循环、0 异常、通关数严格吻合）。
3. **红魔真机发布态自验（`versionCode 4 → 5` V1+V2+V3 同签原地覆盖升级，0 Crash / 0 ANR）**：验证 `meta.built_at` 自动热更新生效、`HDQ-C08-10` 执红踩陷阱无绿勾无成功音+弹警告卡+点 `悔一步改走正着` 回退重走正着、选边「全量 vs 只考我方正着」与 `C17` 执黑兜底、`MoveListStrip` 点历史步无损回退、顶栏 `k/N` 零剧透清单抽屉、单变切全讲断点续考与大讲退出断点恢复、`4B-P3-1/3/4` 与胡桃木/宣纸双主题全绿。
