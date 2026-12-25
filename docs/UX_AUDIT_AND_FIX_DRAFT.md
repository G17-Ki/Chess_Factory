# 《弈阶》真机 UX 体验审计报告与可直接落地修复稿

> **测试版本**：`commit 3bbac53`（`feat(ux): implement 7 UX slimdown & rapid chess-improvement upgrades`）
> **实机环境**：红魔 NX809J（1216×2688 / Android 16 / 默认核桃木深色主题 / 本地 48 讲视频已就绪）
> **稳定性**：完整走通 5 大 Tab、全部子页、实战 5+0 棋钟、大漏防漏实机触发、全盘 83 步复盘、战术揭晓与设置各分页，**`AndroidRuntime:E` / Fatal 崩溃 0 次**。
> **文档目标**：先站在一个真实的业5~业9 棋友视角给出坦诚的实机体验反馈，再按 **P0 / P1 / P2** 输出精确到文件路径、行号、根因与改法的**可直接施工修复稿**。

---

## 一、真机总评：这次改版做对了什么，还卡在哪里？

### 1.1 实机体验最惊艳的 5 处质变（值得点赞）

1. **视频看课大棋盘（`StudyScreen` 展开态）**：把顶部压成 32dp 单行、底部换用 30dp `MiniPlyBar` 后，棋盘直接撑到 ~80% 屏宽，上下双九宫清晰不误触，48/48 讲视频实机可播，**彻底治好了旧版“邮票棋盘”的顽疾**。
2. **大漏防漏自查实机效果极佳**：在 5+0 快棋中故意走出 `2. 炮五进四`（白送中炮），系统不到 0.5 秒暂停棋钟并拦截弹出 `疑似大漏（约亏 4.9 分）`；先不剧透正着，点「看威胁箭头」后画出醒目红箭头 `马7进5` 吃炮——**这就是涨棋最需要的“多看一步反击”训练！**
3. **复盘「开局补课推荐」真能打通闭环**：实测对一盘 1956 年名局复盘时，系统自动检出 *「第 5 回合（仕四进五）起脱离《布局一点通》第 15 讲……课程推荐：炮八平七」*，一键就能「看第15讲视频」或「去背这条变化」。
4. **首页「今日 20 分钟练棋」方向极对**：打开 App 终于知道今天该干什么，4 步进度卡 + 唯一红主按钮，加上段位成长把 4 项页签挪到顶部，**整体视觉清爽度比上一版提升了一个量级**。
5. **错题本迷你棋盘缩略图非常加分**：每道错题自带带红/绿箭头的迷你棋盘 + 母题标签，一眼就能回忆出当时的局面。

### 1.2 从真实用户视角发现的核心痛点总结

上手实测一圈后，当前版本仍有 **15 处明显的真机体验瑕疵**，其中 **6 个 P0 问题**会直接造成“看不见字 / 按钮被腰斩 / 看不到绝杀棋子 / 跨天进度误判”，**5 个 P1 问题**会让筛选和找入口别扭，**4 个 P2 问题**影响长期涨棋心智：

| 级别 | 数量 | 典型现象（均附真机截图实证） |
| :--- | :---: | :--- |
| **P0 必修 Bug** | 6 项 | 核桃木深色主题「执黑」变黑字隐形；飞刀详情页播放键被腰斩；战术题揭晓答案后把**黑将和绝杀子滚出屏幕**；打谱页**收起视频后棋盘反比展开视频小 28%**；「学新课」跨天永久误勾完成；复盘报告点「跳到第 N 步」页面不回滚看不到棋盘 |
| **P1 顺滑度修复** | 5 项 | 「步时 30秒」「扩展资产」多处右缘截断且「关于」不可见；实战陪练首屏被静态初始棋盘霸占、新功能全埋在折叠线以下；「学谱与速背」顶部 6 层堆叠 + `≤16 / ≥16` 重叠 + 1 步演示卡排最前 + `收本筛(336)` 零确认；「我的武器库」残留双底栏；多变 PV 硬截断 / 复盘漏黑方棋手名 / 飞刀数字前缀回退 |
| **P2 涨棋心智打磨** | 4 项 | 首页 `待清 1` / `到期 1` vs 段位成长 `到期卡片 4` 口径未注明；「通用骨架」多张卡截断后长得一模一样；战术题重复 `杀法` 标签 + 名家飞刀显示 `业5遭遇 —`；防漏拦截时右侧 WDL 胜率条未同步 |

