# 《弈阶》界面瘦身与快速涨棋升级方案

> 目标：在**不增加新 Tab、不破坏已有全部能力**的前提下，做一次彻底的“入口减法 + 涨棋闭环加固”，让每天只有 20～30 分钟的业余棋手（业 3～业 5 → 业 7～业 9）打开 App 就知道该练什么、棋盘够大、背谱不爆仓、实战少送子。

---

## 一、改版红线（先定约束，防止越改越花）

1. **保持 5 个底部 Tab 不变**：`开局背谱 / 飞刀实验室 / 高速打谱 / 进阶实战 / 段位成长`。
2. **消灭“双底栏叠放”**：任何主页面不再在 5 Tab 导航条正上方再叠一排“导航性质”的底栏（工具操作只在纯棋盘交互页保留）。
3. **同一件事只有一个清晰入口**：不再让用户在「骨架速背 / 课程深谱 / 武器库课程包 / 高速打谱课程」之间猜该点哪个。
4. **复用现有底层能力**：`TrainingRepository.addMistakeCards`、知识库 `course_pos` 局面索引（11,178 个课程局面）、FSRS 调度器、本地 Pikafish 都已经齐备，本方案优先把它们串成闭环，不另起炉灶。

---

## 二、模块清单与优先级总览

| 编号 | 模块 | 优先级 | 解决的核心痛点 | 预估改动量 |
|---|---|---|---|---|
| **P0-1** | 开局页减法与双底栏清理 | **P0** | 首页入口重复、卡片文字被截断、概念打架 | 中（纯 UI） |
| **P0-2** | 「今日 20 分钟计划」+ FSRS 每日新卡限流 | **P0** | 打开不知练什么；一键收全章导致隔天到期卡爆炸 | 中（数据 + UI） |
| **P1-1** | 「高速打谱」精简看课布局 | **P1** | 展开视频时 10 层控件把棋盘挤到只剩半屏宽 | 中（纯 UI） |
| **P1-2** | 复盘页直通「一键收错题 + 脱谱课程定位」 | **P1** | 导入天天象棋败局复盘后，漏招与课程脱节 | 小～中（串已有能力） |
| **P1-3** | 陪练新增「大漏防漏自查」+「实战棋钟」 | **P1** | 业余最致命的两大失分项：中局送子 + 读秒慌手 | 中（状态机 + UI） |
| **P2-1** | 段位成长双底栏统一 + 档案本地备份/恢复 | **P2** | 底部双栏观感割裂；长期刷出来的 FSRS/错题怕丢失 | 小～中 |
| **P2-2** | 战术错题「同母题连刷巩固」 | **P2** | 错一道马后炮/抽将就跳过，缺少同类强化 | 小 |

---

## 三、逐项详细设计（精确到代码落点）

### P0-1：开局页信息架构瘦身（砍重复入口）

#### 现状问题
- [OpeningsScreen.kt](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/screens/openings/OpeningsScreen.kt) 的 `OpeningsHome` 中，中部有 4 张大卡片 + 1 条课程深谱横幅 + 7 大体系，底部又重复放了一排 4 按钮 `ToolBar`（`盲背 / 速背 / 星图 / 武器库`），叠在 5 Tab 导航条上。
- `骨架速背` 与 `课程深谱` 高度重叠，用户分不清先背哪一个；4 张大卡的副标题全部截断出省略号。

#### 改造方案
```mermaid
flowchart TD
    H["开局背谱首页（无重复底栏）"] --> T["顶部：今日练棋卡片（见 P0-2）"]
    H --> M["2张主入口卡<br/>① 学谱与速背（默认布局一点通 / 可切通用骨架）<br/>② FSRS 盲背（到期数 + 今日新卡配额）"]
    H --> S["2张工具轻入口（单行紧凑）<br/>变例星图 ｜ 我的武器库"]
    H --> L["七大开局体系列表<br/>点行进该体系课程谱 · 右侧进星图"]
```

1. **删除 `OpeningsHome` 底部的重复 `ToolBar`**（约 `OpeningsScreen.kt#L250-L255`），彻底消除双底栏。
2. **合并「学谱与速背」入口**：
   - 将 [CourseOpeningsPane.kt](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/screens/openings/CourseOpeningsPane.kt) 与 [SkeletonSprintPane.kt](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/screens/openings/SkeletonSprintPane.kt) 统一到同一个二级页面，顶部放两段切换：`布局一点通 (655)` ｜ `通用骨架 (43)`，默认落在《布局一点通》。
   - 原首页的 4 张大卡 + 大横幅收拢为 **2 张主卡 + 1 行双轻入口（变例星图 / 我的武器库）**。
