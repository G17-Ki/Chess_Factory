# 弈阶（Xiangqi Mastery）

面向《天天象棋》**业3~业5 → 业9** 进阶需求的中国象棋 Android 原生训练应用仓库。

## 核心入口

- [PROMPT.md](./PROMPT.md)：面向 Codex（GPT6.3 Astra Ultra）的完整端到端产品架构与工程构建 Prompt。

## 预清洗种子语料（`content/`，只读参考）

仓库已清理旧版静态 HTML 展示页、未完成半成品与本地路径元数据，仅保留以下高价值结构化冷启动语料（均尚未经过 Pikafish 评分，入库前由数据管线统一验算）：

- `content/openings.json`：基于 141,556 盘大师对局的 7 大开局体系 24 半回合频率树（含 ECCO 命名与实战占比）。
- `content/zhongpao-deep.json`、`content/zhongpao-sections.json`、`content/mainline-wxf.json`：中炮深度分支树、40 半回合主线分段与 WXF 主线统计。
- `content/huangdanqing-opening-analysis.md`：布局分支与人类棋理分析参考。
- `content/huangdanqing-moves/`：15 门完整课程的结构化逐着数据（`index.json` + 15 个 `Cxx.json`，共 228 条变化、1001 着，已通过 UCCI/中文记谱/FEN 连续性校验）。