---

## 二、P0 必修视觉与功能 Bug（6 项）

---

### P0-1 · 深色主题下「黑方」文案隐形（两处硬编码 `OpeningColors.Ink`）

| 真机实拍证据 | 现象描述 |
| :---: | :--- |
| ![我的武器库-执黑隐形](./manual_images/06_repertoire.png) | 在默认**核桃木深色主题**打开 `开局背谱 → 我的武器库`，上方「一键推荐套餐」右侧卡片的标题 **「后手 · 执黑」** 几乎融进深棕背景里完全看不清；下方「课程深谱包」把 `执黑盲背` 改用了黛蓝（清晰可见），但上方套餐卡漏改。同时代码审计发现 `DrillPane` 执黑盲背时右上角 `StatusPill("执黑")` 也用了同一个硬编码墨黑色。 |

- **精确代码位置**：
  - `app/src/main/kotlin/com/yijie/xiangqi/ui/screens/openings/RepertoirePane.kt:394`
    ```kotlin
    val color = if (side == Side.RED) LocalBoardPalette.current.redInk else OpeningColors.Ink
    ```
  - `app/src/main/kotlin/com/yijie/xiangqi/ui/screens/openings/DrillPane.kt:325`
    ```kotlin
    StatusPill(if (userSide == Side.RED) "执红" else "执黑", color = if (userSide == Side.RED) OpeningColors.Vermilion else OpeningColors.Ink)
    ```
  - 根因：`OpeningColors.Ink = Color(0xFF2B2622)` 仅适配宣纸浅色主题，在深色核桃木 / 玉夜主题下对比度 < 1.3:1。
- **修复方案**：
  - 将上述两处 `OpeningColors.Ink` 统一改为 `OpeningColors.Indigo`（与 `RepertoirePane.kt:454` 的 `CoursePackCard` 保持完全一致，且在宣纸 / 核桃木 / 玉夜三套主题下均有高对比度），或增加主题感知辅助色 `OpeningColors.blackSideAccent()`（深色背景用 `Color(0xFF8AA8C7)` / `OpeningColors.Indigo`，浅色背景用 `OpeningColors.Ink`）。
- **验收标准**：在核桃木、玉夜、宣纸三套主题下进入「我的武器库」和「FSRS 盲背（执黑卡）」，文字对比度清晰可读。

---

### P0-2 · 飞刀详情页播放控件被底栏腰斩，关键局面讲解完全掉出首屏

| 真机实拍证据 | 现象描述 |
| :---: | :--- |
| ![飞刀详情页裁切](./manual_images/08_trap_detail.png) | 点进任意飞刀详情页（如 `15集中兵力，声东击西`），棋盘占据过多高度，导致下方的 `PlaybackControls`（大圆播放键与步进键）**被底部操作条从中间拦腰切掉一半**，`StepCaption`（关键局面说明）与 `飞刀讲解` 卡片完全掉出屏幕，必须手滑才能看清这一步为什么要走。 |

- **精确代码位置**：
  - `app/src/main/kotlin/com/yijie/xiangqi/ui/screens/traps/TrapDetail.kt:129-165`
  - 根因：`TrapDetail` 直接使用普通 `Column(Modifier.weight(1f).verticalScroll(...))` 且 `BoardWithSidebar` **未传 `maxBoardHeight`**（全屏宽渲染后高达 ~490dp），不像 `SparPlayView` 使用 `BoardScrollColumn` 动态扣减下方空间。
- **修复方案**：
  1. 将 `TrapDetail.kt:129` 的滚动容器改为 `BoardScrollColumn(Modifier.weight(1f), reserve = 168.dp) { maxBoard -> ... }`，把 `maxBoardHeight = maxBoard` 传入 `BoardWithSidebar`。
  2. 将 `PlaybackControls`（或精简为紧凑单行步进条，参考 `StudyScreen.MiniPlyBar`）与 `StepCaption` 控制在 `168.dp` 预算内，使**棋盘 + 招法条 + 步进控制 + 关键局面一句说明**在首屏完整呈现、零裁切，继续下滑再看完整 `飞刀讲解` 与 `各段位遭遇率`。
- **验收标准**：NX809J 首屏进入任意飞刀详情页时，播放按钮完整无裁切，且 `StepCaption` 的「关键局面 / 痛击」文字直接可见。

