# Cycle 4A 高放权 AI 开发任务书（已签发 · `DEC-014`）

> 决策依据：`DEC-014`（创始人已正式拍板 **`1A + 2A` + 课程一律完全体、不按入门/变数筛选、不划分等级**）
> 规格依据：`docs/governance/proposals/cycle4a_course_hub_ia_spec.md`（`SPEC-CYCLE4A-COURSE-HUB`）

```markdown
## 1. 我们要打赢什么（痛点 & 理想体感）
创始人实测 `v0.1.0-beta.2` 给出精准反馈（`FB-003`）并正式拍板 `DEC-014`：现在《黄丹青布局一点通》被拆藏在「开局→学谱与速背」（且默认 `入门 ≤15步` 悄悄藏掉了 355/655 变，连第 08/09 讲都被整讲藏没）和「打谱→底栏弹层」里，既不显眼、也无法一口气把一讲所有变招顺滑学透；且未来要接更多名师课程（如大境象棋）。

改完后，必须交付以下「直击人心」的体感：
1. **顶层清晰同级（已拍板 `1A + 2A`）**：底栏 5 个清爽 2 字一级 Tab——**`课程` ｜ `开局` ｜ `飞刀` ｜ `打谱` ｜ `实战`**，`[课程]` 居首席且为 **App 冷启动默认落点**，绝不被掩盖；原有完整 `段位成长 (MasteryScreen)` 升格为**各主 Tab 顶栏右上角常驻「段位·我的」印章**（显示段位如 `业5` + 错题红点，1 击全屏进入、左上角返回；全链路 `NavRequest.Mastery` 100% 兼容，且从 `MasteryScreen` 内触发 `nav.select`/`nav.open` 跳转其他业务页时自动收起浮层；子页面/棋盘打谱页顶栏保持清爽不塞该印章）。原首页「今日开战台 / 昨日复仇战 / 今日一刀」完整留在 `[开局]` 顶部，课程大厅底部仅在有未完复仇/今日一刀时露 1 行极轻捷径。
2. **多讲师同级课程大厅**：打开 `[课程]` 第一眼看到 **2 张视觉严格同级的主卡**——**黄丹青 · 《布局一点通》**（48 讲 · 8 卷 · 655 变例 · 11,178 步原声精讲，带总变招进度 + 「继续学习：第 XX 讲 · 变例 k/N →」1 击直达）与 **大境象棋**（同级卡片骨架 + 雅致「筹备中 · 即将上线」徽标，点击弹出清爽上线预告 Sheet，零报错零廉价感）；底层抽象 `CourseSeries` 注册模型，未来接新讲师零 UI 重构。
3. **【硬铁律 · 课程一律完全体、不划分等级】+ 单讲全变招零摩擦连刷闭环**：
   - **创始人硬指令：「不要因为入门就筛选变数少的课课程，都要完全体，没必要划分等级」**——**彻底废除并删除** `CourseDepthFilter`（`入门 ≤15步` / `深水 ≥16步`）及任何按段位/步数/变招数对课程或变招的过滤、隐藏、分层或等级划分！每一门课、每一讲（48 讲）、每一条变招（655 变）均 100% 原貌完全体直出，不设任何“入门/进阶/深水”等级门槛；
   - 点进黄丹青 → **48 讲全量目录**（每讲直接显示讲次、标题、所属分卷、`已学 k/N 变` 进度 + 8 卷快跳 + 轻搜 + 紧凑视频管理入口）→ 点任意讲进 **「单讲全变招通关工作台」**（全量一览该讲所有变招序号、变例名、性质 `✅/⚔️/⚖️/🧭/⚠️/❌`、步数、已学态 + **「一键连学本讲全部变招 / 续学下一未学变招」**，并妥善承接 C02 0 变例纯原理讲）→ 进入 **课程学习棋盘**（100% 复用 Cycle 3C 首屏零滚屏原声精讲、`CourseForkBar`、`CourseBranchTreeSheet`、课程/引擎互斥箭头、猜招、本地视频与默写），新增 **变招级已学持久化**，翻到末步自动标 `✓` 并弹出醒目 **「下一变招 (k+1/N) →」** 一键连学；全讲 N/N 学完自动点亮整讲 `watchedLessons` 并祝贺切下一讲！
4. **旧入口去重 + 顺手清 3 处 Cycle 3C P3**：
   - 去重：`[开局]` 的「学谱与速背」移除重复《布局一点通》平铺长列表与 `CourseDepthFilter`，聚焦通用骨架速背；`[打谱]` 的 `StudyLibrarySheet` 移除「视频课程」Tab（左键改名「棋库」：我的棋谱/名局库/全能导入），冷启不再偷偷加载课程；全 App 课程跳转统一走 `NavRequest.Course(...)` 直达 `[课程]`（并防御性兼容旧 `NavRequest.Study(lessonId)`）；
   - 3 处 P3：① `3C-P3-1` 猜招顶栏 `第C08讲` → `第08讲`（用 `lesson.number`）；② `3C-P3-2` 猜招揭晓态 `大师走此着原因` 第 2 行首屏完整不压底边；③ `3C-P3-3` 导读态红方着法标题暗底改为 `redSideAccent()` 高对比。

## 2. 参考线索（起点地图，不限范围）
- 导航与外壳：`AppNavigator.kt`、`YiJieAppShell.kt`、`MainActivity.kt`（注意 `rememberSaveableNavigator` 改按 `tab.name` 防枚举变动越界）、`Common.kt`（`ScreenHeader`）、`YiJieIcons.kt`（新增 `Courses` 线性图标）。
- 现有课程与打谱资产（强烈建议抽共用组件，勿复制两套）：`StudyScreen.kt`（L325 为 `3C-P3-1`，L381 为猜招棋盘高度）、`StudyViewModel.kt`、`CoursePanels.kt`、`CourseBranchTree.kt`、`StudyPanels.kt`（L993+ `GuessPanel` 为 `3C-P3-2`）、`StudyLibrarySheet.kt`。
- 开局去重与 P3：`OpeningsScreen.kt`、`CourseOpeningsPane.kt`（L52-55 & L248-277 为待彻底删除的 `CourseDepthFilter` 藏招源头）、`SkeletonSprintPane.kt`（L675 为 `3C-P3-3`）、`OpeningTreePane.kt`、`RepertoirePane.kt`、`BoardEditorScreen.kt`。
- 数据与零迁移持久化：`KnowledgeBase.kt`（`courseLessons(course: String?)` 已天然按课程隔离）、`KnowledgeModels.kt`、`SettingsRepository.kt`（新增 `learnedCourseVars: Set<String>` 与 `lastCourseVarId: String?`）、`BackupRepository.kt`（同步 `SettingsDto`，保持 v1 兼容）。
- 完整规格与细节边界见 `docs/governance/proposals/cycle4a_course_hub_ia_spec.md`。

## 3. 充分放权与高标准期待
- 你拥有完整的架构拆分、组件复用与交互打磨权：鼓励把 Cycle 3C 已打磨到位的课程棋盘能力 cleanly 抽出来供 `[课程]` Tab 复用，保持 `[打谱]` Tab 纯粹轻快，避免代码克隆双维护。
- 在顶栏「段位·我的」印章、两张名师卡的新中式高级质感（胡桃木 / 宣纸古韵 / 墨玉夜三主题均出彩）、单讲全变招工作台与末步「下一变招 →」心流上，只要你能做出比规格更顺手、更惊艳的体感，直接按最优解实现！

## 4. 仅有的硬底线 & 验证方式
- **硬底线**：
  1. 严守 `UserDatabase version = 1` 与 `xiangqi_knowledge.db` `schema_version = 1` 零破坏迁移，SAF v1 旧备份恢复零兼容问题；不碰 `docs/governance/`，仅定向提交业务与测试代码；
  2. **完全体硬底线**：代码中严禁保留或新增任何「入门/深水/步数上限/段位分级」课程过滤逻辑，确保全部 48 讲、655 变例 100% 完整可见；
  3. 现有所有跨页跳转（`NavRequest.Mastery` / `Study` / `Opening` / `Spar` / `Trap` + 新 `Course`）与猜招/默写 100% 零剧透红线绝不退化；
  4. 严守 `DEC-013`：所有 `adb` / 外设命令必须加显式硬超时（如 `timeout 60`），红魔真机装包优先用 `timeout 60 adb push` + `timeout 60 adb shell pm install -r` 非流式部署，绝不裸跑无限期 `adb install`；严守 `DEC-011` 不向桌面拷包。
- **版本与正式签名构建**：
  - 将 `app/build.gradle.kts` 更新为 `versionCode = 3`、`versionName = "0.1.0-beta.3"`；
  - 执行 `./tools/dev/gw.sh test :app:assembleDebug :app:assembleRelease` 全部 PASS，并用 `apksigner verify --min-sdk-version 21 --verbose --print-certs app/build/outputs/apk/release/app-release.apk` 确认 V1 + V2 + V3 正式签名全 `true`（以便用户角度终审通过后立即可发 `v0.1.0-beta.3` 正式签名包！）。
- **JVM 单测断言（`./tools/dev/gw.sh test` 全绿）**：
  - `CourseSeriesCatalog` 含黄丹青（`AVAILABLE` · 48 讲/655 变）与大境象棋（`COMING_SOON`）2 项同级配置，且零步数/等级过滤（任意段位下均为全量 48 讲 / 655 变）；
  - 变招完成态写入、末步切下变计算、全讲 N/N 变招达成自动标记 `watchedLessons` 逻辑单测通过；
  - `SettingsRepository` 与 `BackupRepository` 新字段读写及不含新字段的旧 v1 JSON 恢复无损；
  - `AppNavigator` 的 `NavRequest.Course`、`NavRequest.Mastery`（含 Overlay 内跳业务 Tab 自动收起）与状态恢复测试通过；`3C-P3-1` 猜招标题不含 `第C` 前缀。
- **红魔真机自验（正式 Release APK 安装实测 0 Crash / 0 ANR）**：
  - 注意红魔当前已装 `v0.1.0-beta.2` 正式签名包（同一证书、`versionCode = 2`），直接用非流式 `timeout 60 adb push app/build/outputs/apk/release/app-release.apk /data/local/tmp/yijie4a.apk && timeout 60 adb shell pm install -r /data/local/tmp/yijie4a.apk` **实测正式证书同签原地覆盖升级 `versionCode 2 → 3` 成功**！
  1. 冷启默认落 `[课程]`，5 Tab（`课程/开局/飞刀/打谱/实战`）清晰无折行，点顶栏右上角段位印章进出完整 `MasteryScreen` 正常；
  2. 课程大厅两张卡视觉严格同级，点「大境象棋」弹清爽预告 Sheet 无报错；
  3. 进黄丹青 48 讲目录零等级/步数过滤（C08 显全 12 变、C09 显全 14 变），点 C08 进工作台点「一键连学」→ 走到变例 1 末步自动标 `✓` 并点「下一变招 (2/12) →」顺滑切入，退回可见 `已学 1/12 变` 且强杀重启后进度保留；C02 原理讲正常展示；
  4. 核验 `[开局]`/`[打谱]` 去重与跨页补课跳转直达 `[课程]`，实拍闭环 3 处 Cycle 3C P3，胡桃木 × 宣纸 × Pro 模式全绿，收尾复位经典胡桃木标准态后定向提交代码并确保 `git status` 完全干净。
```
