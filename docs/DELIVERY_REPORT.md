# 弈阶（Xiangqi Mastery）交付与验证报告

> 对照 [PROMPT.md](../PROMPT.md) 的最终交付说明。更新于 2026-12-25（含《布局一点通》48 讲全视频逐帧核验、47 讲 655 条完整变化、最深 42 步拓展与 48/48 标准视频实机验证）。

## 1. 质量门禁结论

| 门禁 | 结果 |
|---|---|
| `./gradlew test` | **BUILD SUCCESSFUL**：全量单元测试通过，0 失败、0 跳过（含 `PipelineUnitTest` 课程全路径还原与 `RealKnowledgeDbTest` 47 讲 655 变 100% 视频已核全校验） |
| `./gradlew assembleDebug` | **BUILD SUCCESSFUL**，`app-debug.apk` 约 86 MB（arm64-v8a + x86_64 `libpikafish.so`、`pikafish.nnue`、`xiangqi_knowledge.db`） |
| 数据管线终检 | 362,731 项复核，**非法着法 0**，知识库 11,088 KB（见 [DATA_REPORT.md](./DATA_REPORT.md)） |
| 引擎冒烟 | 宿主机 Pikafish 由仓库内源码构建，`uci → isready → position startpos → go depth 12` 输出合法着法与 WDL（`PikafishSmokeTest`）；NDK 交叉编译版在真机上跑通实时分析、陪练与复盘 |
| 真机端到端 | 红魔 NX809J / Android 16（1216×2688，520 dpi），5 个 Tab 主流程全部走通，见第 4 节 |

### 各模块测试数

| 模块 | 用例数 | 覆盖重点 |
|---|---|---|
| `:core-xiangqi` | 31 | Perft（含与 Pikafish divide 对拍）、Zobrist 增量、蹩马腿/塞象眼/炮架/兵过河/白脸将/困毙、长将/长捉判负与闲着循环判和、ICCS⇄中文记谱前后/多兵消歧与随机往返、FEN/PGN/XQF（含加密与变例树）/CBR/CBL 与 GBK 解析、镜像规范等价 |
| `:engine-uci` | 6 | UCI 解析（info/MultiPV/WDL）、宿主机 Pikafish 冒烟 |
| `:core-training` | 34 | 开局 DAG 与规范镜像、FSRS 调度曲线、业5~业9 拟人采样分布差异、棋理解释器母题命中、对局分析与胜负手 |
| `:core-data` | 91 | 真实知识库查询与名局检索、导入器、引擎服务、Room 用户库与 FSRS 卡片调度、错题回流、考核弃权、ChessDB、BYOK 教练、扩展包下载/导入、设置仓库 |
| `:app` | 103 | 棋盘几何/箭头/走子逻辑、音效逻辑、各 Tab 逻辑与状态机（背谱/飞刀限时诱导/打谱/陪练/段位） |
| `:tools:data_pipeline` | 8 | 语料清洗、标题前缀归一、挖掘与校验 |

## 2. 需求覆盖