---

### P0-3 · 战术题揭晓答案 / 解完后自动滚底，把棋盘上方 2 排（含黑将与绝杀子）裁出屏幕！

| 真机实拍证据 | 现象描述 |
| :---: | :--- |
| ![战术题揭晓答案裁切棋盘](./manual_images/17_spar_puzzle_consolidate.png) | 在 `进阶实战 → 战术专题` 点「答案」（或做错/解出后），界面自动滚动到底部展示 `同类型再练 1 题`，结果**棋盘上方两排被整个卷出视口**——图中 `1. 兵七进一` 正是在上方黑方九宫绝杀，但用户连黑将和送杀的红兵都看不见！同时下方出现了两个紧挨着的「下一题」按钮（卡片里一个，底栏里还有一个）。 |

- **精确代码位置**：
  - `app/src/main/kotlin/com/yijie/xiangqi/ui/screens/spar/PuzzlePane.kt:85-100`（`reserve = 150.dp` + `scroll.animateScrollTo(scroll.maxValue)`）
  - `app/src/main/kotlin/com/yijie/xiangqi/ui/screens/spar/PuzzlePane.kt:183-220`（`FilledTonalButton("同类型再练 1 题")` + `OutlinedButton("下一题")` 与底栏 `ToolButton("下一题")` 重复）
- **根因**：作答完成态在棋盘下方新增了 `MoveListStrip` (~44dp) + `headline` (~32dp) + 解答文案 (~44dp) + 等级分/FSRS 行 (~40dp) + 按钮行 (~56dp) ≈ **216dp**（加上棋盘上方 `StatusPill` 约 36dp），远超 `reserve = 150.dp`，导致 `animateScrollTo(scroll.maxValue)` 强行把棋盘顶出屏幕。
- **修复方案**：
  1. 在 `PuzzlePane` 中按状态动态调整预留高度：`reserve = if (pm.status == PuzzleModel.Status.SOLVING) 150.dp else 235.dp`（或把 `headline` + 答案简述 + 等级分压成紧凑 2~3 行卡片，确保总高度 ≤ 195dp）。
  2. **去掉卡片内重复的「下一题」按钮**：底栏最右侧已经是醒目的「下一题」按钮，卡片里只保留高优先级的 **「同类型再练 1 题」**（答错/看答案时实心朱砂突出，一次做对时描边轻展示）+ 紧凑解答文案。
  3. 如此一来，**作答完毕后整个 10×9 棋盘完整不动**，用户一眼看清绝杀终局，同时直接点到「同类型再练 1 题」。
- **验收标准**：战术专题点「答案」和亲自解出后，上方黑方底线与下方红方底线均 100% 在屏幕内，且无重复「下一题」按钮。

---

### P0-4 · 高速打谱「收起视频」后棋盘反而比「展开视频」更小，且下方讲义标签被腰斩

| 展开视频（反而是大棋盘） | 收起视频（棋盘竟缩小 ~28%，且胶囊被腰斩） |
| :---: | :---: |
| ![展开视频大棋盘](./manual_images/09_study_video.png) | ![收起视频反而缩水](./audit_images/study_collapsed_bug.png) |

- **用户感受**：用户点「收起视频」的心理预期是“关掉视频，我要用**更大**的棋盘专注摆棋”，结果实机收起视频后，棋盘竟然从 ~80% 屏宽**猛缩到 ~65% 屏宽**！而且滚动区底部恰好露出 `CourseNotesPanel` 的标题并把 `全线 12 步`、`视频已核` 两个胶囊从中间一刀切半。
- **精确代码位置**：
  - `app/src/main/kotlin/com/yijie/xiangqi/ui/screens/study/StudyScreen.kt:238`
    ```kotlin
    val boardHeight = if (videoOpen) (viewport - 2.dp).coerceAtLeast(180.dp) else (viewport - 130.dp).coerceAtLeast(260.dp)
    ```
  - 根因：收起视频时，顶部恢复为完整 `ScreenHeader`（多占 40dp），底部切回高大的 `PlaybackControls`（比 `MiniPlyBar` 多占 74dp），两头已经吃掉 ~114dp 视口高度，第 238 行又硬生生额外扣掉 `130.dp` 给下方预览，导致 `boardHeight` 暴跌至 ~336dp，比视频展开时（~466dp）还矮了一大截！