3. **精简卡片副标题**：每张卡控制在 12 字以内（如 `到期 1 · 今日新卡 0/15`、`47 讲 655 变 · 导读即默写`），杜绝省略号截断。
4. **课程深谱深度默认分层**：在 `CourseOpeningsPane` 增加深度切换 `入门 ≤16步` / `全部` / `深水 ≥16步`，当用户训练段位为业 5～业 6 时，页面顶部给出轻量提示（或默认先展示主干与常用变例，一键切全部），防止一进来就被 42 步吓退。

---

### P0-2：「今日 20 分钟练棋计划」+ FSRS 每日新卡限流

#### 现状问题
- [TrainingRepository.kt](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/core-data/src/main/kotlin/com/yijie/xiangqi/data/user/TrainingRepository.kt) 中，`dueQueue` 虽有 `newLimit = 10`，但开局盲背调用的 `drill(setOf(CardKind.OPENING), limit = 20)` 直接把 `limit` 当作 `newLimit`，且未统计**当日已学新卡数**。用户一旦点「收全讲 / 收全章」，第二天会产生大量新卡与到期卡堆积。
- 5 个 Tab 平铺，缺少一个“不用思考、点一下顺着练”的今日清单。

#### 改造方案
1. **增加 `dailyNewCardLimit` 持久化设置**：
   - 在 [SettingsRepository.kt](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/core-data/src/main/kotlin/com/yijie/xiangqi/data/settings/SettingsRepository.kt) 的 `Settings` 新增 `dailyNewCardLimit: Int = 15`（在 `MasterySettings.kt` 的「训练」页提供 `5 / 10 / 15 / 20 / 30` 五档滑块）。
   - 在 `TrainingRepository.kt` 中：
     - `drill(...)` 新增 `newLimit: Int` 参数，并通过 `ReviewLogDao` 统计今日已首次学习的新卡数 `learnedNewToday`，实际允许释放的新卡数为 `(dailyNewCardLimit - learnedNewToday).coerceAtLeast(0)`。
     - 当今日到期卡清空且新卡额度用完时，盲背页明确显示 **「今日新卡配额已达 15/15，避免过载」**，并保留一个显式次按钮 **「手动加练 5 张新卡」** 给精力充沛的棋手。
2. **首页顶部升级为「今日 20 分钟练棋」引导卡**（替代原 `TodayCard`）：
   - 无需新增复杂数据库表，直接基于现有状态实时计算 4 个小步骤勾选状态：
     1. **清复习**：今日待复习开局/错题卡（完成即勾 ✓，点直接进 FSRS 盲背）
     2. **学新课**：继续下一讲未学《布局一点通》（读取 `watchedLessons` / `lastLessonId`，点直接跳对应讲次）
     3. **练算力**：完成 3 道战术题或 1 组飞刀排雷（点直达 Tab 4 战术或 Tab 2 排雷）
     4. **打一局**：完成 1 盘断点实战陪练（点直达 Tab 4 陪练）
   - 顶部只放**一个主按钮**（自动指向当前第一个未完成步骤，例如 `开始第 1 步：清空 8 张复习卡`），彻底消灭选择疲劳。

---

### P1-1：「高速打谱」精简看课布局（把棋盘还给手指）

#### 现状问题
- [StudyScreen.kt](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/screens/study/StudyScreen.kt) + [CoursePanels.kt](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/screens/study/CoursePanels.kt) 在展开视频时，垂直堆叠了 10 层控件（标题栏 + 视频 + 视频进度条 + 4 按钮讲次条 + 变化横条 + 棋盘 + 棋谱进度条 + 播放按钮条 + 6 按钮工具条 + 5 Tab 底栏），导致 1216×2688 屏幕上棋盘宽度仍被压到约 50%。

#### 改造方案（视频展开时自动从 10 层压到 6 层）
1. **合并顶栏与讲次控制**：
   - 将 `‹ 上一讲` / `下一讲 ›` 与 `已学 ✓` / `收起视频` 压缩为单行 `36dp` 紧凑胶囊条，节省约 `50dp` 高度。
