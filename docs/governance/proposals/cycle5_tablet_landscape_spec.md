# Cycle 5 产品与自适应架构规格：平板、手机横屏与折叠屏全形态适配（`SPEC-CYCLE5-ADAPTIVE`）

> 代码基线：`9eea046` / 治理基线：`0f7bd61`（`v0.1.0-beta.5`）｜决策依据：`DEC-017`（`FB-007` + `4C-P3-1..3`）
> 目标版本：`versionCode = 6` / `versionName = "0.1.0-beta.6"`｜数据红线：`UserDatabase version = 1` & `schema_version = 1` 零迁移

---

## 1. 方向解锁、无损保活与安全区契约
1. **解除竖屏硬锁（跟随系统自动旋转）**：
   - `app/src/main/AndroidManifest.xml` 中 `MainActivity` 将 `android:screenOrientation="portrait"` 改为 **`android:screenOrientation="unspecified"`**；
   - 保留现有 `android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"`，确保旋转、分屏拖拽、折叠屏开合均**不销毁重建 Activity**——对局、全局默写（`LessonTreeQuizEngine`）、Pikafish 引擎搜索与视频进度 100% 零丢失。
2. **修复 `CourseVideo.kt` 全屏进出方向状态机（根治两处暗坑）**：
   - **暗坑 ①（重排闪退全屏）**：现网 `var fullscreen by remember` 驻留在 `CourseVideoPlayer` 内部；若在竖屏点全屏触发旋转，页面从竖排切为横屏双栏时会卸载旧 `CourseVideoPlayer` 槽位，导致 `DisposableEffect.onDispose` 立刻强切回竖屏并退出全屏！
     - **解法**：将 `var fullscreen by mutableStateOf(false)` 上提至 `CourseVideoController`（跨布局切换存活），并在 `CourseStudyPane` / `StudyScreen` 的**顶层稳定槽位**（布局分支之外）挂载全屏 `Dialog`。
   - **暗坑 ②（横屏退出错跳竖屏）**：仅当进入全屏前窗口并非横屏（`width <= height`）时才临时设置 `SCREEN_ORIENTATION_SENSOR_LANDSCAPE`；退出全屏时统一恢复 **`ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED`**（绝不强锁回 `PORTRAIT`），保证平板/手机横屏退出全屏留在横屏、竖屏锁旋转设备平稳回归竖屏。
3. **横屏刘海 / 挖孔 / 手势区安全区契约**：
   - 主壳与全部全屏浮层（`YiJieAppShell` 的 `MasteryScreen` 容器、`BoardEditorOverlay`、`BoardCropOverlay`、`OnboardingOverlay`）及全屏视频控制条，将现有仅处理上下的 `.statusBarsPadding().navigationBarsPadding()` 升级为含横向挖孔避让的 **`WindowInsets.safeDrawing`**（或显式补齐 `.displayCutoutPadding()`）；全屏视频 `Dialog` 开启 `LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`（API 28+）并对底部控制条加安全水平内边距。

---

## 2. 统一窗口自适应引擎（`LocalAdaptiveLayout`）
新增纯 Kotlin 计算模型 `AdaptiveLayoutSpec`（零 Android/Compose 依赖，供 JVM 单测覆盖）+ `LocalAdaptiveLayout` `CompositionLocal`，在 `YiJieAppShell` 根部通过 **`BoxWithConstraints` 实测可用窗口 `maxWidth`/`maxHeight`** 实时派生（严禁依赖 `Configuration.orientation`，天然兼容多窗分屏与折叠屏）。

### 五态矩阵与精确 `dp` 阈值
基于 `BoardGeometry.kt` 实测纵横比（显坐标 `9.24 / 11.08 ≈ 0.834`，隐坐标 `9.24 / 10.24 ≈ 0.902`；附加 `WdlBar` 侧栏宽 `26dp + 6dp = 32dp`）：