| PROMPT 要求 | 实现位置 / 说明 | 状态 |
|---|---|---|
| 5 Tab 底部导航 | `YiJieAppShell`：开局背谱 / 飞刀实验室 / 高速打谱 / 进阶实战 / 段位成长 | ✅ |
| 骨架速背 & 课程深谱 | 7 大体系骨架 + 独立「课程深谱 · 布局一点通」专页（47 讲 655 条全视频逐帧核验变化，最深 42 步，支持至 60 步完整导读/默写、深水 ≥16 步筛选、视频已核筛选与按章一键收录 FSRS） | ✅ |
| FSRS 盲背（镜像 / 限时 / 错步重练） | 开局 Tab「FSRS 盲背」：错步时用红箭头标出对手反击，并给出中文棋理点评 | ✅ |
| 变例星图 | 实战占比、引擎评估、掌握热力；已接入课程深谱边与 `course_pos` 局面索引，标出「第XX讲」徽章并支持「延伸」深谱与直达视频讲解 | ✅ |
| 我的武器库 | 业5→业9 先手/后手套餐 + 「课程深谱包 · 布局一点通」按章一键收录；支持剪枝、加注、导入 | ✅ |
| 飞刀 / 反飞刀 | 名家经典 26 把 + 管线挖掘 296 把；设伏与排雷双视角；限时诱导；每把都有「不上当」预案 | ✅ |
| 高速打谱 | 默认打开黄丹青《布局一点通》视频课（48 讲 / 8 章 / 47 讲带逐着变化，655 条全线从初始局面展开至最深 42 步，100% 视频逐帧核验）：视频（48/48 可播放）+ 讲义 + 棋盘分支定位联动 + 一键收录盲背 / 星图延伸，点变化跳到视频讲解处，记录已学进度；滑步、时间轴、音量键翻步、倍速自动播放、一键胜负手、猜招 | ✅ |
| 名局库（2,400 局） | 降级为进阶入口：「更多 › 名局库（进阶）…」或课程列表底部；数据保留 | ✅ |
| 全能导入 + 复盘报告 | PGN/XQF/CBR/CBL/OBK/文本/FEN（UTF-8/GBK）；胜率曲线、精准度、等效段位、`!!/⚡/✓/?!/?/??` 徽章、Multi-PV 箭头 | ✅ |
| 定式断点陪练 | 业5~业9、五种棋风；赛后定位脱谱点与转折点，收入错题/FSRS | ✅ |
| 中局战术专题 | 1,183 题，自适应 Elo，题面经引擎验算并给出等价解 | ✅ |
| 实用残局闯关 | 400 关，引擎防守通关制 | ✅ |
| 段位成长 | 五维雷达、业5→业9 天梯与晋级考核、热力日历、错题本、引擎/云库/BYOK/外观/声效设置 | ✅ |
| 新中式 UI | 胡桃木/宣纸/墨玉三主题；Canvas 棋盘、立体棋子、WDL 条、质量徽章；音效与分级触觉 | ✅ |

## 3. 本轮真机走查中发现并修复的问题

| # | 现象 | 根因 / 修复 |
|---|---|---|
| 1 | 盲背入口卡在已有卡片时仍显示「暂无卡片」 | 今日卡片清空和没有卡片是两种状态，现在分开显示：「今日已清 · 共 N 张卡」 |
| 2 | 名局标题带 XQF 文件名前缀（如「09-局万春林先负胡荣华」） | 管线标题前缀正则加入 `NN-局`；知识库重建后仍是 0 非法 |
| 3 | 高屏手机上打谱台的分析面板被棋盘挤到屏幕外 | 新增 `BoardScrollColumn`：按视口高度限制棋盘尺寸，给分析面板预留空间 |
| 4 | 习题/残局结果卡在棋盘下方看不到 | 复用 `BoardScrollColumn`；出结果后自动滚到结果卡 |
| 5 | 赛后报告「样本不足」被截断成「样本」 | `StatCell` 遇到长文本值时自动缩小字号、不换行 |
| 6 | 墨玉/胡桃木深色主题下部分文字是黑色（残局列表标题等） | Scaffold 背景设为透明，内容色因此默认成黑色；现在显式设置 `contentColor = onSurface` |
| 7 | 考核卡片显示「30/30」，按钮却提示「差 5 项」 | 分数四舍五入后显示成达标；改为分数向下取整、差距向上取整（考核卡、雷达标签、维度列表三处） |

## 4. 真机端到端矩阵（NX809J / Android 16）

