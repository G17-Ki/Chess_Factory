# Cycle 4A 产品与交互规格书：独立 `[课程]` 一级 Tab、多讲师课程大厅与单讲全变招快学重构

> 编号：`SPEC-CYCLE4A-COURSE-HUB` · 承接反馈：创始人实测 `v0.1.0-beta.2`（`FB-003`）· 代码基线：`6b48186`
> 关联决策：`DEC-001` / `DEC-002` / `DEC-011` / `DEC-012` / `DEC-013` / **`DEC-014`（创始人已拍板 `1A + 2A` + 课程完全体不划分等级铁律）** · 严格守线：`UserDatabase v1`、`schema_version = 1`

---

## 0. 问题根因实证（为什么 `v0.1.0-beta.2` 让创始人觉得「课程不直给、全变招难快学」）

实查 `6b48186` 代码与资产库 `core-data/src/main/assets/xiangqi_knowledge.db`，发现 3 个结构性硬伤：

1. **无一级 `[课程]` 入口且三处割裂**：底栏 5 Tab（`开局背谱 / 飞刀实验室 / 高速打谱 / 进阶实战 / 段位成长`）完全没有「课程」字样；《布局一点通》散落在 Tab 1 二级卡（`CourseOpeningsPane`）、Tab 3 弹层第 0 Tab（`StudyLibrarySheet`）与首页迷你进度条 3 处，心智严重稀释。
2. **默认过滤偷偷藏掉过半课程变招**：`CourseOpeningsPane.kt:238-241` 对默认段位 `<= 业6` 锁死 `CourseDepthFilter.INTRO("入门 ≤15步")`。实查库内 **655 变例中有 355 变（54.2%）超过 15 步**——连最核心的 **第 08 讲（12 变全为 18–31 步）与第 09 讲（14 变全为 21–36 步）都被整讲隐藏**！
3. **缺少「单讲全变招通关工作台」与连学闭环**：`StudyLibrarySheet` 点开第 08 讲直接落入第 1 变，没有全变招清单与进度总览；`Settings` 仅有整讲级 `watchedLessons`，**无变招级已学态**；翻至单变末步时 `CourseForkBar` 仅冷冰冰提示「本变已至末步」，没有「一键学下一变招 (k+1/N) →」顺滑连刷。

**外部参照**：吸收 **Chessable**「课程大厅 → 章节清单 → 全变例进度勾选与连刷」与 **Duolingo / Chess.com**「底部 5 大核心主业 + 顶栏右上角常驻段位档案」范式，结合《弈阶》已有的 48 讲原声逐着精讲与三层分叉树实现降维重构。

---

## 1. 顶层导航重组与待创始人拍板选择题（≤ 2 题 · 10 秒拍板）

核心铁律：落实创始人原话——**`[课程]` 与 `[开局]`、`[飞刀]`、`[打谱]`、`[实战]` 严格同级组织，绝不掩盖课程的明显性。**

### 1.1 原 `段位成长 (MasteryScreen)` 安置对比（360dp 实测与路由兼容性）

| 维度 | **方案 1A（PM 强烈推荐）：底栏 5 Tab + 顶栏常驻「段位·我的」印章** | **方案 1B（备选）：底栏 6 Tab 2 字精炼名** |
| :--- | :--- | :--- |
| **底部导航栏** | **`课程` ｜ `开局` ｜ `飞刀` ｜ `打谱` ｜ `实战`**（2 字精炼，`[课程]` 居首席） | `课程` ｜ `开局` ｜ `飞刀` ｜ `打谱` ｜ `实战` ｜ `成长` |
| **360dp 屏宽实测** | 每 Tab **72dp**，完全符合 Material 3 3–5 项人机规范，图标与文字舒展零误触 | 每 Tab 仅 **60dp**，超出 M3 5 项上限，小屏较挤且 `[课程]` 视觉权重被稀释至 1/6 |
| **`MasteryScreen` 安置** | 全局顶栏右上角常驻朱砂/翡翠段位小印（如 `业5` + 错题红点），1 击全屏进入完整 `MasteryScreen`（左上角 `‹ 返回` + 系统返回键），**零功能删减** | 保留底栏最右第 6 Tab 直达 |
| **路由兼容性** | `AppTab` 改 5 业务 Tab；`AppNavigator` 增加 `masteryOverlay` 态，**100% 兼容现有 2 处 `NavRequest.Mastery`**（`SparringPane.kt:593`、`DrillPane.kt:360`），且在 `MasteryOverlay` 内触发任意非 Mastery 的 `nav.select` / `nav.open`（如 `MasteryOverview.kt:258-260`）时**自动关闭浮层并落至目标 Tab**；`MainActivity.kt:131` 改按 `tab.name` 持久化防越界 | `AppTab` 增至 6 项，路由改动略少 |
| **日更留存钩子归位** | 原首页「今日开战台（昨日复仇战 + 今日一刀 + 护连胜）」完整留在 `[开局]` 顶部；若冷启落 `[课程]`，大厅底部仅放 1 行克制捷径胶囊（有未完复仇/今日一刀时轻提示直达，不抢课程卡 C 位） | 同左 |

