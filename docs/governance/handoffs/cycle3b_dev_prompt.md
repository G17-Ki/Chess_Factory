# Cycle 3B 开发任务书：连杀排雷 + Pro 盲区扫描 + `FB-002` 根治 + 内测封版体检（高放权作战简报）

> 周期：Cycle 3B · 内测封版收官之战（纯原生离线、零 DB 破坏迁移） · 关联决策：`DEC-001`、`DEC-002`、`DEC-006`、`DEC-008`、`DEC-009`、`DEC-010`
> 代码与治理基线：Cycle 3A 终版 `3ec15a3` / 治理归档 `ec45f90` · 使用方式：下方代码块可直接原样签发给 AI 开发团队。

```markdown
# 作战任务：Cycle 3B 内测封版收官之战（连杀排雷 + Pro 武器库盲区 + `FB-002` 根治 + 封版体检）

Cycle 3A（`3ec15a3`）已 5/5 全绿过验，且创始人实机反馈 **`FB-001`（过宫炮/仕角炮纠偏）已在 `3ec15a3` 提前清账，本轮切勿重复劳动**！创始人已正式拍板 `DEC-010`（选项 A），这是《弈阶》内测期核心闭环的**最后一仗**——打完即可 98 分封版！请将全部火力聚焦以下**四大主战场**：

---

## 一、我们要打赢什么（痛点 & 理想体感）

### 1. 主战场 ① · 「连杀排雷生存赛」（`DEC-010` 选项 A · Tab 4 战术顶栏双切）
- **零新 Tab、3 档零负担**：落位于 Tab 4「战术专题」顶栏双切（**`专项精练`｜`连杀排雷`**）；默认直接开打 **`5 分钟标准`**，顶栏 1 行轻胶囊可随手切节奏（**`3分快闪 / 5分标准 / 无限时3命`**）与主题（`综合排雷 / 纯杀法冲刺 / 飞刀排雷`）。3 档共用 100% 同一状态机，按档独立记个人最佳纪录至 `SparProgressStore`，绝不改 `puzzleRating`。
- **中国象棋 9×10 专属节奏**：3 命制防一错暴毙；前 5 题快速热身（`1000–1249`）早进 2~3 步组合高潮，调用 **2,472 题零延迟 `<1ms` 纯规则题池**（1,002 无歧义题 + 234 高伤飞刀 × 50% 随机左右镜像）；象棋校准连击加时：**`5连 +8s / 12连 +12s / 20连 +15s / 每+10连 +15s`**（扣命同时计时档 `-5s`）。
- **公平停表红线**：**首步落子前、对手 `220ms` 自动应着期间、答错后 `0.65s` 红箭头提示期间，倒计时必须严格暂停冻结，绝不偷跑毫秒！**
- **结算裂变与 3A 闭环**：新中式朱砂称号方印（6 阶）+ 破纪录金标 + **本局绊脚石 1~3 题缩略复盘与一键「全收进复仇错题（FSRS）」直通 3A 首页** + **`1080×1560` 连杀战报分享图**（清晰标明档位口径，复用 `SharePosterRenderer` 宣纸/胡桃木双版，做好称号方印自适应缩字防冲框）。

### 2. 主战场 ② · Pro「开局盲区扫描仪（`RepertoireGapScanner`）」（Tab 1 我的武器库 · `<50ms`）
- **核心算法**：在 `RepertoirePane` 内落地 14 半回合概率 BFS（`<0.5%` 剪枝、最多 600 节点，按 `canonicalKey` 合并镜像与转置）× `trainingRank` 对手遭遇频次 × **近 20 盘个人实战脱谱 `×3` 危险加权**（严格复用 3A 防污染白名单 `PersonalGameSources.ALL && userSide != null`，绝不混入古谱/课程/拆谱）。
- **课程/飞刀联动与一键补漏**：反查 `course_pos` 标 **`第 XX 讲专解`**、查飞刀标 **`⚠️ 含飞刀`**；每个高危盲区直达 **`一键补进武器库`**（自动派生 FSRS 卡，**务必与已有前缀谱线平滑共存/去重，避免生成重复臃肿条目**）/ **`看第 XX 讲`** / **`星图细看`**。
- **严格分层（`DEC-002`）**：Pro 模式顶部直出扫描卡（红/黑切边 + 覆盖率进度 + Top 3~5 高危盲区）；标准私教模式零打扰，仅在扫出高危盲区（`reachProb >= 10%` 或 `realHits >= 1`）时露 1 行柔和提示条，点开再展简明补漏单。

### 3. 主战场 ③ · 创始人实机反馈 `FB-002` 根治（纯离线开局前瞻 + 讲义按步锚定）
- **落地 `SPEC-FB002` 方案 1（零 DB 重建、`<1ms/步`）**：彻底根治《布局一点通》与开局谱线 69.6% 套话复读（`"调整子力位置"` / `"子力更为灵活"`）！
  1. 新增 5 层确定性 **`OpeningIntentExplainer`**（直接战术与亮车/护子解围 → 基于 `plannedMoves` 的显式后续铺垫与连贯计划：腾位出子/同子二连/开路活马/设伏反击 → `makeNull()` 1-ply 暗伏威胁 → 经典开局阵型与出子意图 → 封杀空套话）；
  2. **修复 `炮二平五` 假牵制误报**：`pinnedPieces()` 排除沿原纵线的未过河兵卒，提升 `CENTRAL_CANNON` 优先级；将 `Motif.MOBILITY` 降权至最低并**禁作开局步（`ply <= 20`）主标题**，标准模式彻底隐藏原始可动着法计数；
  3. **打通全链路**：`SkeletonSprintPane.buildPlyInfos` 与 `StudyPanels.CurrentMovePanel`（及 `StudyViewModel`/`DrillPane`/`ByokCoach`）一律透传后续 `plannedMoves` 与 `ply`；**`SkeletonSprintPane` 统一改走 `CoachNarrator` 适配直白/沉稳双风格，标准模式隐藏裸 `引擎评估 +0.25`**；
  4. **零幻觉按步锚定 48 讲干净讲义**：以 **`CourseNotesAnchor`**（硬门禁：局部窗口 `[i-3..i+3]` 至少双招共现，零跨分支误配）把 48 讲零错字 `course_lessons.notes` 按步渲染为轻克制「黄老师讲义要点」卡片；同时用轻量 **`CourseTranscriptSanitizer`** 清洗 `ply == 0` `course_vars.quote` 中的常见 ASR 同音错字（如 `视角炮→仕角炮`、`足邻居→卒林车`、`两桶水→两头蛇`）。

### 4. 主战场 ④ · 内测封版体检与 SAF 备份零丢失
- **SAF 备份补全最后拼图**：在 `BackupRepository` 的 `BackupDocument` 新增可选字段 `progress: ProgressDto? = null`（完整囊括 `SparProgressStore` 战术等级分、已解题集、残局星级与连杀各档纪录）并补齐 `SettingsDto` 的 3A/3B 新增偏好；保持 `ignoreUnknownKeys = true` 100% 兼容旧 v1 备份，确保「导出 → 清库清 prefs → 恢复」全字段零丢失。
- **冷启动、缓存卫生、长时引擎与三主题终检**：应用启动后台自动清理 `>24h` 的 `share_cards/` 与 `ocr_*` 临时缓存；核查 `SoundEngine` 预热绝不阻塞冷启动首帧；验证长时连续复盘内存稳定且退后台/空闲 30s 后 Pikafish 进程干净回收；三套主题（胡桃木/宣纸/墨玉夜）终检过关并恢复默认胡桃木标准态。

---

## 二、参考线索（起点地图，不限范围）

- **两份完整细化规格（请先快速通读）**：`docs/governance/proposals/cycle3b_spec.md`、`docs/governance/proposals/fb002_opening_explanation_spec.md`、`docs/governance/DECISION_LOG.md`（`DEC-010`）。
- **已核对的关键源码落点**：
  - 连杀与战报：`ui/screens/spar/PuzzlePane.kt`、`PuzzleModel.kt`、`PuzzleLogic.kt`、`SparKit.kt`（`SparProgressStore`）、`ui/share/SharePosterModels.kt` & `SharePosterRenderer.kt`。
  - 盲区扫描：`ui/screens/openings/RepertoirePane.kt`、`OpeningsModel.kt`、`OpeningsLogic.kt`、`core-data/.../user/Entities.kt`（`PersonalGameSources`）、`TrainingRepository.kt`。
  - `FB-002` 解说升级：`core-training/.../explain/MotifExplainer.kt` & `CoachNarrator.kt`、`ui/screens/openings/SkeletonSprintPane.kt`、`ui/screens/study/StudyPanels.kt` & `StudyViewModel.kt`。
  - 封版体检：`core-data/.../user/BackupRepository.kt`、`SettingsRepository.kt`、`app/.../YiJieApp.kt`、`audio/SoundEngine.kt`、`core-data/.../engine/EngineService.kt`。

---

## 三、充分放权与高标准期待

连杀的顺滑心流与听觉反馈、盲区去重入库的优雅算法、开局前瞻意图的自然棋理语言、以及战报海报视觉微调，**全部交由你以 98 分内测封版标准自主发挥**！尤其在 `FB-002` 上，请站在一位真懂象棋的业6 棋友视角苛刻审视每一步解说——哪怕是安静开局步，也要一眼说出它的后续图谋或定式棋理，让创始人复测《布局一点通》时眼前一亮！

---

## 四、仅有的硬底线 & 验证方式

1. **红线与零膨胀**：`UserDatabase` 稳守 `version = 1`；绝不新增第 6 个底栏 Tab；绝不引入付费墙、云账号或联网排行（`DEC-001`/`DEC-002`）；不改动 `docs/governance/` 档案。
2. **硬性 JVM 单测 + 全量构建**：
   - 补齐连杀状态机（含停表窗口冻结与加时/扣命）、`RepertoireGapScanner`（含个人白名单防污染与 `<50ms` 性能）、SAF 导出→清空→恢复往返一致（含旧 v1 兼容）单测；
   - **必须实现并全绿通过 `fb002_opening_explanation_spec.md §4.2` 的全部 7 条量化回归断言**（`OpeningIntentExplainerTest` + `CourseNotesAnchorTest`：5 条主线前 10 步套话率 `<10%`、零连续 2 步复读、`MOBILITY` 禁作开局主标题、`炮二平五` 非牵制、`马二进三→车一平二→车二进六` / `炮9退1→炮9平7` / `兵三进一→两头蛇+马三进四` / `象7进5` 护卒、零跨分支误配）；
   - 运行 `./tools/dev/gw.sh test :app:assembleDebug` 100% 全绿。
3. **红魔真机全链路自验（含拉图查验）**：
   - 连杀排雷实测 3 档切换、停表不偷跑、绊脚石一键收复仇错题（回首页触发昨日大漏）并 **`adb pull` 查验宣纸/胡桃木连杀战报图（档位口径清晰、朱砂印不冲框）**；
   - Pro/标准双视角实测武器库盲区扫描与一键补漏（验证去重且生成 FSRS 卡）；
   - 实机连翻《布局一点通》第 7 / 24 / 35 讲前 12 步（速背导读 + 学习页 + 直白/沉稳双切），确认逐着点明后续意图、讲义要点无 ASR 错字且零套话复读；
   - 验证冷启动首帧、SAF 备份恢复全字段一致、连续复盘后内存与 30s 空闲 Pikafish 回收、三主题终检后恢复胡桃木标准态，提交干净 commit 移交「用户角度」终审！
```
