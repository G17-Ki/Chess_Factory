# 会议纪要 #11：Cycle 2C 开发任务书审校签发 & Cycle 3 留存与涨棋增长方案并行启动

- **时间**：2026-12-25 20:07 (UTC+8)
- **参会角色**：合作创始人（Co-Founder）、产品经理（PM）
- **关联决策**：`DEC-001`、`DEC-005`、`DEC-006`、`DEC-007`、`DEC-008`
- **审定文档**：`docs/governance/handoffs/cycle2c_dev_prompt.md`、`docs/EXTERNAL_INSIGHTS.md`（v1.3）

---

## 一、Cycle 2C 开发任务书审校结论（✅ 一次通过，立即签发）

核查 `docs/governance/handoffs/cycle2c_dev_prompt.md`（70 行精炼版）：
1. **2B 验收遗留清零完备**：1 P2（`B-P2-1` 剪贴板非棋谱清空旧态 + 10–12s 自动收起 + 避让实战/详情底栏）+ 5 P3（`B-P3-1`~`B-P3-5` 正收益文案、飞刀按钮免滚、海报去重/长标题自适应/图文同频）全部精确落位；
2. **`DEC-007` 架构与数据策略零偏差落地**：锁定方案 A 零依赖自研微核（NDK 27 INT8 CNN，APK 增量 ≤ 0.8 MB、单张 < 150 ms）、RTX 5060 `tools/board_ocr/` 合成优先 + 本地真实视频帧/三主题/脏图/负样本跨域验真 + 5 分钟真图热微调 CLI、第一时间更新 `.gitignore` 防止海量合成图片/大权重入仓；
3. **关键质保硬线齐全**：强制 Python 导出 vs 端侧推理核黄金样例 logits 对齐单测（`< 1e-2`）、双阈值诚实标黄精确对接 2B 实装签名 `BoardEditorSeed(..., EditorMode.SETUP_POSITION, uncertainSquares: Set<Int>)`、摆子器顶部常驻轻量「重框棋盘」随时纠偏、零权限 Photo Picker + `ACTION_SEND` `image/*` 双入口。

---

## 二、双线并行部署（零文件冲突、零真机争抢）

1. **开发线 → AI 开发团队（立即开工 Cycle 2C）**：
   - 独占业务代码、`tools/board_ocr/`、Gradle/NDK 构建、RTX 5060 本地训练与红魔 NX809J 真机全链路实测；
   - 按 `DEC-008` 纪律严防海量训练图/大中间模型进入 Git，仅提交干净代码、精简评测报告与 ~130 KB `.xqocr` 权重，不触碰 `docs/governance/`。
2. **产品线 → 产品经理（并行设计 Cycle 3 留存与增长闭环提案）**：
   - 只读代码与数据库、零触碰业务代码与真机，起草 `docs/governance/proposals/cycle3_retention_growth_proposal.md`；
   - 聚焦四大高杠杆留存与商业心智命题：**① 首页鲜活日更情绪钩子（「昨日大漏复仇战 / 今日一刀」破除静态清单感）**、**② 跨盘个人输棋死因体检与涨棋趋势卡（近 7~20 盘大漏下降/脱谱回合拉长/武器库盲区扫描）**、**③ 3 分钟连杀/排雷生存挑战（盘活 1,183 战术题 + 321 飞刀，接入 2B 新中式战报图晒连击纪录）**、**④ 未来付费价值锚点体检（内测期严守 `DEC-001` 零付费墙，仅清晰映射高价值能力层级）**。
3. **验收线 → 用户角度（待命）**：等 AI 开发团队交付 Cycle 2C 后立刻接棒红魔真机独立深验。
