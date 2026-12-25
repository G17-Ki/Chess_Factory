# Cycle 2C 开发任务书：端侧《天天象棋》截屏识盘闭环（高放权作战简报）

> 周期：Cycle 2C（`DEC-007` 方案 A · 零依赖自研微核 + 合成优先/真图热微调） · 关联决策：`DEC-001`、`DEC-005`、`DEC-006`、`DEC-007`、`DEC-008`
> 目标读者：AI 开发团队（端侧/全栈主程）
> 使用方式：下方代码块可直接作为开发 Prompt 派发。

```markdown
# 作战任务：Cycle 2C（2B 热身收口 + 端侧《天天象棋》截屏识盘闭环）

Cycle 2B（`f4dedfa`）红魔真机独立验收 **0 P0 / 0 P1 正式通过、零崩溃**，新中式战报获评 9.2/10，且 `BoardEditorSeed` 已铺好无缝入口。飞轮即刻切入 **Cycle 2C**——攻克中国象棋工具 App 的终极痛点：**在《天天象棋》等对弈 App 里挨了闷棍，截屏一选或直接分享给《弈阶》，150ms 内端侧离线识出局面、可疑格诚实标黄 1 秒微调，直接查飞刀 / 打谱 / 开陪练复仇！**

---

## 一、我们要打赢什么（痛点 & 理想体感）

### 0. 开工 10 分钟热身：清零 Cycle 2B 验收遗留的 1 P2 + 5 P3
1. **[P2] 剪贴板悬浮条 3 处边界收口（`B-P2-1`）**：`YiJieAppShell.kt` 回到前台若剪贴板已变成非棋谱文本，应同步将 `clipCandidate = null` 清掉旧条；增加约 10–12 秒自动收起；在实战陪练（`AppTab.SPAR`）及详情底栏页面避免悬停在 `86.dp` 遮挡底部操作栏。
2. **[P3 × 5 顺手抛光]**：
   - `B-P3-1`（`BoardEditorModel.kt`）：己方大优（`scoreCpForMover >= 500`）切勿复用 `cpToShortLoss()` 误报「白丢一车」，改用「净赚一车 / 大赚大子」等正收益大白话；
   - `B-P3-2`（`BoardEditorScreen.kt`）：走步模式命中飞刀时略增棋盘下预留高度或微收卡片边距，确保底部「练这把飞刀 › / 走反杀着」免滚动完整露全；
   - `B-P3-3`（`SharePosterModels.kt`）：具名对局复盘战报标题已含对阵双方时，副标题勿再重复写「Alice 对 Bob」；
   - `B-P3-4`（`SharePosterRenderer.kt`）：破飞刀海报遇到 13 字以上长标题自动缩字或双行排布避免裁断招法名，底部点睛框随实际行数自适应高度消除多余留白；
   - `B-P3-5`（`SharePosterModels.kt`）：败局/低精准度且存在大漏时，若后面另有被迫应将的 `!!`，`pickHighlightPly` 优先定格 `fatalPly` 让迷你棋盘与私教死因金句同频。

### 1. 主战场 ①：可复现离线合成与热微调管线（`tools/board_ocr/` · RTX 5060）
- **落实 `DEC-007`「合成优先 + 真图热微调」**：充分利用宿主机 **RTX 5060 GPU**，在 `tools/board_ocr/` 构建程序化多皮肤合成 → 15 类轻量 CNN 训练 → INT8 量化导出（`.xqocr`）→ 跨域评测一条龙脚本。
- **专治真实战场的脏图增强**：覆盖 ≥6~8 套风格（浅木纹、红木、青花瓷、茶道、暗黑鎏金、宣纸、高对比等）与简繁多种字体（重点强化黑车/黑卒、马/馬、车/車、红黑暗色压图易混子）；注入 JPEG/微信压图模糊、走子光框与将军红光动效、`±8%` 切格偏移/缩放抖动，以及足量**「带走子光框空交叉点 / 边角非棋盘纹样」负样本**。
- **严禁纯合成集自测自嗨 + 5 分钟真图热微调口子**：利用本地现成真实棋局素材做跨域验真（本地《布局一点通》真实视频抽帧、《弈阶》三主题截图、人为拼接系统状态栏/头像/微信聊天气泡的脏图，以及纯聊天/风景非棋盘负样本）；并在 `tools/board_ocr/README.md` 留好一键热微调 CLI 说明，日后追加 10~20 张真机《天天象棋》截屏 5 分钟即可替换 ~130 KB 权重、端侧零改动。
- **严守仓库卫生（`DEC-008`）**：第一时间更新 `.gitignore` 屏蔽 `tools/board_ocr/` 下的 `.venv/`、合成数据集、临时输出与中间权重（`.pt/.pth/.onnx`），**仅提交干净代码、精简评测报告与 ~130 KB `.xqocr` 端侧权重**，严禁海量训练图片入仓！

### 2. 主战场 ②：零依赖端侧识盘微核（`DEC-007` 方案 A · ≤ 0.8 MB · < 150 ms）
- **颜色无关双指纹抗脏图定位 + 2 秒手拉兜底**：灰度 Sobel 梯度周期投影提取 9×10 等距网格，用**「楚河汉界内 7 列竖线断开 + 上下九宫斜线」**双指纹校验排除顶部状态栏、头像框与微信聊天边栏的伪网格干扰；定位置信不足时直接落入**「2 秒手拉 9×10 透明参考框」**（大触控角点对齐四角十字线即刻切格重算）。
- **复用 NDK 27 自研极简 INT8 CNN 微核**：复用 `engine-pikafish` 已跑通的 NDK 27 + CMake + Ninja 构建链，编写约 200~300 行零外部依赖 C++ INT8 Depthwise-Separable CNN 前向推理核（15 类：空 + 红7 + 黑7，~120K 参数，`.xqocr` ~130 KB，单次 JNI 批量推完 90 格），**严禁引入官方 ONNX Runtime 或 Play Services LiteRT**；基于红帅/黑将与双方兵卒纵坐标投票自动判定**「黑方在下 180° 翻转」**并还原为标准红下黑上 FEN。
- **强制黄金样例数值对齐单测**：在 Python 导出脚本与 Android 端侧推理核之间加入确定性黄金样例 logits 数值对齐校验（最大绝对误差 `< 1e-2`），彻底消除色彩通道、缩放插值或量化缩放因子漂移隐患。

### 3. 主战场 ③：零权限双入口 + 诚实标黄 + 零返工对接 2B 摆子编辑器
- **双入口零权限打通**：① `ImportHubSheet` 新增「截屏识盘（相册选图）」，调用系统 Android Photo Picker（`PickVisualMedia`，无需存储权限）；② `AndroidManifest.xml` 与 `MainActivity.kt` 注册 `ACTION_SEND` `image/*`（同时覆盖冷启动与 `onNewIntent` 热启动），让用户从系统相册/微信看图点「分享 → 弈阶」一键进识盘。
- **诚实双阈值门控（宁黄勿错）**：对 90 格执行 `top1 < 0.85` 或 `top1 - top2 < 0.30` 双阈值筛选，并叠加 `Fen.diagnose()` 棋规冲突，全部透传至 `BoardEditorSeed(initialFen, EditorMode.SETUP_POSITION, uncertainSquares, sourceLabel)` 直接复用 2B 琥珀环单格点修与 4 层查谱出口——**暗色压图宁可标黄 1 秒点修，绝不盲目自信判错红黑**；进入编辑器时用轻量提示提醒确认「红先/黑先」。
- **随时可退的顶部「重框棋盘」**：即使自动定位成功，摆子器顶部工具栏也始终保留一枚轻量 **「重框棋盘」** 按钮（保留本次识别图片引用），发现框偏 1 格随时 2 秒手拉纠偏重算；非棋盘图则温和提示并给「手动框选 / 重选图片 / 手工摆盘」三选一兜底。

---

## 二、参考线索（起点地图，不限范围）

- **方案与决策依据**：`docs/governance/proposals/cycle2c_board_ocr_spec.md`、`docs/governance/DECISION_LOG.md`（`DEC-007`、`DEC-008`）、`docs/governance/audits/cycle2b_user_verification.md`（第六章 `B-P2-1` / `B-P3-1~5` 精准行号与第七章 3 条脏图预警）。
- **核心代码落点（`f4dedfa` 底座）**：
  - 2B 热身：`app/.../ui/YiJieAppShell.kt`、`ui/screens/editor/BoardEditorModel.kt` & `BoardEditorScreen.kt`、`ui/share/SharePosterModels.kt` & `SharePosterRenderer.kt`。
  - 2C 集成：`ui/screens/editor/BoardEditorContract.kt`（注意 2B 实装签名为 `uncertainSquares: Set<Int>` 与 `EditorMode.SETUP_POSITION`，可按需补轻量重框回调/原图标识）、`ui/screens/study/ImportHubSheet.kt`、`app/.../MainActivity.kt`、`app/src/main/AndroidManifest.xml`、`engine-pikafish/build.gradle.kts`（NDK 27 + CMake 模板）、`.gitignore`。

---

## 三、充分放权与高标准期待

把模型输入分辨率（如 `32×32` / `40×40`）、通道裁剪、量化编码、JNI 封装、9×10 手拉框阻尼手感及跨域脏图构造完全交给你：

- **真刀真枪做“稳得像老棋手一眼扫盘”的体验**：不要只追求纯合成集 99.9% 的纸面数字——重点打磨**真实视频帧/三主题截图/带聊天气泡脏图上的稳健度**与**低置信度诚实标黄 + 顶部「重框棋盘」的零挫败兜底手感**。
- **守住本轮范围**：本轮不顺手改版首页「今日 20 分钟练棋」（已排入 Cycle 3），也不改动 `docs/governance/` 下的治理档案。

---

## 四、仅有的硬底线 & 验证方式

1. **合规、包体与速度硬线**：严守 `DEC-005`（零悬浮窗读屏、零 `MediaProjection`、零后台截屏监听、零存储权限弹窗）；APK 体积增量（相对 `f4dedfa` 基线）**≤ 0.8 MB**（目标 ~0.25–0.5 MB）；端侧单张全流程红魔真机实测 **≤ 500 ms**（力争 `< 150 ms`）。
2. **离线评测 + 黄金单测 + 全量构建**：
   - `tools/board_ocr/` 输出清晰的量化评测报告（合成测试集 + 本地真实视频帧/弈阶三主题截图/带状态栏与微信气泡脏图 + 非棋盘负样本拒识率）；
   - 必须包含 **Python 导出与端侧推理核的黄金样例 logits 对齐单测（最大误差 `< 1e-2`）**，以及定位/双指纹/翻转/门控/2B 热身修复单测；运行 `./tools/dev/gw.sh test :app:assembleDebug` 全绿。
3. **红魔真机全链路实测**：
   - 用 `tools/dev/device.sh` 装包实测：① 2B 热身 1 P2 + 5 P3 逐条复测（剪贴板切纯文本旧条即时消失 + 定时自动收起 + 不遮实战底栏、战报去重与点睛框自适应）；② 分别通过 **ImportHubSheet Photo Picker** 与 **`adb shell am start -a android.intent.action.SEND -t image/png ...` 系统分享**跑通端侧识盘，覆盖标准图、带状态栏/气泡脏图、黑方下视角 180° 自动翻转图及非棋盘优雅降级；③ 实测琥珀环点修 1 格 → 查飞刀/打谱/陪练三大出口畅通，以及顶部「重框棋盘」与 9×10 手拉框纠偏；④ 核查三主题显示无异常并复原「经典胡桃木 + 标准私教模式 + 直白实战派」首页与空剪贴板。
   - 核对 `git status` 确认无临时训练图片/大权重漏入，定向提交干净 commit 汇报实测指标与 APK 增量，移交「用户角度」独立验收。
```