| 窗口形态 (`WindowFormFactor`) | 实测窗口判定（按序互斥，单位 `dp`） | 典型真机/分屏场景 | 导航壳 | 棋盘双栏 (`useTwoPaneBoard`) | 列表列数 / 居中上限 |
| --- | --- | --- | --- | --- | --- |
| **`COMPACT_LANDSCAPE`** | ① `h < 500 && w > h` | 手机横屏 `800×360` / 红魔 `915×411` / 矮分屏 `540×320` | 左侧超紧凑 Rail (`60dp`) | **`true`**（仅 `contentW >= 520`） | 2 列（宽 ≥560） / 全宽 |
| **`COMPACT_PORTRAIT`** | ② 其余 `w < 600` | 手机竖屏 `360×800` / 红魔 `411×915` / 窄分屏 `320×480` | 底部 5-Tab `NavigationBar` | **`false`（100% 零回归）** | 1 列 / 全宽 |
| **`TABLET_LANDSCAPE`** | ③ `w >= 840 && w >= h * 1.2f` | 11 寸平板横屏 `1280×800` / `1024×768` | 左侧标准 Rail (`76dp`) | **`true`** + **三区看课旗舰态 (`useThreeZoneCourse`)** | 主卡 2 列 / 密集目录 2–3 列 / `maxWidth 1080dp` |
| **`TABLET_PORTRAIT`** | ④ `h >= 900 && h >= w * 1.2f` | 11 寸平板竖屏 `800×1280` / `768×1024` | 左侧标准 Rail (`72dp`) | `false`（上方巨幅大盘 `~560×670dp` + 下方宽裕精讲） | 2 列 / `maxWidth 840dp` |
| **`MEDIUM_SQUARE`** | ⑤ 其余 `w >= 600 && h >= 500` | 折叠屏展开 `720×840` / `840×720` / 近似方分屏 | 左侧标准 Rail (`72dp`) | **按几何判定**：仅 `w > h && contentW >= 620` 为 `true`；竖向近似方屏如 `720×840` 用居中大单栏防挤废 | 2 列 / `maxWidth 840dp` |

- **双栏几何守门公式**（绝不挤废棋盘或右栏）：`contentW = w - railW`；在 `useTwoPaneBoard == true` 时，左栏棋盘总宽取 `min(contentW * leftShare, (contentH - 12dp) * aspect + sidebarW + 12dp)`（`leftShare`：平板 `0.56f`、折叠方屏横态 `0.52f`、手机横屏 `0.49f`），硬保右栏最小宽 `>= 280dp`（手机横屏）/ `>= 320dp`（折叠横态）/ `>= 380dp`（平板横屏）。由此 `800×360dp` 左盘实得 `~270×324dp`、右栏 `~426dp`；`1280×800dp` 左盘实得 `~630×755dp`、右栏 `~530dp`；`720×840dp` 竖向方屏自动走单栏居中，棋盘直达 `~450×540dp` 不留大片纵向空白！

---

## 3. 自适应应用壳（`YiJieAppShell`）与极矮高 360dp 像素预算
1. **双态导航切换**：
   - `COMPACT_PORTRAIT`：100% 维持现网底部 5-Tab `NavigationBar` 与各主 Tab 顶栏右上角 `MasteryProfileChip()`；
   - 其余 4 形态（`useNavigationRail == true`）：切换为 `Row { AppNavigationRail(...); Box(Modifier.weight(1f)) { AnimatedContent(...) } }`，把 100% 垂直高度让渡给棋盘；同时 **`MasteryProfileChip()` 感知 `useNavigationRail == true` 自动隐身**，杜绝顶栏与侧轨出现双「段位·我的」重复入口。
2. **极矮高手机横屏（`360–411dp`）`NavigationRail` 精确像素预算（0 溢出 / 0 截断）**：
   - **超紧凑轨（`h < 500dp`，宽 `60dp`）**：扣去横向状态栏后可用高 `320–376dp`。自绘紧凑竖轨（外层挂 `verticalScroll` 兜底极端 `<320dp` 分屏）：顶部「段位」朱砂小方印 + 未清错题红点（`36dp` 高，无额外换行文字）+ `1dp` 分隔线（占 `4dp`）+ 5 个一级 Tab（每项严格 **`48dp` 高**：`20dp` 图标 + `10sp` 2 字标签 + 1dp 间距，满足 48dp 无障碍触控）+ 上下 `8dp` 留白 = **总高 `288dp`**，在 `360dp` 屏仍富余 `32dp`、在红魔 `411dp` 屏富余 `83dp`，绝不溢出截断；
   - **标准轨（`h >= 500dp`，宽 `72–76dp`）**：顶部 `44dp` 段位方印 +「我的」字标 + 5 项标准 `56dp` Tab（总高 `~356dp`）。
