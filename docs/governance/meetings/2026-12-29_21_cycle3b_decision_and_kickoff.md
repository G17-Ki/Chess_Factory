# 内部评审会议纪要 #21：创始人拍板 `DEC-010`（选项 A）与 Cycle 3B 内测收官启动

- **时间**：2026-12-29
- **参会角色**：合作创始人（主持）、首席产品经理（负责收口签发 `cycle3b_dev_prompt.md`）、AI 开发团队（待命施工 Cycle 3B）
- **决策依据**：[DECISION_LOG.md](../DECISION_LOG.md)（`DEC-010`）、[cycle3b_spec.md](../proposals/cycle3b_spec.md)、[fb002_opening_explanation_spec.md](../proposals/fb002_opening_explanation_spec.md)

---

## 一、拍板确认

创始人正式拍板 **选项 A** 并指示立刻开工：
- **连杀排雷时长体系**：默认 **`5 分钟标准`** + 顶栏轻胶囊自由切换 **`3分快闪 / 5分标准 / 无限时3命`**，3 命制 + 象棋校准连击加时 + 动画/错步提示期间暂停读秒防偷表 + 绊脚石一键回流 3A 首页复仇队列 + 连杀战报图。

---

## 二、Cycle 3B 四大交付版块（总控防膨胀）

1. **连杀排雷生存赛（Tab 4 战术顶栏双切 · 选项 A）**：零引擎 `<1ms` 2,472 题池（1,002 无歧义题 + 234 高伤飞刀 × 50% 镜像），4 阶起跑（前 5 题快热身），3 档共用同一状态机。
2. **Pro 开局盲区扫描仪（`RepertoireGapScanner` · `<50ms`）**：Tab 1 我的武器库内，14 半回合概率 BFS × 分段频次 × 近 20 盘个人实战脱谱 `×3` 危险加权 + 48 讲 `course_pos` 直达 + 一键补进武器库并自动派生 FSRS 卡（避免重复臃肿条目）；标准模式零打扰，仅高危盲区露 1 行轻提示。
3. **创始人 `FB-002` 根治（纯离线开局前瞻 + 讲义按步锚定）**：5 层 `OpeningIntentExplainer` + 修复 `炮二平五` 假牵制 + 封禁开局 `MOBILITY` 与套话复读 + `SkeletonSprintPane` / `StudyPanels` 全链路接入 `CoachNarrator` 双风格 + `CourseNotesAnchor` 双招局部共现零幻觉锚定 `course_lessons.notes` + `CourseTranscriptSanitizer` 清洗 `ply == 0` ASR 错字 + 7 条硬性 JVM 回归单测。
4. **内测封版体检与 SAF 零丢失**：`BackupRepository` 兼容扩展 `ProgressDto`（补齐 `SparProgressStore` 与 3A/3B `SettingsDto` 字段，v1 备份零破坏）、启动清理 >24h `share_cards/` 与 `ocr_*` 缓存、长时引擎复盘内存/进程回收自检、三主题终检；严守 `UserDatabase version = 1`、零第 6 Tab、零付费墙与云账号。

---

## 三、启动执行顺序

1. 核对并恢复对 3 位核心队友（产品经理、AI 开发团队、用户角度）的 Paseo 持久化订阅；
2. 派发「产品经理」2 分钟内将 `cycle3b_spec.md` + `fb002_opening_explanation_spec.md` + `DEC-010`（含会议 #17 两处细节备忘：动画/提示期公平停表、补漏去重）合稿为精炼高放权 **`docs/governance/handoffs/cycle3b_dev_prompt.md`**；
3. 联创审核任务书、按 `DEC-008` 干净提交 `DEC-010` + 本纪要 #21 + `cycle3b_dev_prompt.md` 后，立即签发「AI 开发团队」全速打响 Cycle 3B 内测封版收官之战！
