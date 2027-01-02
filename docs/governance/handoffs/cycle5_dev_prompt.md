# Cycle 5 高放权 AI 开发任务书（待签发 · `DEC-017`）

> 决策依据：`DEC-017`（创始人反馈 `FB-007`：平板/手机横屏/折叠屏全形态自适应架构，跟随系统旋转 + `4C-P3-1..3` 清零）
> 规格依据：`docs/governance/proposals/cycle5_tablet_landscape_spec.md`（`SPEC-CYCLE5-ADAPTIVE`）
> 代码基线：`9eea046`（治理 `0f7bd61`）｜目标版本：`versionCode = 6` / `versionName = "0.1.0-beta.6"`

```markdown
## 1. 我们要打赢什么（痛点 & 理想体感）
创始人已正式拍板启动 Cycle 5（`DEC-017`）：当前 `MainActivity` 写死 `screenOrientation="portrait"`，在平板和手机横屏下完全无法旋转舒展使用。创始人明确要求：**方向跟随系统自动旋转；平板（横/竖屏）立刻刚需 + 手机横屏同步落地 + 折叠屏展开态与分屏一并通吃 + 手机竖屏 100% 零视觉回归**，同时顺手清零 Cycle 4C 遗留 3 项非阻塞 P3。

改完后，必须交付以下「全形态旗舰级」体感：
1. **真随系统旋转、零丢态保活**：解锁 `MainActivity` 为 `unspecified`（复用既有 `configChanges` 保活，旋转/分屏/折叠开合不丢对局、不丢全局默写进度、不重启 Pikafish、不断视频）；同步根治 `CourseVideo.kt` 两处全屏暗坑（将 `fullscreen` 状态上提至 `CourseVideoController` 防竖横切栏时卸载闪退，退出全屏统一恢复 `UNSPECIFIED` 绝不误跳竖屏）；主壳与全部全屏浮层补齐横向刘海/挖孔安全区（`WindowInsets.safeDrawing`）。
2. **一套窗口实测自适应引擎（`LocalAdaptiveLayout`）通吃 5 形态**：在根部通过 `BoxWithConstraints` 实测可用宽高（绝不硬编码 `Configuration.orientation`），统一驱动 **`COMPACT_PORTRAIT`（手机竖屏零退化）/ `COMPACT_LANDSCAPE`（360–411dp 极矮手机横屏）/ `MEDIUM_SQUARE`（折叠屏展开 `720×840dp` & 分屏）/ `TABLET_PORTRAIT`（`800×1280dp`）/ `TABLET_LANDSCAPE`（`1280×800dp`）**。
3. **自适应应用壳（`YiJieAppShell`）**：手机竖屏保持底部 5-Tab `NavigationBar`；其余 4 形态切左侧 **`NavigationRail`**（内嵌「段位·我的」印章，顶栏 `MasteryProfileChip` 自动隐身防重复）。**死守 360dp 极矮屏预算**：`height < 500dp` 启用 `60dp` 超紧凑轨（`36dp` 段位印 + 5×`48dp` Tab = `288dp` 总高），0 溢出 0 截断！同步适配剪贴板悬浮条位置与限宽。
4. **全 App 14 处棋盘工作台双栏 & 平板课程三区旗舰**：抽共享 `AdaptiveBoardScaffold`（左全高 9:10 棋盘 + 同高 `WdlBar`，右紧凑抬头 + 步数条 + 可滚精讲/操控区 + ToolBar），覆盖全部 14 处棋盘工作台（含 `SparringPane` 3 处、`DailyDuelPane` 2 处、`BoardEditorScreen` 选子托盘右置）及 `OnboardingScreen` / `BoardCropOverlay`；**平板横屏开启课程视频时呈现「左巨幅大棋盘 + 右上 16:9 可收起视频 + 右下同步分叉与黄丹青原声精讲」三区旗舰形态**，手机横屏开视频优雅切/滚不挤毁棋盘。
5. **非棋盘大厅/目录多列 + 7 处抽屉弹窗限宽防溢出**：课程书院黄丹青与大境象棋双卡并排、48 讲目录与单讲详情多列网格、开局/飞刀/段位成长/设置页居中限宽（`≤ 840dp`）；全部 7 处 `ModalBottomSheet` 限宽居中（`≤ 600–640dp`）并彻底替换 `StudyLibrarySheet` 的 `LocalConfiguration.screenHeightDp` 与 `CourseTreeQuizPane` 写死 `height(360.dp)`，所有 `AlertDialog` 支持滚动防 360dp 横屏裁切按钮。
6. **清零 `4C-P3-1 / 4C-P3-2 / 4C-P3-3`**：全局默写顶栏 `第08讲 · 全讲默写` 不再尾部省略；0 正着禁用选边卡隐藏右侧 `›` 箭头；通关清单抽屉副标题精炼为单行不孤立折行「剧透」二字。

## 2. 参考线索（起点地图，不限范围）
- 入口与外壳：`app/src/main/AndroidManifest.xml`、`MainActivity.kt`、`ui/YiJieAppShell.kt`、`ui/components/Common.kt`（`ScreenHeader`、`ToolBar`、`MasteryProfileChip`）、`ui/components/BoardLayout.kt`、`ui/board/BoardGeometry.kt`。
- 视频与全屏覆盖：`ui/screens/study/CourseVideo.kt`、`ui/screens/editor/BoardEditorScreen.kt`、`BoardCropOverlay.kt`、`ui/screens/onboarding/OnboardingScreen.kt`。
- 14 处棋盘台：`CourseStudyPane.kt`、`CourseTreeQuizPane.kt`（L241 `4C-P3-1`、L548 `4C-P3-3`、L559 写死 360dp）、`StudyScreen.kt`、`SparringPane.kt`（L149/321/537）、`PuzzlePane.kt`、`SurvivalRushPane.kt`、`EndgamePane.kt`、`DrillPane.kt`、`SkeletonSprintPane.kt`、`DailyDuelPane.kt`（L232/596）、`OpeningTreePane.kt`、`TrapDetail.kt`、`TrapDrill.kt`、`BoardEditorScreen.kt`。
- 大厅与抽屉：`CourseHubPane.kt`、`CourseCatalogPane.kt`、`CourseLessonDetailPane.kt`（L793 `4C-P3-2`）、`OpeningsScreen.kt`、`RepertoirePane.kt`、`TrapLibrary.kt`、`MasteryScreen.kt`、`StudyLibrarySheet.kt`（L92/114）、`CoursePanels.kt`（L432）、`ImportHubSheet.kt`、`SharePosterSheet.kt`。
- 完整窗口公式、三区布局与 14 处对照表见 `docs/governance/proposals/cycle5_tablet_landscape_spec.md`。

## 3. 充分放权与高标准期待
- 你拥有完整的响应式架构抽象与组件复用权：请把 `AdaptiveLayoutSpec` 纯几何引擎与 `AdaptiveBoardScaffold` 设计得干净统一，避免在 14 个页面里写 14 套碎片化 `if/else`。
- 在平板横屏「左巨盘 + 右上黄丹青视频 + 右下原声精讲」的三区质感、手机横屏 360–411dp 的紧凑秩序与三套主题（胡桃木/宣纸/墨玉夜）观感上，只要你能做出比规格更优雅、更顺手的方案，直接按最优解落地！

## 4. 仅有的硬底线 & 验证方式
- **硬底线**：
  1. 严守 `UserDatabase version = 1`、`xiangqi_knowledge.db schema_version = 1` 与 SAF v1 备份零破坏兼容；不改课程 JSON/DB；绝不触碰 `docs/governance/`；严守手机竖屏零退化、默写等待态 0 剧透、`DEC-014` 课程完全体；
  2. 严守 `DEC-013`（所有 `adb` 命令必须加 `timeout 60` 等显式硬超时，非流式 `timeout 60 adb push` + `timeout 60 adb shell pm install -r` 装包）、`DEC-011`（禁止向桌面拷包）、`DEC-008`（单次干净定向提交，零临时文件/零密钥泄露）。
- **版本与正式签名校验**：
  - `app/build.gradle.kts` 升级为 `versionCode = 6`、`versionName = "0.1.0-beta.6"`；
  - `./tools/dev/gw.sh test :app:assembleDebug :app:assembleRelease` 全 PASS，并用 `apksigner verify --min-sdk-version 21 --verbose --print-certs app/build/outputs/apk/release/app-release.apk` 验证 V1+V2+V3 全 `true` 且证书 SHA-256 为 `847bbcde87c964d069f304acd6bbcd9351ac5a8ba337ecceeead7d5dc2184769`。
- **JVM 单测断言（`./tools/dev/gw.sh test` 全绿，既有 417 条零退化）**：
  - 新增 `AdaptiveLayoutSpecTest` 覆盖全部 5 形态 + 极端分屏尺寸，校验 `useNavigationRail`/`railDensity`/`useTwoPaneBoard`/`useThreeZoneCourse`/右栏最小宽不变量；补充 `CourseVideo` 全屏方向恢复纯逻辑测试与 `4C-P3-1..3` 断言。
- **红魔真机多形态自验（Release APK 同签覆盖升级 `versionCode 5 → 6`，0 Crash / 0 ANR）**：
  - 凡使用 `adb shell wm size` / `wm density` / 系统旋转设置仿真平板或折叠屏的命令，**必须在脚本首行设置 `trap` 强制在退出/报错时执行 `wm size reset`、`wm density reset` 与恢复原旋转设置**！
  - 实测 5 形态：① 手机竖屏原生零回归 + 验证 `4C-P3-1/2/3` 清零；② 原生手机横屏（左 60dp 超紧凑 Rail 0 溢出 + 课程打谱/全局默写/摆盘/实战双栏 + 竖横旋转不丢默写/对局状态 + 弹窗不裁切）；③ `wm` 仿真 **11 寸平板横屏 `1280×800dp`**（书院双卡并排 + 课程三区看课/精讲 + 抽屉限宽居中）；④ 仿真 **11 寸平板竖屏 `800×1280dp`**；⑤ 仿真 **折叠屏展开 `720×840dp` & `840×720dp`**；胡桃木 × 宣纸双主题无裁切，收尾确认恢复红魔原生分辨率/DPI、复位经典胡桃木 + 标准模式 + `[课程]` 竖屏默认态后定向提交代码，确保 `git status` 完全干净。
```