- **修复方案**：
  1. 收起视频态将预留高度从 `130.dp` 降为 `56.dp`（只稳稳展示完整的 `MoveListStrip`，不尴尬地露半张 `CourseNotesPanel` 卡）：
     ```kotlin
     val boardHeight = if (videoOpen) (viewport - 2.dp).coerceAtLeast(180.dp) else (viewport - 56.dp).coerceAtLeast(280.dp)
     ```
  2. 同时精简 `PlaybackControls` 的垂直内边距与滑杆间距（减少约 20~24dp 高度），使「收起视频」时棋盘达到接近全宽（≥ 88% 屏宽），真正兑现“收起视频 = 更大棋盘”。
- **验收标准**：在 `StudyScreen` 反复切换「收起视频 / 播放视频」，收起视频态的棋盘面积必须**严格大于**展开视频态，且滚动区域底缘不再出现被拦腰切半的文字或胶囊。

---

### P0-5 · 「今日 20 分钟练棋」第 2 步「学新课」跨天永久误判为已完成

- **用户复现路径**：
  1. 周一看了《布局一点通》第 1 讲并点「标已学」；此时 `settings.lastLessonId = "C01"` 且 `"C01" in settings.watchedLessons`。
  2. 周二、周三、周四……每天打开 App，只要还没点开第 2 讲，首页第 2 步「学新课」**一进来就默认打绿勾 `✓` 完成**，主按钮直接跳过「学新课」跳去第 3 步！
- **精确代码位置**：
  - `app/src/main/kotlin/com/yijie/xiangqi/ui/screens/openings/OpeningsScreen.kt:211` & `:338`
    ```kotlin
    lastLessonWatched = model.settings.lastLessonId != null && model.settings.lastLessonId in model.settings.watchedLessons,
    // ...
    val lessonDone = totalLessons > 0 && (watchedCount >= totalLessons || lastLessonWatched)
    ```
  - 顺带发现 `OpeningsScreen.kt:361` 硬编码了 `"47 讲已全学"`，应改为 `"$totalLessons 讲已全学"`。
- **修复方案**：
  1. 在 `Settings`（DataStore）新增字段 `lastLessonWatchedDay: Long = 0L`（或复用 `DailyStatEntity` 增加 `lessons: Int = 0` 列；改 `Settings` 零数据库迁移成本且可随备份一起保存）。
  2. 当用户在 `StudyViewModel.setWatched(lessonId, true)` 标记任意一讲为已学时，同时写入 `lastLessonWatchedDay = LocalDate.now().toEpochDay()`。
  3. `OpeningsScreen` 中改为判断 `val learnedLessonToday = model.settings.lastLessonWatchedDay == LocalDate.now().toEpochDay()`，则 `lessonDone = (totalLessons > 0 && watchedCount >= totalLessons) || learnedLessonToday`。
- **验收标准**：昨天标完第 1 讲已学，今天（系统日期 +1 天）打开首页时第 2 步自动重置为未完成，主按钮引导继续看第 2 讲；今天再标完第 2 讲后立刻打勾。

---

### P0-6 · 复盘报告点击「跳到第 N 步 / 胜负手 / 胜率曲线」后不自动滚回棋盘

| 真机实拍证据 | 现象描述 |
| :---: | :--- |
| ![复盘报告在折叠线以下](./manual_images/12_study_report_offbook.png) | 用户下滑到 `专业复盘报告` 看完曲线与「开局补课推荐」，点击 **「跳到第 9 步」** 或 **「胜负手 · 39. 炮二平五」**，页面停留在原地纹丝不动——因为棋盘在最顶部（屏外），用户以为按钮没反应，只能再手动一路滑回顶部看棋盘！ |

- **精确代码位置**：
  - `app/src/main/kotlin/com/yijie/xiangqi/ui/screens/study/StudyScreen.kt:239`（使用了未保存引用的匿名 `rememberScrollState()`）
  - `StudyScreen.kt:299`（`ReportPanel.onSelectPly`）与 `StudyScreen.kt:343`（底栏 `胜负手` 按钮）
- **修复方案**：
  1. 在 `StudyScreen` 顶部声明 `val scrollState = rememberScrollState()` 与 `val scope = rememberCoroutineScope()`。
  2. 在 `ReportPanel` 的 `onSelectPly`（含 `EvalGraph` 点击、`胜负手` 芯片、`开局补课推荐` 的「跳到第 N 步」）以及底栏「胜负手」按钮中，调用 `vm.goTo(target)` 后顺手触发 `scope.launch { scrollState.animateScrollTo(0) }`。