### 1.2 待创始人 10 秒拍板清单

| 决策号 | 问题 | 选项 A（PM 推荐） | 选项 B |
| :---: | :--- | :--- | :--- |
| **Q1** | **顶层导航与「段位成长」安置** | **5 Tab 底部栏（`课程/开局/飞刀/打谱/实战`）+ 全局顶栏右上角常驻「段位·我的」段位印章**（更舒展、课程最醒目） | **6 Tab 底部栏（`课程/开局/飞刀/打谱/实战/成长`）**（底栏直达成长，稍紧凑） |
| **Q2** | **App 冷启动默认落点 Tab** | **默认落在 `[课程]` Tab（名师课程大厅）**（打开第一眼直达黄丹青与大境象棋，贯彻课程第一显性） | **默认仍落在 `[开局]` Tab（今日开战台）**（保留 10 秒复仇/破今日一刀第一钩子，`[课程]` 底栏第 1 位一键切入） |

---

## 2. 多讲师 / 多课程大厅架构（同级占位 + 零重构扩展）

### 2.1 数据层抽象：`CourseSeries` + `CourseSeriesCatalog`（零 DB 迁移）

`course_lessons` 表已天然包含 `course TEXT NOT NULL` 列，且 `KnowledgeBase.courseLessons(course: String? = null)` 已支持按课程名过滤。在 `core-data` 新增轻量元数据注册层（不改 `xiangqi_knowledge.db` schema）：

- `enum class CourseSeriesStatus { AVAILABLE, COMING_SOON }`
- `data class CourseSeries(id, lecturer, title, subtitle, dbCourseKey: String?, status, badgeText, highlights: List<String>, previewNote: String, sortOrder: Int)`
- `CourseSeriesCatalog.all` 预置 2 个严格同级系列：
  1. **`hdq_buju`（已上架 `AVAILABLE`）**：讲师 `黄丹青` · 课程《布局一点通》· `dbCourseKey = "布局一点通"` · 运行时聚合真实资产 **48 讲 · 8 卷 · 655 变例 · 11,178 步原声精讲**；
  2. **`dajing_xiangqi`（同级占位 `COMING_SOON`）**：讲师 `大境象棋` · 课程《大境象棋体系课》· `dbCourseKey = null` · 徽标 `筹备中 · 即将上线` · 定位「系统实战布局 · 中局杀法 · 残局功底」。
- **零重构扩展承诺**：未来接入大境象棋或第 3 位名师时，仅需将课程数据灌入 `course_lessons`/`course_vars`（`course = "大境象棋"`）并在 `CourseSeriesCatalog` 翻为 `AVAILABLE`，大厅/目录/单讲工作台/棋盘 **0 行 UI 重构**。

### 2.2 `[课程]` Tab 顶层：名师课程大厅（`CourseHubPane`）

- 顶栏 `ScreenHeader("课程", "名师体系 · 逐着原声 · 全变招通关")` + 右侧 `ProModePill` +「段位·我的」印章（1A）；
- 列表展示 **2 张视觉权重、卡型、层级完全对等的名师主卡**：
  - **黄丹青 · 《布局一点通》主卡**：讲师标 + 书名 + `已上架 · 48 讲` 徽标 + 资产数（`48 讲 · 8 卷 · 655 变例 · 11,178 步` + 若已关联视频则示 `视频 48/48`）+ 变招级总进度条（`已学 X/655 变 · 已通关 Y/48 讲`）+ 双 CTA：**主按钮「继续学习：第 XX 讲 · 变例 k/N →」**（首次无学习记录时动态展示「进入 48 讲目录」或「从首讲开始」，绝不写死“第 01 讲”，因库内首讲编号为 `C02`）、**次按钮「全部 48 讲目录」**（点卡片空白区同样进 48 讲目录）；
  - **大境象棋主卡**：与黄丹青完全同级的排版骨架与留白，配雅致松墨/鎏金 `筹备中 · 即将上线` 徽标、定位简介与 3 个亮点胶囊、底部 **「查看课程预告 ›」**；点击弹出清爽 `ModalBottomSheet` 展示课程上线规划与未来能力预告（零报错、零死链、零廉价灰色占位感）。

---