2. **视频展开时精简底部播放区**：
   - 当视频展开（`videoOpen == true`）时，隐藏高大的 `PlaybackControls`（因为棋盘本身支持**左右横滑翻步** + **音量键翻步**），仅在棋盘紧下方保留一条 `32dp` 的迷你步进条（`‹` / 第 X/Y 步可拖拽细条 / `›` / `▶`）。
   - 收起视频（纯打谱/复盘模式）时，自动恢复完整的 `PlaybackControls` 与大尺寸分析面板。
3. **动态放宽棋盘高度预算**：
   - 视频高度微调至屏高 `16%`（仍清晰可读棋盘，需要细看可一键 `全屏` 横屏），省出的 `~120dp` 全部分配给 `BoardWithSidebar`，目标让视频展开状态下**棋盘宽度 ≥ 75% 屏宽**，手指落子试走不误触。

---

### P1-2：打通「实战败局复盘 → 错题本 + 脱谱课程精准推荐」闭环

#### 现状问题
- 用户把天天象棋的对局通过「全能导入」载入「高速打谱」并点「复盘」后，[StudyPanels.kt](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/screens/study/StudyPanels.kt) 的 `ReportPanel` 只能浏览统计与胜率曲线，**没有一键将 `?`/`??` 写入错题本的按钮，也没有反查《布局一点通》对应课程**。
- 而后端其实已经写好了 `TrainingRepository.addMistakeCards(items)` 和 `xiangqi_knowledge.db` 的 `course_pos` 表（11,178 个局面索引）！

#### 改造方案
1. **一键收录复盘错题**：
   - 在 `ReportPanel` 顶部增加「我执红 / 我执黑」小切换（导入对局若未指定视角，默认按棋盘当前朝向），并放置主动作按钮：**「将我方 N 处 `?`/`??` 收入错题本」**。
   - 点击后把该方的 `MISTAKE` 与 `BLUNDER` 构造成 `MistakeEntity` 列表调用 `graph.training.addMistakeCards(...)`，弹出反馈（如 `已新增 3 张错题卡，已进入 FSRS 复习`）。
2. **开局脱谱自动匹配《布局一点通》**：
   - 复盘完成时，在 `StudyViewModel` 异步遍历前 24 步的规范 Zobrist 键查询 `kb.coursePositions(...)`（查询 `course_pos` 表，毫秒级）：
     - 找到**最后一个仍在课程谱内的局面** `lastCoursePly`，以及下一手脱谱着 `lastCoursePly + 1`。
     - 若有命中且该步之后出现亏损（或直接脱谱），在 `ReportPanel` 展示一张 **「开局补课推荐」** 小卡片：
       - 文案示例：`第 8 回合起脱离《布局一点通》第 08 讲 · 急进中兵定势剖析（冲7卒后马3退4）`
       - 两个直达按钮：**`看第08讲视频`**（直接切换本讲并跳到对应时间点）｜ **`去背这条变化`**（经 `NavRequest.Opening` 直达对应谱线）。

---

### P1-3：陪练新增「大漏防漏自查」+「实战棋钟」

#### 现状问题
- 业 3～业 6 实战丢分最高频的两个场景：**中局随手走 `??` 送子**、**线上快棋读秒发慌**，目前陪练页（[SparringModel.kt](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/screens/spar/SparringModel.kt) / [SparringPane.kt](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/screens/spar/SparringPane.kt)）均无针对性机制。

#### 改造方案
1. **大漏防漏自查（`blunderGuard` 开关，默认开启，段位考核局强制关闭）**：
   - 在 `SparSetup` 增加 `blunderGuard: Boolean = true`（`isExam == true` 时强制 `false`）。
   - 用户在陪练中落子后、陪练应着前：
     - 利用已缓存的走前评估 `eval`（或快速 `depth 10 / 350ms` 评估走后局面），计算本手亏损 `cpLoss`。
     - 若 `cpLoss >= 250`（构成大漏）：**暂停陪练应着**，不直接亮出答案，而是弹出底部轻提示条：
       > **疑似大漏（约亏 3.2 分）** — 先看看对手下一手怎么反击？
       > `[ 撤回重想 ]`　`[ 看对手威胁箭头 ]`　`[ 坚持这样走 ]`
     - 若用户点「撤回重想」，不计入普通悔棋惩罚但记录一次“防漏自查”，真正养成每步落子前扫描对手反击的肌肉记忆。