- **验收标准**：下滑到 `开局补课推荐` 点击「跳到第 9 步」后，页面平滑滚回顶部，棋盘立即定位到第 9 步局面。

---

## 三、P1 体验顺滑度与布局清理（5 项）

---

### P1-1 · 多处横向胶囊行右侧截断且无滚动提示（「步时 30」「扩展资」「关于」藏在屏外）

| 实战棋钟右缘截断（陪练 & 设置两处皆然） | 设置页子标签截断（「关于」完全看不见） |
| :---: | :---: |
| ![设置-训练-棋钟截断](./manual_images/23_settings_backup.png) | ![设置子标签截断](./audit_images/settings_tabs_clipped.png) |

- **精确代码位置**：
  - `app/src/main/kotlin/com/yijie/xiangqi/ui/screens/spar/SparringPane.kt:140` & `SparKit.kt:225`（`ChoiceChips`）
  - `app/src/main/kotlin/com/yijie/xiangqi/ui/screens/mastery/MasterySettings.kt:94` & `:507` & `MasteryWidgets.kt:153`
  - `core-data/.../Settings.kt` 中 `ClockPreset.PER_MOVE_30.label`（`"步时 30秒"`）
- **修复方案**：
  1. **实战棋钟 4 项一屏完整显示**：把 4 个预设的紧凑文案调整为 `不限时` / `5+0` / `10+10` / `30秒/步`（或在该处改用 `FlowRow`），在 360dp~410dp 手机屏上 4 个胶囊完整落在一行内，不再需要横滑。
  2. **设置 6 个子标签给出可见边界或自动换行**：在 `MasterySettings.kt:94` 将顶部 6 个子标签改为两行紧凑 `FlowRow`（`引擎 / 云库·教练 / 外观·声效 / 训练 / 扩展资产 / 关于`），或者为横滑条增加右侧淡出遮罩（`drawWithContent` + `Brush.horizontalGradient`）并缩减 `Pill` 横向内边距至 `10.dp`，让用户一眼就知道「关于」可点。

---

### P1-2 · 「实战陪练」设定页静态初始棋盘霸占首屏，把棋钟与防漏自查全挤到折叠线以下

| 刚进实战陪练首屏（看不见棋钟与防漏） | 下滑后才能看到核心新功能 |
| :---: | :---: |
| ![陪练设定首屏](./audit_images/spar_setup_fold.png) | ![陪练设定下半屏](./manual_images/13_spar_setup.png) |

- **用户感受**：从标准初始局面开打时，上面 `300.dp` 静态初始棋盘没有任何信息量（每个棋友都知道象棋初始摆法），却把本次最重要的两个训练开关——**「实战棋钟」**和**「大漏防漏自查」**——全挤到了首屏之外！
- **精确代码位置**：`app/src/main/kotlin/com/yijie/xiangqi/ui/screens/spar/SparringPane.kt:125-133`
- **修复方案**：
  - 仅当 **`s.fromPosition == true`**（从开局星图 / 飞刀 / 打谱台断点跳转开打）时展示 `260.dp` 局面预览棋盘；
  - 当 **`!s.fromPosition`**（从标准初始局面开打）时，省去静态大棋盘，改为顶部紧凑一句话横幅（「从标准初始局面开局 · 赛后自动定位第一手脱谱点与致命转折点」），让 **陪练段位 + 陪练风格 + 实战棋钟 + 我执 + 大漏防漏自查 + 开始对局** 全部一屏直出，零滚动即可开战！

---

### P1-3 · 「学谱与速背」顶部 6 层筛选堆叠、`≤16 / ≥16` 边界重叠、1 步概念卡居首、`收本筛(336)` 无确认