## 3. 「快速开展每一讲的所有变招学习」零摩擦闭环（4 层清晰钻取）

```
[课程大厅 CourseHub] ──▶ [48 讲目录 CourseCatalog] ──▶ [单讲全变招工作台 LessonDetail] ──▶ [课程学习棋盘 CourseStudy]
       (1 击续学可直达棋盘)           (0 过滤藏招)               (一览全部 N 变 + 一键连学)       (末步自动标记 + 下一变招 →)
```

### 3.1 Level 2 · 48 讲目录页（`CourseCatalogPane`）

- **彻底废除默认 `入门 ≤15步` 过滤藏招**：全套 48 讲、655 变例 100% 默认可见，不再按步数隐藏深水变化；
- 顶部轻工具栏：单行搜索（按讲次 `08`/标题/分卷秒筛）+ 8 大分卷横向快跳胶囊（`全部(48)` / `布局原理(6)` / `中炮对屏风马(7)` / `中炮对顺炮(8)` / `中炮对反宫马(3)` / `列炮单提马(10)` / `过宫炮仕角炮(4)` / `仙人指路(6)` / `飞相起马(4)`）+ 紧凑本地视频管理胶囊（`视频 48/48` 或 `关联视频`，消灭旧版超大文字说明头）；
- 每讲列表行：讲次印章（全通变翡翠 `✓`）+ 讲名 + 所属分卷 + **变招级进度（如 `已学 3/12 变` + 细进度条；C02 原理讲示 `原理课 · 布局三大原则`）**，点行直入单讲全变招工作台。

### 3.2 Level 3 · 单讲全变招通关工作台（`CourseLessonDetailPane`）

- **顶部通关总览卡**：`第 08 讲 · 急进中兵定势剖析` + 讲义核心提要（可展开看全文）+ 进度条 `已学 k/12 变` + 视频快捷胶囊 + **醒目主 CTA**：
  - 未通关：**「一键连学本讲全部变招（从第 1 变开始）」** / **「续学下一未学变招（第 k/12 变）→」**；
  - 已全通：**「🎉 全讲已通关 · 重新连刷」**；
  - 副操作：`全讲收录盲背`（保留 `>=20` 变确认弹框防新卡爆仓）。
- **本讲全部变招清单（100% 全量展示）**：每行展示序号与状态标（未学 / 已学 `✓` / `上次` 高亮）、变例名、性质彩色徽标（`✅正着 / ⚔️激斗 / ⚖️均势 / 🧭棋理 / ⚠️陷阱 / ❌反例`）、全线步数、分叉起点、视频时间戳与 1 行干净要旨（`VariationNature.gistText`）；**点任意一行即刻进棋盘**。
- **`C02` 纯原理讲（0 变例）专门承接**：直接清晰排版「布局三大原则」精讲全文（零裸 Markdown/管道表）+ 视频播放入口 + 底部「标记本讲已学」与「进入第 03 讲 →」。

### 3.3 Level 4 · 课程学习棋盘 + 变招级持久化与“连刷”闭环

- **零重复造轮子（100% 承接 Cycle 3C 资产）**：复用/抽取现有经过 9/9 真机终审的课程学习棋盘组件（`CourseBar` / `MoveListStrip` 分叉角标 / `CourseForkBar` / `CourseBranchTreeSheet` / 课程↔引擎互斥箭头 / `CurrentMovePanel` 首屏零滚屏原声精讲 / 关联本地视频 / 猜招 / 快捷「本变默写」）；建议将「本变默写」直接在 `[课程]` 内承接（复用 `SprintSession`，默写通关同步写入 `learnedCourseVars`），不跳离 `[课程]` Tab；左上角 `‹ 返回` 回到本讲全变招工作台，切到其他 Tab 再切回完整保留当前讲/变招状态。
- **变招级已学状态持久化（严守 `UserDatabase version = 1` 零迁移）**：
  - 在 `SettingsRepository.kt` 的 `Settings` 新增 `learnedCourseVars: Set<String> = emptySet()` 与 `lastCourseVarId: String? = null`（DataStore `stringSetPreferencesKey` / `stringPreferencesKey`，全库 655 项 < 10 KB）；
  - 同步补充至 `BackupRepository.kt` 的 `SettingsDto`（默认值空集/null，100% 向后兼容旧 v1 SAF 备份）。