2. **实战棋钟（`ClockPreset`）**：
   - 在 `SparSetup` 与 `Settings` 增加棋钟预设：
     - `不限时`（默认，兼容慢思考）
     - `5+0 快棋`（5 分钟包干）
     - `10+10 常规`（10 分钟局时 + 每步加 10 秒，贴近天天象棋）
     - `步时 30 秒`（每步 30 秒读秒，专练快速决断）
   - 棋盘上方左右紧凑展示黑/红剩余时间，剩余 ≤10 秒时字体转朱砂红并轻触觉提醒；超时按棋规判负。考核局默认采用 `10+10` 或不限时（保持原规则兼容）。

---

### P2（体验收口，可选做）

#### P2-1：消除「段位成长」双底栏 + 学习档案本地备份/恢复
1. **消除双底栏**：在 [MasteryScreen.kt](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/screens/mastery/MasteryScreen.kt) 将底部的 `SectionBar`（`总览 / 错题本 / 考核 / 设置`）移到 `ScreenHeader` 正下方，与 Tab 4「进阶实战」的顶部分段条样式完全统一，彻底消灭全 App 最后一处双底栏。
2. **本地一键备份与恢复**：在 `MasterySettings.kt` 新增「学习档案备份」卡片，通过 Android SAF（`CreateDocument` / `OpenDocument`）一键导出/恢复 `yijie-backup-YYYYMMDD.json`：
   - 备份内容：Room 的 `cards`、`repertoire`、`mistakes`、`user_games`、`daily_stats`、`exams` + DataStore 的训练与外观设置（含 `watchedLessons`）。
   - 安全红线：**不导出 BYOK API Key**，恢复采用事务覆盖或合并策略，换机/重装零丢失。

#### P2-2：战术错题「同母题连刷」
- 在 [PuzzlePane.kt](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/screens/spar/PuzzlePane.kt) 答错一道题并揭晓答案后，结果卡新增次按钮 **`同类型再练 1 题`**（按当前题的 `kind` / `theme` 与相近 rating 立刻抽取同类题），强化战术模式识别。

---

## 四、建议落地节奏与验收标准

### 推荐分两批实施（稳妥、每批独立可验收）
- **第一批（先做瘦身与限流，见效最快）**：`P0-1` + `P0-2` + `P1-1` + `P2-1（仅双底栏清理）`
- **第二批（再加实战涨棋外挂）**：`P1-2` + `P1-3` + `P2-1（备份恢复）` + `P2-2`

### 验收清单
- [ ] 全 App 5 个 Tab 中，**0 处双底栏叠放**；「开局背谱」首页所有卡片文案 0 处 `...` 截断。
- [ ] 「开局背谱」一键收全章后，进入 FSRS 盲背当日释放新卡不超过 `dailyNewCardLimit`（默认 15 张），单元测试覆盖跨日重置与手动加练。
- [ ] 「高速打谱」在红魔真机（1216×2688）展开视频时，棋盘实测宽度 ≥ 75% 屏宽，红黑双方九宫完整可见，左右滑步流畅。
- [ ] 导入一局含 `??` 大漏的对局复盘后，一键可将漏招收入错题本，且前 24 步脱谱局面能正确弹出《布局一点通》对应讲次推荐。
- [ ] 陪练开启「防漏自查」后故意走一步送车大漏，能正常拦截提示并允许撤回重想；开启 `5+0` 棋钟能正常倒计时、读秒提醒与超时判负。
- [ ] `./gradlew test` 与 `./gradlew assembleDebug` 全绿，红魔真机逐项截图确认。

---

## 五、你可以直接勾选想要做的项

回我一句编号组合即可（例如：“先做第一批” 或 “只做 P0-1、P0-2、P1-1、P1-3”）：

- [ ] **P0-1**：开局页瘦身（去重、合并课程与骨架入口、清截断）
- [ ] **P0-2**：「今日 20 分钟计划」引导卡 + FSRS 每日新卡限流
- [ ] **P1-1**：「高速打谱」视频模式棋盘放大（10 层压到 6 层）
- [ ] **P1-2**：复盘一键收 `?`/`??` 进错题本 + 脱谱自动推荐《布局一点通》讲次
- [ ] **P1-3**：陪练加「大漏防漏自查」+「实战棋钟」
- [ ] **P2-1**：段位页去双底栏 + 学习档案本地一键备份/恢复
- [ ] **P2-2**：战术答错「同母题再练 1 题」