| 真机实拍证据 | 4 个并发小问题 |
| :---: | :--- |
| ![学谱与速背顶部过厚](./manual_images/02_learn_course.png) | 1. **顶部 6 层固定条**（标题 + 两段切换 + 体系行 + 深度行 + 执色/按钮行 + `业5优先` 蓝条）吃掉近 **45% 屏高**，列表首屏只够露出 2 张半卡片。<br>2. **边界重叠**：`入门 ≤16步` 与 `深水 ≥16步` 都包含 `16步`（`CourseOpeningsPane.kt:47-50` & `:213-216`）。<br>3. **首印观感弱**：排在第 1、2 位的是仅 **1 步** 的 `过宫炮基本形（炮二平四）` 和 `仕角炮基本形（炮二平六）`，配着大红按钮「导读默写」，新手第一眼容易觉得“这就叫背谱？”<br>4. **防误触缺失**：`收本筛(336)` 紧邻主按钮 `速背下一条`，误触一下无任何确认直接灌入 336 条谱（2,000+ 张 FSRS 卡）到武器库。 |

- **精确代码位置**：`app/src/main/kotlin/com/yijie/xiangqi/ui/screens/openings/CourseOpeningsPane.kt:46-50, 213-216, 279-288, 296-318, 424-480`
- **修复方案**：
  1. **消除深度重叠**：改为 `入门 ≤15步`（`plies <= 15`）| `全部` | `深水 ≥16步`（`plies >= 16`）。
  2. **减薄顶部高度**：移除独立的 `intro-tip` 提示行（第 296-318 行），直接把当前筛选总数显示在 `入门 ≤15步 (310)` 胶囊内；把 `执红/执黑` 与 `深度` 合理归位，为列表多释放 ~90dp 空间。
  3. **批量收录二次确认**：`collectBatch` 在 `list.size >= 20` 时弹出 `AlertDialog`（「确认收录 ${list.size} 条课程变化（执红）？系统将按每日 ${dailyLimit} 张新卡节奏逐步释放」），杜绝手滑灌库。
  4. **区分 1~2 步演示卡与正式谱线**：`line.moves.size <= 2` 的概念演示变例，按钮文案改为轻量的「看演示」而非主红按钮「导读默写」，且 `速背下一条` 默认跳过 `moves.size <= 2` 的单步概念卡，直接从真正有招法来回的实战变化开始。

---

### P1-4 · 「我的武器库」残留双底栏，裁切下方「一键收录」按钮

| 真机实拍证据 | 现象描述 |
| :---: | :--- |
| ![我的武器库双底栏](./manual_images/06_repertoire.png) | `我的武器库` 是整个 App 瘦身后**唯一残留“列表页底栏 + 5-Tab 导航栏”双底栏**的页面（`导入谱 / 套餐 / 盲背到期 / 星图` 叠在底栏上方），把列表底部的「一键收录」按钮裁掉下半截；而且其中的「套餐」按钮只是滚回顶部（但推荐套餐本来就在顶部第一张卡），明显多余。 |

- **精确代码位置**：`app/src/main/kotlin/com/yijie/xiangqi/ui/screens/openings/RepertoirePane.kt:149-151, 252-257`
- **修复方案**：
  - 删除底部 `ToolBar`（第 252-257 行）；
  - 将唯一刚需动作 **「导入谱」** 放进 `PaneHeader` 右侧（作为 `SmallAction("导入谱", icon = OpeningIcons.Import)`，空闲时显示，导入中切换为 `StatusPill(busy)`）；
  - 「盲背到期」与「星图」首页已有直达入口，单条谱线展开后也自带「盲背此线 / 星图」，不再在列表底部重复占位。

---

### P1-5 · 三处细节截断与数据瑕疵打包修复

1. **高速打谱「引擎多变」招法硬截断无省略号**（证据见下图 `马八`、`相七` 被硬斩紧贴 `均势 · d18`）：
   - 位置：`app/src/main/kotlin/com/yijie/xiangqi/ui/screens/study/StudyPanels.kt:187-193`
   - 改法：给 PV `Text` 加上 `overflow = TextOverflow.Ellipsis`，并在 PV 与评估分数之间增加 `Spacer(Modifier.width(8.dp))`。
2. **复盘报告漏显黑方棋手名**（证据见 `11_study_report_summary.png`：左侧 `红方 · 保定邓裕如`，右侧只写 `黑方`）：
   - 位置：`app/src/main/kotlin/com/yijie/xiangqi/ui/screens/study/StudyPanels.kt:379-384`
   - 改法：同步解析黑方名：
     ```kotlin
     val redName = g?.subtitle?.substringBefore(" 对 ", "")?.takeIf { it.isNotBlank() && it.length <= 12 }
     val blackName = g?.subtitle?.substringAfter(" 对 ", "")?.substringBefore(" · ")?.takeIf { it.isNotBlank() && it.length <= 12 }
     SideCard("红方", redName?.takeIf { it != "红方" }, r.red, ...)
     SideCard("黑方", blackName?.takeIf { it != "黑方" }, r.black, ...)
     ```