3. **悬浮条与全屏浮层避让**：
   - 剪贴板悬浮条在 Rail 态移入右侧主内容容器内、水平居中且 `widthIn(max = 560.dp)`；底停时 `bottom = 12.dp`（无底部 `NavigationBar` 占用），顶停时贴顶避让 `ToolBar`；
   - `MasteryScreen` / `BoardEditorOverlay` / `BoardCropOverlay` / `OnboardingOverlay` 全屏覆盖（不露侧轨）并统一挂载 `WindowInsets.safeDrawing`。

---

## 4. 全部 14 处棋盘工作台统一双栏 & 平板课程三区旗舰布局

### 4.1 共享脚手架（`AdaptiveBoardScaffold` · 扩展 `BoardLayout.kt`）
- **竖屏/单栏态**：原样保持现网垂直排布，确保手机竖屏零像素回归；
- **双栏态（`useTwoPaneBoard == true`）**：`Row` 左半放**全高居中 `BoardWithSidebar`**（与 `WdlBar` 等高绑定），右半放 `Column { compactHeader; body(Modifier.weight(1f)); compactToolBar }`——将抬头移入右栏顶部，彻底释放左半 100% 纵高给象棋 9:10 大棋盘；在 `isShortHeight`（`<500dp`）下自动启用紧凑版 `ScreenHeader`（高 `~38dp`、单行）与紧凑 `ToolBar`（`ToolButton` 最小宽 `48dp`、图标 `20dp`、垂直内边距 `3dp`）。

### 4.2 平板课程三区旗舰布局 vs 手机横屏看课降级（`CourseStudyPane` & `StudyScreen`）
- **平板横屏三区旗舰（`useThreeZoneCourse == true` 且视频展开）**：
  - **左区（全高）**：巨幅大棋盘 + 同步 `WdlBar` + `HighlightSealOverlay`；
  - **右上区**：16:9 可收起 `CourseVideoPlayer`（`maxHeight = (contentH * 0.36f).coerceIn(180.dp, 290.dp)`），与下方紧凑 `CourseBar`（上一讲/收起视频/整讲已学/下一讲 + 分支树定位条）紧贴；
  - **右下区**：同步 `MoveListStrip` + `CourseForkBar` + 黄丹青原声精讲主卡（可滚）+ `VariationEndContinuationBar` + 底部 `ToolBar`。真正实现「看黄老师视频同时，大盘与逐着原声精讲三区同框」。
- **手机横屏开视频降级（`COMPACT_LANDSCAPE` 且视频展开）**：左区坚持全高大棋盘绝不被挤碎；右区在紧凑 `CourseBar` 内提供 **1 键 `视频 / 精讲` 轻切换**（或右栏顶置 `maxHeight = 148dp` 可滚视频 + 显眼「全屏」键），确保 360–411dp 矮屏下棋盘与视频互不压毁。

### 4.3 全 App 14 处棋盘工作台（+2 处全屏覆盖层）适配映射表

