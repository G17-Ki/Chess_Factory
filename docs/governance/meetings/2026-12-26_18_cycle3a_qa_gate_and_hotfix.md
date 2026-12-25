# 内部评审会议纪要 #18：Cycle 3A 独立验收质量门禁与定点热修派发（顺带提前清账 `FB-001`）

- **时间**：2026-12-26
- **参会角色**：合作创始人（主持）、真实棋友验收官（提交 33 张图实证验收报告）、AI 开发团队（待签发定点热修）
- **被测基线**：Cycle 3A commit `cd5b74d`（治理基线 `61f6dc7`）
- **验收档案**：[cycle3a_user_verification.md](../audits/cycle3a_user_verification.md)

---

## 一、质量门禁裁定

**⚠️ 拦截放行，执行 15 分钟极速定点热修后复验（与 Cycle 2C 一致，严守零 P1 放行红线）。**

### 核心亮点（底座极稳）
- 全程红魔真机 **0 崩溃 / 0 Fatal / 0 ANR**；
- 首页「今日开战台」一屏减法体感极佳，三档「今日一刀」确定性轮换与 `1080×1560` 破刀海报颜值直达朋友圈可发水准；
- 48 讲视频（`48/48`）与 2,400 局名局库四层防污染硬隔离经受实机拷打 100% PASS；
- Tab 5 `0→1→2→3 盘` 冷启动演进、`3 分钟专治（6 题）`、双风格私教、Pro `ACPL/n=3` 与三套主题全部表现优异。

### 独立验收抓出的 4 项必修缺陷（已精准定位至代码行）
1. **`3A-P1-1`（P1 阻塞）**：`RevengeDuelPane` 走对重犯旧错题正解后，因 `DailyDuelPane.kt:179` 调用 `training.submit(...)` 漏传 `engineAccepted = true` 且 `TrainingRepository.kt:264-281` 刷新重犯 `best` 时未同步 `CardEntity.expectedMove`，导致 FSRS 反判错误并回写一条新的「白丢一车」假错题、首页计数卡死。
2. **`3A-P1-2`（P1 阻塞）**：主力入口 `ImportHubSheet.kt:349` 粘贴导入写入 `source = "paste"`，但 `PersonalGameSources.ALL`（`Entities.kt:24`）与 `StudyGame.sourceLabel()` 漏配 `"paste"`，导致粘贴导入局缺失「记为我的对局」认领栏且副标题裸露英文 `· paste`。
3. **`3A-P2-1`（P2 视觉）**：`FocusedMiniBoard.kt:50-77` 遇长跨度炮/车飞刀（>5 格）盲取中点裁剪，把起子与落子双双裁出画外、左下角残留残缺蓝环。
4. **`3A-P2-2`（P2 视觉）**：`SharePosterRenderer.kt:289-321` 涨棋体检海报右上角朱砂方印遇 `大漏↓100%`（3 位数降幅）缺少自适应缩字循环，宣纸与胡桃木双版均左右刺穿双边框。

---

## 二、顺带提前捎带创始人实机反馈 `FB-001`（零等待修清）

利用本次 15 分钟热修窗口，顺手将创始人实机发现的 P1 知识库错误 **`FB-001`** 提前清账（`FB-002` 仍留作 Cycle 3B 专项深度改造，防止热修膨胀）：
- 修正 `content/huangdanqing-moves/C03.json` 中 `HDQ-C03-01`（过宫炮基本形 → `h2d2` / `炮二平六`）与 `HDQ-C03-02`（仕角炮基本形 → `h2f2` / `炮二平四`）及 `end_fen`；
- 修正 `content/openings.json` 中 `shijiao` 简介笔误（`炮八进四` → `红方炮二平四（或炮八平六）走仕角`）；
- 同步更新 `core-data/src/main/assets/xiangqi_knowledge.db`（`lines.id=32/33`、`course_pos`、`systems.shijiao`）并**递增 `meta.built_at`**，触发 `KnowledgeInstaller` 老设备自动原子替换旧缓存库；补齐 JVM 回归单测。

---

## 三、下一步动作

1. 先按 `DEC-008` 干净提交 Cycle 3A 首轮验收报告与 33 张实证截图 + 本纪要 #18；
2. 派发「AI 开发团队」执行 Cycle 3A 定点热修 + `FB-001`（并顺手微调低成本 P3：`3A-P3-1`、`3A-P3-2`、`3A-P3-5`）；
3. 热修提交后立刻交「用户角度」做极速定点复验（4+1 项），全绿后更新创始人实机验收台账并输出最新 Cycle 3A APK 至 Windows 桌面，无缝切入 Cycle 3B。