3. **名家飞刀标题残留文件数字前缀**（证据见 `07_trap_lab.png`：`15集中兵力，声东击西`、`14贪子失误败局定`）：
   - 位置：`tools/data_pipeline/src/main/kotlin/com/yijie/xiangqi/pipeline/Miners.kt:502-508` + UI 兜底 `app/src/main/kotlin/com/yijie/xiangqi/ui/screens/traps/TrapUi.kt`
   - 根因：`Miners.kt:506` 只剥离后接分隔符的序号 `^\s*[0-9]+(?=[\s.、_\-])`，未剥离紧贴中文的前导编号。
   - 改法：在 `TITLE_PREFIXES` 补充 `Regex("""^\s*[0-9０-９]{1,3}(?=[\u4e00-\u9fff])""")`，同时在 `TrapUi.kt` 增加 `internal fun cleanTrapTitle(name: String)` 渲染层兜底，不等重打 DB 即可立即生效。

![引擎多变硬截断实证](./audit_images/study_multipv_truncated.png)

---

## 四、P2 涨棋心智与信息一致性打磨（4 项）

---

### P2-1 · 跨页数字口径与按钮文案统一

- **问题现象**：
  - 首页 `清复习` 写 `待清 1 · 新 0`，紧下方 `FSRS 盲背` 写 `到期 1 · 新卡 0/15`（同一页里一会儿叫“待清”一会儿叫“到期”，且 `新卡 0/15` 在库里根本没新卡时容易误解成“今天还有 15 张新卡可以背”）；
  - 切到 `段位成长 → 总览` 看到 `到期卡片 4`，与首页 `到期 1` 看似打架（实际前者是全项、后者仅开局）；
  - 打谱页顶部的 `标已学` 略显生硬。
- **精确位置**：`OpeningsScreen.kt:238, 349`、`MasteryOverview.kt:142`、`CoursePanels.kt:108`
- **改法**：
  - 首页统一文案为 **「开局到期 X」**，新卡为 0 时显示 `今日新卡已清` 而不是令人疑惑的 `新卡 0/15`；
  - `MasteryOverview.kt:142` 的 `到期卡片` 改为 **「全项到期」**；
  - `CoursePanels.kt:108` 的 `标已学` 改为 **「标记已学」**。

---

### P2-2 · 「通用骨架」截断后多张卡片长得完全一样

- **问题现象**（见 `03_learn_skeleton.png`）：第 2 条与第 4 条都显示为 `中炮过河车互进七兵对屏风马平炮兑...`，下方着法预览也都是相同的 `炮二平五 马8进7 马二进三 车9平8 车一平二 卒7进1 …`，用户完全分不清这两条骨架有什么区别。
- **精确位置**：`app/src/main/kotlin/com/yijie/xiangqi/ui/screens/openings/SkeletonSprintPane.kt:226-232`
- **改法**：标题改为 `maxLines = 2`（避免最后 4 个决定变例差异的关键字被省略号吃掉），同时为同体系下的多条骨架计算共同前缀长度 `commonPrefixLen`，着法预览优先从**分叉那一步**开始展示（例如 `… 第7回合 士4进5 兵七进一` vs `… 第7回合 象3进5 炮八平九`）。

---

### P2-3 · 战术题重复标签 & 名家经典飞刀「业5遭遇 —」观感优化

- **问题现象**：
  - `14_spar_puzzle.png` 题目信息栏同时出现 `杀法 · 1200` 和 `杀法` 两个重复标签（`PuzzlePane.kt:115-117`）；
  - `07_trap_lab.png` 名家经典陷阱没有业余对局统计，列表里显示 `业5遭遇 —` 像接口漏数（`TrapLibrary.kt:166`）。
- **改法**：
  - `PuzzlePane.kt:117` 过滤掉与主分类同名的主题标签：`pm.puzzleThemes.filter { it.label != kindLabel(p.kind) }.take(2)`；
  - `TrapLibrary.kt:166` 对 `t.isClassic && t.frequency(vm.rank) <= 0.0` 显示 `"名家经典"` 而非 `"${vm.rank.label}遭遇 —"`。