| # | 文件与调用点 | 宽屏/横屏双栏右区核心排布要点 |
| --- | --- | --- |
| 1 | `courses/CourseStudyPane.kt` (L434) | 平板三区看课 / 手机横屏右区切视频；MoveListStrip + ForkBar + 原声精讲 + 末步连学条 + ToolBar |
| 2 | `courses/CourseTreeQuizPane.kt` (L290) | 零剧透紧凑顶栏（含 `4C-P3-1` 修复）+ 进度条 + 可点回退 MoveListStrip + 四阶判性/警告/通关卡 + ToolBar |
| 3 | `study/StudyScreen.kt` (L384) | 同 `CourseStudyPane` 支持课程视频三区；复盘态右区呈胜率曲线/关键失误/私教诊断/猜招面板 + ToolBar |
| 4 | `spar/SparringPane.kt` (3 处: L149/321/537) | `Setup` 左预览盘+右段位/风格/棋钟设参；`Play` 左盘(含 Pro 隐 WDL)+右棋钟/防漏条/步数条/ToolBar；`Post` 左盘+右胜负/复盘曲线/漏着卡 |
| 5 | `spar/PuzzlePane.kt` (L203) | 顶切「专项精练/连杀排雷」入右区顶 + 等级分/专题提示 + MoveListStrip + 解答反馈 + ToolBar |
| 6 | `spar/SurvivalRushPane.kt` (L527) | 右区呈 3 档胶囊 + `SurvivalHudCard`（倒计时/3 命/连击加时）+ 判题反馈；结算页居中限宽 `760dp` |
| 7 | `spar/EndgamePane.kt` (L185) | 右区呈残局目标/星级 + MoveListStrip + 引导反馈 + ToolBar；列表态宽屏切 2 列网格 |
| 8 | `openings/DrillPane.kt` (L411) | 右区呈 FSRS 盲背进度/倒计时 + `DrillNotes` / 结算卡 + ToolBar |
| 9 | `openings/SkeletonSprintPane.kt` (L588) | 右区呈导读/默写切换 + MoveListStrip + `LearnNotes`/`QuizNotes`（含兄弟变招卡）+ ToolBar |
| 10 | `openings/DailyDuelPane.kt` (2 处: L232/596) | `RevengeDuelPane` & `DailyTrapDuelPane`：左盘+朱砂印；右区呈实战语境/私教引导/破局晒图按钮 + ToolBar |
| 11 | `openings/OpeningTreePane.kt` (L307) | 左盘+WdlBar；右区呈 MoveListStrip + 候选中盘招法/课程命中/云库长列表 + ToolBar |
| 12 | `traps/TrapDetail.kt` (L144) | 左盘+可选 WdlBar；右区呈「主线/不上当预案」双切 + MoveListStrip + `StepCaption` + ToolBar |
| 13 | `traps/TrapDrill.kt` (L176) | 左盘+结束态 WdlBar；右区呈高压倒计时 + MoveListStrip + `PromptPanel`/`ResultPanel` + ToolBar |
| 14 | `editor/BoardEditorScreen.kt` (L299) | 左全高编辑/走步盘；右区呈模式胶囊 + **`PiecePalette`（自由摆盘红7/黑7托盘右置不挤压棋盘）** + 查谱卡 + 收入复仇 + ToolBar |
| +1 | `onboarding/OnboardingScreen.kt` (L283) | 左真木破冰棋盘 + 朱砂印；右品牌印记 + 段位印章选卡 / 破局话术 / 跳过按钮 |
| +2 | `editor/BoardCropOverlay.kt` | 保留 `ContentScale.Fit` 暗房识框；`COMPACT_LANDSCAPE` 将底部操作栏移至右侧窄栏，最大化截图框选高度 |

---

## 5. 非棋盘大厅、目录、弹窗与抽屉宽屏适配规范
1. **课程书院与多列大厅**：
   - `CourseHubPane`：`contentW >= 600dp` 时 **黄丹青《布局一点通》与大境象棋两张主卡严格等高并排（2 列）**，下方轻量复仇/今日一刀条居中限宽 `maxWidth = 840dp`；
   - `CourseCatalogPane` & `CourseLessonDetailPane`：48 讲卡片、单讲变招卡在宽屏自动切 **2 列网格**（`TABLET_LANDSCAPE` 48 讲目录可 2–3 列），顶部单讲总览卡与讲义居中限宽 `maxWidth = 880dp`；
   - `OpeningsScreen`（首页开战台/体系卡）、`RepertoirePane`、`TrapLibrary`、`MasteryScreen`（总览/错题本/考核/设置）：宽屏内容区居中限宽 **`maxWidth = 840dp`**（网格卡片如 6 快捷入口/8 体系卡/飞刀卡/残局卡支持 2–3 列），彻底消除 1280dp 宽屏单行无限拉长感。
2. **全部 7 处 `ModalBottomSheet` & `AlertDialog` 响应式限宽防溢出**：
   - 统一封装或全量治理 7 处 `ModalBottomSheet`（`CourseHubPane`、`CourseTreeQuizPane` 通关清单、`CoursePanels` 分支树、`ImportHubSheet`、`StudyLibrarySheet` / `MasterLibrarySheet`、`SharePosterSheet`）：
     - 宽屏设置 **`sheetMaxWidth = 600.dp`**（`SharePosterSheet` `640.dp`）居中悬浮不横向铺烂；
     - **彻底消灭 `StudyLibrarySheet.kt:92,114` 的 `LocalConfiguration.current.screenHeightDp * 0.86f` 与 `CourseTreeQuizPane.kt:559` 的写死 `height(360.dp)`**，改按 `LocalAdaptiveLayout.current.windowHeight` 动态限高（如 `(windowHeight * 0.72f).coerceIn(180.dp, 520.dp)`），确保 360dp 手机横屏内部列表流畅滚动零裁切；
     - `AlertDialog`（尤其是选边开考弹窗 `CourseLessonDetailPane.kt:350` 与断点恢复弹窗）内容区统一加 `Modifier.verticalScroll(rememberScrollState())`，防极矮横屏裁掉底部确认/取消按钮。