- **末步顺滑连学机制**：
  - 翻至当前变例最后一步（`ply == record.size && record.size > 0 && !branched && !guessOn`）或主动点「本变已学」时，**自动写入 `learnedCourseVars`** 并刷新 `lastLessonId` / `lastCourseVarId`；
  - 当本讲 `N/N` 全部变招均在 `learnedCourseVars` 时，**自动将该讲记入 `watchedLessons` 与 `lastLessonWatchedDay`**（自动点亮每日学习进度）；
  - 末步状态下，在 `CourseForkBar` / 精讲卡底部亮出醒目连学条：
    - 仍有未学/下一变招 → **「✓ 本变已学 · 下一变招 (k+1/N)：[短标题] →」**（一键原地切入下一变并重置步数，保留 `↩` 回退与「本变默写」轻按钮）；
    - 本讲全部变招通关 → **「🎉 第 XX 讲全部 N 变已通关！→ 下一讲：第 XX+1 讲」**。

---

## 4. 旧入口去重消歧 + Cycle 3C 3 处 P3 收口 + 验收门禁

### 4.1 跨 Tab 清晰分工与路由统一（消灭三处割裂）

- 新增统一路由 `NavRequest.Course(seriesId = "hdq_buju", lessonId = null, variationId = null, openLessonDetail = false, autoSeek = false)`，发往 `AppTab.COURSES`；同时在 `AppNavigator.open` 中对遗留 `NavRequest.Study(lessonId != null)` 做防御性自动转发至 `NavRequest.Course`，确保全 App 0 断链；
- **`[开局]` Tab 去重**：彻底移除 `CourseOpeningsPane.kt` 内重复且会过滤藏招的《布局一点通》655 行平铺列表；「学谱与速背」精简更名为「骨架速背」（聚焦 7 大体系通用骨架导读+默写）；`DailyDuelCard` 课程格、`OpeningTreePane.kt:409`、`RepertoirePane.kt:282/303`、`BoardEditorScreen.kt:364` 及体系行课程角标统一路由至 `NavRequest.Course(...)`；
- **`[打谱]` Tab 去重**：`StudyLibrarySheet.kt` 移除第 0 Tab「视频课程」，精简为 **「我的棋谱 / 名局库 / 全能导入」**（底栏左键名由 `课程` 改为 `棋库`）；`StudyViewModel.ensureInitialGame()` 不再冷启默认打开黄丹青课程（改为打开最近一盘用户对局，无则空白自由打谱盘）；`StudyPanels.kt` 的 `CourseOffBookCard` 点击「看第 X 讲 / 去学这条变招」直接路由至 `NavRequest.Course(...)`。

### 4.2 顺手收口 Cycle 3C 遗留 3 处 P3（均 ≤ 5 行改动）

1. **`3C-P3-1`**：`StudyScreen.kt:325`（及课程棋盘猜招抬头）`lesson.id.removePrefix("HDQ-C")` → `lesson.number`（修复 `第C08讲` → `第08讲`）；
2. **`3C-P3-2`**：`StudyPanels.kt:993-1068` 收紧 `GuessPanel` 统计卡与间距 + `StudyScreen.kt:381` 微调猜招棋盘高度上限，确保猜招揭晓态 `大师走此着原因` 第 2 行首屏完整不压边；
3. **`3C-P3-3`**：`SkeletonSprintPane.kt:675` 红方着法大标题 `palette.redInk` → `redSideAccent()`，拉齐暗底（胡桃木/墨玉夜）对比度。

### 4.3 量化验收门禁（JVM 单测 + 红魔真机）

- **JVM 单测全绿**：`CourseSeriesCatalog` 校验（2 同级系列 + 真实 48 讲/655 变聚合）、变招级完成态与整讲自动通关逻辑、`SettingsRepository` & `BackupRepository` 新字段读写及旧 v1 备份零破坏兼容、`AppNavigator` 新 `NavRequest.Course` + `NavRequest.Mastery` 零断链回归、`3C-P3-1` 标题格式化断言；
- **红魔真机 0 Crash / 0 ANR 验收**：① 顶层 5 Tab（或拍板方案）360dp/标准屏无折行拥挤、顶栏「段位·我的」进出完整 `MasteryScreen` 正常；② `[课程]` 大厅双卡严格同级、点「大境象棋」出清爽预告弹层无报错；③ 进黄丹青 48 讲目录零 `入门 ≤15步` 藏招（C08 显全 12 变、C09 显全 14 变）；④ 进 C08 单讲工作台点「一键连学」→ 走完变例 1 自动标 `✓` 并点「下一变招 (2/12) →」无缝切变，退回工作台可见 `已学 1/12 变` 且冷重启持久化不丢；⑤ C02 原理讲干净展示；⑥ `[打谱]`/`[开局]` 无旧课程重复 Tab，跨页脱谱补课跳转直达 `[课程]`；⑦ 3 处 Cycle 3C P3 实拍全部闭环 + 胡桃木/宣纸双主题与 Pro 模式无瑕疵。