---

### P2-4 · 大漏防漏拦截时 WDL 胜率条同步 + 对局态防漏标识 + 盲背页展示今日配额

- **问题现象**：
  - `15_spar_blunder_guard.png` 中拦截框明确写着「约亏 4.9 分」，但右侧 `WdlBar` 仍停留在上一手的 `红 52% / 黑 48%`，视觉上略有割裂；
  - 正常对局时界面没有任何标志告诉用户「防漏自查已开启」；
  - `04_fsrs_drill.png` 盲背答题态下方留白较大，看不到今日新卡配额进展。
- **精确位置**：`SparringModel.kt:299`、`SparringPane.kt:239`、`DrillPane.kt:555`
- **改法**：
  - `SparringModel.submitUserMove` 触发 `blunderAlert` 时同步把 `afterRes` 写入临时 `eval`（撤回重想时恢复原 `eval`），让右侧胜率条直观“掉崖”，视觉冲击力翻倍；
  - 在 `SparPlayView` 状态条旁（非考核且开启防漏时）显示极简胶囊 `防漏开`；
  - 在 `DrillPane` 的 `ANSWER` 态 `NoteBlock` 中展示 `今日新卡 ${learnedNew}/${dailyLimit}`，呼应首页限流体系。

---

## 五、可直接执行的 3 批修复排期与真机验收清单

建议按以下 3 批提交（总改动量小、零数据库结构破坏、全部集中在 UI 层与少量偏好字段）：

| 批次 | 包含条目 | 涉及文件 | 预估耗时 |
| :---: | :--- | :--- | :---: |
| **第 1 批（P0 止血）** | P0-1 ~ P0-6 | `RepertoirePane.kt`, `DrillPane.kt`, `TrapDetail.kt`, `PuzzlePane.kt`, `StudyScreen.kt`, `OpeningsScreen.kt`, `Settings.kt`, `StudyViewModel.kt` | ~1.5 小时 |
| **第 2 批（P1 顺滑）** | P1-1 ~ P1-5 | `SparringPane.kt`, `MasterySettings.kt`, `CourseOpeningsPane.kt`, `RepertoirePane.kt`, `StudyPanels.kt`, `Miners.kt`, `TrapUi.kt` | ~1.5 小时 |
| **第 3 批（P2 打磨）** | P2-1 ~ P2-4 | `OpeningsScreen.kt`, `MasteryOverview.kt`, `CoursePanels.kt`, `SkeletonSprintPane.kt`, `PuzzlePane.kt`, `TrapLibrary.kt`, `SparringModel.kt`, `DrillPane.kt` | ~1 小时 |

### 真机回归验收 Checklist（改完后在 NX809J 逐项打勾）

- [ ] 核桃木 / 玉夜 / 宣纸三套主题下，`我的武器库`「后手 · 执黑」与 `FSRS 盲背` 执黑标签清晰可读
- [ ] 打开任意飞刀详情页，首屏同时完整可见棋盘、招法条、播放键与 `StepCaption` 关键局面说明，且标题无 `15`/`14` 数字前缀
- [ ] `战术专题` 点「答案」后，棋盘第 1 排至第 10 排 100% 完整在屏幕内，无重复「下一题」按钮，且无重复 `杀法` 标签
- [ ] `高速打谱` 收起视频后的棋盘宽度严格大于展开视频态，无被腰斩胶囊；复盘页点「跳到第 N 步 / 胜负手」自动滚回顶部棋盘；引擎多变无硬截断；复盘黑方显示棋手名
- [ ] `实战陪练` 默认初始局面设定页一屏直出段位、风格、4 项完整棋钟与防漏自查开关；触发大漏拦截时右侧 WDL 胜率条同步下跌
- [ ] `段位成长 → 设置` 的 `实战棋钟` 4 项与 6 个子标签均无文字硬截断，`关于` 可直接看见并点击
- [ ] `学谱与速背` 深度筛选为 `≤15步 / 全部 / ≥16步`，批量收录 ≥20 条弹二次确认，1 步演示卡不充当主默写入口
- [ ] `我的武器库` 已移除双底栏，「导入谱」位于顶部抬头右侧且可用
- [ ] 修改系统日期到次日后，首页「今日 20 分钟练棋」第 2 步「学新课」准确重置为未完成