---

## 6. 顺手清零 Cycle 4C 遗留 3 项非阻塞 P3
1. **`4C-P3-1`（全局默写顶栏主标题不省略）**：定位 `CourseTreeQuizPane.kt:241-265` & `Common.kt` `ScreenHeader`——适当收紧默写页顶栏右侧 `执红 ⇄` / `k/N ▾` 胶囊水平内边距（`horizontal = 7–8.dp`）并将默写页顶栏主标题略降 1–2sp（或支持紧凑 `titleStyle`），确保 `第08讲 · 全讲默写` / `第18讲 · 全讲默写` 在 411dp 手机竖屏与三套主题下 100% 完整展示零省略号；
2. **`4C-P3-2`（0 正着禁用卡片隐藏右侧 `›` 箭头）**：定位 `CourseLessonDetailPane.kt:793`（`QuizSideChoiceCard`）——仅在 `enabled == true` 时渲染右侧 `›` 箭头，禁用态隐藏（或替换为静默提示标签），令不可点击语义 100% 一致；
3. **`4C-P3-3`（通关清单抽屉副标题单行收齐不孤字折行）**：定位 `CourseTreeQuizPane.kt:548`——将 `"已默通变招可一键直达精读；未默通变招严格打码零剧透"` 精炼为 **`"已默通可直达精读；未默通严格打码防剧透"`**，消除 411dp 屏末尾「剧透」二字孤立换行。

---

## 7. 零迁移红线、JVM 单测与多形态红魔真机验真矩阵
1. **零迁移兼容**：严守 `UserDatabase version = 1`、`xiangqi_knowledge.db schema_version = 1` 与 SAF v1 备份向下兼容；不修改任何课程 JSON/DB 数据。
2. **纯逻辑 JVM 单测（`./tools/dev/gw.sh test` 全绿，既有 417 条零退化 + 新增边界单测）**：
   - 覆盖 `AdaptiveLayoutSpec.from(widthDp, heightDp)` 全部 5 形态（`360×800` / `411×915` / `800×360` / `915×411` / `720×840` / `840×720` / `800×1280` / `1280×800` + 极端分屏 `320×480` / `540×320`），断言 `useNavigationRail`、`railDensity`、`useTwoPaneBoard`、`useThreeZoneCourse`、`gridColumns` 与右栏最小宽度安全不变量；
   - 覆盖 `CourseVideoController` 全屏方向决策纯逻辑（横屏进/出保持 `UNSPECIFIED` 不锁竖屏）与 `4C-P3-1..3` 回归检查。
3. **红魔 NX809J 多形态真机验真矩阵（Release V1+V2+V3 同签覆盖升级 `versionCode 5 → 6`，0 Crash / 0 ANR）**：
   - **安全铁律**：凡执行 `adb shell wm size` / `wm density` / `settings put system accelerometer_rotation` 的脚本，**必须在开头注册 `trap 'adb shell wm size reset; adb shell wm density reset; ...' EXIT`**，确保异常中断也 100% 恢复红魔原生屏幕参数！
   - **五大真机场景必测**：① 手机竖屏原生 `411×915dp`（零视觉回归 + 实拍验证 `4C-P3-1/2/3` 清零）；② 手机原生横屏 `915×411dp`（左 60dp 超紧凑 Rail 0 溢出 + `CourseStudyPane` / `CourseTreeQuizPane` / `BoardEditor` / `Sparring` 双栏流畅 + 旋转前后对局/默写状态 0 丢失 + 弹窗不裁切）；③ `wm size/density` 仿真 **11 寸平板横屏 `1280×800dp`**（书院双卡并排 + 课程看课左大盘/右上视频/右下原声精讲三区同框 + 抽屉居中限宽）；④ 仿真 **11 寸平板竖屏 `800×1280dp`**（左标准 Rail + 2 列目录 + 居中大棋盘）；⑤ 仿真 **折叠屏展开态 `720×840dp`**（居中大单栏棋盘 + 2 列书院卡，旋转至 `840×720dp` 平滑切双栏）。