| 流程 | 验证要点 | 截图 |
|---|---|---|
| 开局背谱 首页 / 骨架速背 | 体系列表、着法芯片、导读 | [walnut-1-openings](./screenshots/walnut-1-openings.png) |
| FSRS 盲背 | 走完一组卡片，评分进入调度 | [flow-opening-recall-done](./screenshots/flow-opening-recall-done.png) |
| 飞刀实验室 限时诱导 | 看破诱饵，命中反杀 | [walnut-2-traplab](./screenshots/walnut-2-traplab.png)、[flow-trap-drill-hit](./screenshots/flow-trap-drill-hit.png) |
| 高速打谱 载入名局 → 一键复盘 → 胜负手 | 结果「红业7+ · 黑业8」；跳转到 `??` 大漏 | [walnut-3-study](./screenshots/walnut-3-study.png)、[flow-study-turning-point](./screenshots/flow-study-turning-point.png) |
| 进阶实战 陪练 | 开局库应着、WDL 条、认输后出赛后报告（「样本不足」完整显示） | [walnut-4-spar](./screenshots/walnut-4-spar.png)、[flow-spar-opening](./screenshots/flow-spar-opening.png)、[flow-spar-report](./screenshots/flow-spar-report.png) |
| 中局战术 | 连解两道一步杀，Elo 1200→1216→1232；显示引擎等价解与 FSRS 记录 | [flow-puzzle-solved](./screenshots/flow-puzzle-solved.png) |
| 实用残局 | 列表（深色主题标题清晰）→ 进入关卡 → 提示箭头 | [flow-endgame-list](./screenshots/flow-endgame-list.png) |
| 段位成长 | 五维雷达（虚线为目标段位）、天梯、考核卡（分数与「差 N 项」一致） | [walnut-5-mastery](./screenshots/walnut-5-mastery.png)、[flow-mastery-exam](./screenshots/flow-mastery-exam.png) |
| 三主题 | 胡桃木 / 宣纸 / 墨玉，各 5 页 | `screenshots/{walnut,paper,jade}-*.png` |
| 视频课程 | 选择视频文件夹（SAF）→ 自动匹配 48 讲 → 第22.2讲播放 → 点逐着变化「2. 仕角炮基本形 · 0:52」视频跳到 0:52 并自动播放（用标准 MP4 临时验证）→ 全屏横屏 → 退出后进度保留 → 标记已学；不可播放的文件显示「视频格式不支持」，讲义与变化仍可用；「更多 › 名局库（进阶）」打开名局后课程栏自动收起 | [flow-course-lesson](./screenshots/flow-course-lesson.png)、[flow-course-list](./screenshots/flow-course-list.png)、[flow-course-video](./screenshots/flow-course-video.png)、[flow-course-fullscreen](./screenshots/flow-course-fullscreen.png)、[flow-course-seek](./screenshots/flow-course-seek.png) |

## 5. 已知限制

- ChessDB 云库和 BYOK 教练需要联网或用户自备 API Key，离线时自动降级为本地引擎和本地棋理解释器。
- 战术题的提示文案会把答案重复一遍（「答案：车七进一。绝杀：车七进一」），只是措辞冗余，不影响判题。
- 骨架速背里的「定式」名称取自该节点下实战最常见的后续体系名，个别节点的叫法比正式定式名宽泛。
- 课程视频不进仓库、不打进 APK，需要把标准 MP4 放到手机目录（如 `/sdcard/Movies/布局一点通/`）并在 App 内通过 SAF 选择该文件夹；当前 48/48 讲标准 MP4 已在红魔真机验证可正常扫描与跳转播放。
- 全套 48 讲标准 MP4 已逐讲逐帧核验（C02 为总论简介无棋盘走子；其余 47 讲共 655 条完整变化、11,178 步全路径着法，最深 42 步，覆盖视频中老师走出至停下的全部支线），全部标注「视频已核」并经 `core-xiangqi` 与终检门合法性校验（0 非法着、0 待核、0 推断补全），全量合入开局 DAG（延伸至 60 步上限，无截断）。
- 首次 `adb install` 这个约 86 MB 的 APK（主要是 NNUE 权重）比较慢，属于正常现象。
