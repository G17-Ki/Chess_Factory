# 弈阶 · 系统架构与模型设计

> 目标：业5 → 业9 的离线优先中国象棋训练 App。本文给出模块划分、数据流、五大模型的数学与数据结构，以及知识库 Schema。实现与本文一致；所有数字都对应代码里的常量。

## 1. 模块与依赖

```mermaid
flowchart TD
    app[":app · Compose UI / ViewModel"] --> data[":core-data · Room / DataStore / ChessDB / BYOK"]
    app --> pf[":engine-pikafish · NDK+CMake 引擎、NNUE 校验、生命周期"]
    data --> training[":core-training · 五大模型"]
    pf --> uci[":engine-uci · 纯 Kotlin UCI 客户端"]
    training --> uci
    training --> core[":core-xiangqi · 规则内核 / 记谱 / 格式"]
    uci --> core
    pipeline[":tools:data_pipeline · 知识库构建（JVM）"] --> training
    pipeline --> uci
    pipeline -->|xiangqi_knowledge.db| app
```

| 模块 | 类型 | 职责 |
|---|---|---|
| `core-xiangqi` | Kotlin/JVM | 局面、走法生成（含飞将禁止、困毙判负）、Zobrist、长将/长捉/一将一捉裁决、ICCS⇄中文纵线（前/中/后/一~五）、FEN/PGN/XQF/CBR/CBL/文本导入（UTF-8/GB18030）。Perft 与 Pikafish `go perft` 逐分支对拍。 |
| `engine-uci` | Kotlin/JVM | `UciTransport` 抽象 + `ProcessTransport`；`UciEngine` 的读线程、互斥命令队列、stop、MultiPV/WDL 解析、实时分析 Flow。宿主机和 Android 共用。 |
| `engine-pikafish` | Android 库 | 仓库内置 Pikafish 2026-09-06 源码，NDK r27c + CMake 编译为 `libpikafish.so` 可执行文件（arm64-v8a 含 dotprod，x86_64 含 SSE4.1），打进 `jniLibs`。`PikafishManager` 负责 NNUE 复制与 SHA-256 校验、从 `nativeLibraryDir` 启动、后台 30 秒后挂起。 |
| `core-training` | Kotlin/JVM | 开局 DAG、Xiangqi-FSRS、拟人陪练、中文棋理解说器、对局分析/段位评估、陷阱挖掘算法（数据管线和 App 共用）。 |
| `core-data` | Android 库 | 只读知识库（assets 复制）、Room 用户库、DataStore 设置、ChessDB 云库客户端、BYOK OpenAI 兼容教练、OBK 导入、NNUE/棋谱扩展包下载与校验。 |
| `app` | Android 应用 | 新中式 Material 3 主题（胡桃木/宣纸/墨玉暗夜）、Canvas 棋盘、PCM 音效、触感，以及五个 Tab。 |
| `tools/data_pipeline` | Kotlin/JVM CLI | 汇总种子语料和公开棋谱 → 规则 + Pikafish 双重校验 → 挖掘陷阱/习题/残局 → 生成 `xiangqi_knowledge.db` 和 `docs/DATA_REPORT.md`。 |

### 1.1 W^X 与引擎进程
Android 10+ 禁止执行可写目录里的文件，因此引擎不放在 `filesDir`，也不 `chmod`。引擎以 `lib*.so` 的名字随 APK 发布，安装时被解压到只读可执行的 `nativeLibraryDir`（需要 `packaging.jniLibs.useLegacyPackaging = true`）。App 用 `ProcessBuilder` 启动它，并通过 stdin/stdout 走 UCI。引擎运行在独立进程里，即使崩溃也不会带垮 UI 进程；被系统回收后，下次调用会懒重启。

### 1.2 并发与无 ANR
`UciEngine` 的所有 API 都是 `suspend`，在 `Dispatchers.IO` 上执行。`Mutex` 把命令串成队列：新的搜索会先发 `stop`，等到上一次的 `bestmove` 后才发 `position`/`go`，所以指令不会交错。UI 只收集 `Flow`，主线程不做任何阻塞操作。

## 2. 规则内核要点
- 棋盘 `sq = rank*9 + file`，rank 0 是红方底线，与 UCI 的 a..i / 0..9 一致。
- 增量 Zobrist（SplitMix64 固定种子），`pieceKeys[14][90]`，黑方行棋时再异或 `sideKey`。镜像键 `mirrorKey` 是对左右翻转后的局面计算的键；**规范键** `canonicalKey = min(key, mirrorKey)`。
- 终局：无合法着法即判负（含困毙）；将帅照面视为非法。
- 重复局面裁决（`Rules.adjudicateCycle`）：在一个循环内，若一方每着都在将军 → 长将判负；若一方每着都产生“新的捉”（攻击无根子或高价值子，且不是兑换）→ 长捉判负；双方都违规或都不违规 → 判和。另有 120 回合自然限着。

## 3. 模型一：开局 DAG（转置 + 镜像规范化）

**结构**
- 结点 = 规范局面 `K = min(Z(P), Z(mirror(P)))`。
- 边 = `(K_from, move_canonical, K_to)`。走法统一存成“规范朝向”下的坐标：如果当前局面 `P` 不是规范朝向（`Z(P) > Z(mirror(P))`），查询时先把盘面镜像，取出的走法再镜像回来（`file' = 8 - file`）。
- 不同走法顺序到达同一局面时共享同一个结点（转置），所以这是 DAG 而不是树。左右对称的变化（例如左炮/右炮）会合并成一个结点。
- 边上的属性：人类频次 `n`、占比 `pct`、命名/ECO、引擎评估 `eval`（红方视角 cp）、`cpLoss`（相对该局面最佳着）、来源、注释。

**分段频率模型（业5~业9 遭遇率）**

对结点上的候选着 m，业 r 段棋手选择它的概率为

$$f_r(m) = \frac{p(m)^{\alpha_r}\, e^{-\mathrm{cpLoss}(m)/\tau_r}}{\sum_{m'} p(m')^{\alpha_r}\, e^{-\mathrm{cpLoss}(m')/\tau_r}}$$

其中 `p(m)` 是语料中的人类占比（平滑：`(n+1)/(N+k)`）。参数 `α = [0.85, 0.9, 1.0, 1.0, 1.0]`，`τ = [220, 160, 110, 75, 50]` cp。低段更“随大流、容忍劣着”，高段更接近引擎最优。一条路径的遭遇率取各步概率之积，并且只累计对手方的着法（己方着法由训练者自己控制）。

**随机镜像训练**：练习时以 50% 概率把整条线左右镜像出题，正确答案同步镜像，避免只记“左边”。

## 4. 模型二：Xiangqi-FSRS

在 FSRS-5 之上做象棋化扩展。每张卡片是一个“局面 → 应着”的考点，类型包括开局、陷阱、反陷阱、战术、残局、错题。

**记忆状态**：稳定性 `S`（天）、难度 `D ∈ [1,10]`、可提取性

$$R(t,S) = \left(1 + F\cdot\frac{t}{S}\right)^{C},\quad F = \tfrac{19}{81},\ C = -0.5$$

所以当 `t = S` 时 `R = 0.9`。下次间隔取 `I = S/F · (r_target^{1/C} - 1)`，目标保持率默认 `r_target = 0.9`。

**评分映射（自动，无需自评）**
- `Again(1)`：答错，或超时未答。
- `Hard(2)`：答对，但重试过、用时 > 2×目标用时，或靠提示才答对。
- `Good(3)`：答对，且用时在 [0.6, 2]×目标用时之间。
- `Easy(4)`：答对，且用时 < 0.6×目标用时，无犹豫。

目标用时：开局 6 s，陷阱 8 s，战术 20 s，残局 30 s。

**更新公式（FSRS-5，默认 19 个权重 w0..w18）**
- 初始：`S0(G) = w[G-1]`，`D0(G) = w4 - e^{w5(G-1)} + 1`。
- 复习成功：`S' = S·(e^{w8}·(11-D)·S^{-w9}·(e^{w10(1-R)}-1)·hardPenalty·easyBonus + 1)`。
- 遗忘：`S' = w11·D^{-w12}·((S+1)^{w13}-1)·e^{w14(1-R)}`。
- 难度：`D' = w7·D0(4) + (1-w7)·(D - w6(G-3)·(10-D)/9)`。
- 同日复习：`S' = S·e^{w17(G-3+w18)}`。

**象棋化优先级**（决定今天先练哪张、陪练往哪里“带”）

$$\text{priority} = \underbrace{(1-R)}_{\text{遗忘概率}} \times \underbrace{\big(0.25 + f_{r}(\text{line})\big)}_{\text{业 r 段遭遇率}} \times \underbrace{\Big(1 + \tfrac{\min(\Delta cp, 800)}{250} + 2\,\Delta W\Big)}_{\text{失误代价}} \times \underbrace{\Big(1 + 0.5\cdot\mathrm{clip}\big(\tfrac{\bar t - t^*}{t^*}, 0, 2\big)\Big)}_{\text{犹豫延迟}}$$

其中 Δcp 是该卡片对应错误着的分差，ΔW 是 WDL 期望得分损失，`t̄` 是最近 3 次答题用时的均值，`t*` 是目标用时。

**段位与雷达**：五个维度（0~100）：
1. 开局深度：已掌握（R ≥ 0.85）的开局结点，按业 r 遭遇率加权后的覆盖率。
2. 陷阱：陷阱/反陷阱卡片保持率 × 限时正确率。
3. 中局计算：战术题近 30 题的 Elo 式表现分映射。
4. 残局：残局关卡对 Pikafish 防守的通关率。
5. 复盘准确度：近 10 盘对局准确率的均值。

段位标准（`RankModel`）：

| 晋级到 | 开局深度 | 陷阱 | 中局 | 残局 | 复盘 | 考试 |
|---|---|---|---|---|---|---|
| 业6 | 35 | 30 | 35 | 25 | 60 | 对业6 陪练 5 盘 ≥ 3 分 |
| 业7 | 50 | 45 | 50 | 40 | 68 | 对业7 陪练 5 盘 ≥ 3 分 |
| 业8 | 65 | 60 | 62 | 55 | 75 | 对业8 陪练 5 盘 ≥ 3 分 |
| 业9 | 80 | 75 | 75 | 70 | 82 | 对业9 陪练 5 盘 ≥ 3.5 分 |

（胜 1 分，和 0.5 分。）

## 5. 模型三：拟人化分段陪练（业5~业9）

每一步都向 Pikafish 请求 Multi-PV（k = 6~10），节点预算按段位设定。之后的选点流程如下：

1. **开局阶段**（知识库中有该结点时）：按 §3 的 `f_r(m)` 抽样，并叠加风格偏好。
2. **中残局**：对每个候选 i，先算期望得分 `E_i = (W + D/2)/1000`（来自 WDL）和损失 `L_i = E_best - E_i`。效用为

$$u_i = -\frac{L_i}{T_r} + \beta_{style}\cdot \phi_{style}(i) + \beta_{steer}\cdot \mathbb{1}[\text{通往用户薄弱分支}]$$

   最后按 `softmax(u)` 抽样。

3. **复杂度驱动的失误**：复杂度 `χ` 由两部分组成：
   - (a) cp 与最佳差距不超过 60 的候选数比例的反比；
   - (b) 两个搜索深度之间最佳着是否改变/分差波动。

   失误概率 `p_blunder = b_r · χ`。发生“失误”时，改在 `L_i ∈ [0.06, L_max(r)]` 的候选里按人类自然度（吃子、将军、前进）抽样，模拟“看起来很自然的错”。`L_max` 随段位收紧（低段位会犯更大的错，高段位只犯小错），见下表。

4. **将杀保护**：任何段位都不会漏掉一步杀；业7 及以上不会漏掉三步以内的杀。

| 段位 | 节点/步 | MultiPV | 温度 T_r | 失误基率 b_r | 失误上限 L_max | 目标 ACPL |
|---|---|---|---|---|---|---|
| 业5 | 12k | 8 | 0.060 | 0.22 | 0.40 | ~95 |
| 业6 | 30k | 8 | 0.040 | 0.15 | 0.32 | ~70 |
| 业7 | 80k | 7 | 0.025 | 0.10 | 0.25 | ~48 |
| 业8 | 200k | 6 | 0.014 | 0.06 | 0.18 | ~32 |
| 业9 | 600k | 6 | 0.007 | 0.03 | 0.12 | ~20 |

实测校准（`HumanLikePlayerTest`，24 局 × 4 个 ply 采样的 ≥40 个局面，每局面 30 次抽样）：

| 段位 | 平均损失 | 与引擎一选一致率 |
|---|---|---|
| 业5 | 56.9 cp | 32.3% |
| 业6 | 47.6 cp | 42.0% |
| 业7 | 32.4 cp | 51.1% |
| 业8 | 22.9 cp | 62.6% |
| 业9 | 15.1 cp | 70.3% |

**风格特征 φ**
- 进攻型：将军、吃子、过河子数、攻向九宫的着法加分。
- 稳健型：和棋率 D 越高越好，结构完整（士象齐全）加分，冒进减分。
- 陷阱型：着法通往知识库陷阱的 `bait` 局面加分，以及 WDL 方差大且对方唯一应着的局面加分。

**牵引**：从用户 FSRS 卡片里取优先级最高的 20 个局面键，作为“薄弱集合”。如果某候选走完后的规范键属于薄弱集合，或者属于其 2 层以内的前驱，就给它 `β_steer` 加分，前提是 `L_i ≤ 0.05`。

单元测试会在固定局面集合上统计各段位的平均损失与 top-1 一致率，要求随段位单调变化（见 `HumanLikePlayerTest`）。

## 6. 模型四：确定性中文棋理解说器

这一模型不调用任何大模型，只从局面和 PV 中提取特征 → 匹配母题 → 套用模板。

| 母题 | 判定（简述） |
|---|---|
| 先手夺势 | 着法将军或捉子，且对方最佳应着是被动防守；或机动性差 ≥ +6。 |
| 机动性 | 双方合法着数差、车马炮各自的活动格数。 |
| 蹩马腿 / 塞象眼 | 着法落点正好是对方马腿或象眼，使其某条线路失效。 |
| 盘河马 / 卧槽马 / 挂角马 | 马到己方河口（三、七路河沿）/ 对方九宫侧前方卧槽点 / 将侧角点。 |
| 肋道车 / 巡河车 / 过河车 / 霸王车 | 车到 d/f 线 / 己方河沿 / 对方河界以内 / 车与炮或车在同一条线上叠成霸王车。 |
| 空头炮 | 炮与对方将同线，中间无子。 |
| 铁门栓 | 中炮镇中、车占肋道（或底线）叫杀，将无法出宫。 |
| 闷宫 | 炮将军，对方将被己方士象堵死无路可走。 |
| 双车错 | 两车交替在相邻线将军成杀。 |
| 重炮 | 两炮同线，前炮作炮架将军。 |
| 马后炮 | 马控制将的出路，炮以马为架将军。 |
| 天地炮 | 一炮镇中，一炮沉底，牵制中路与底线。 |
| 抽将 | 着法形成将军，同时另一子攻击无根子（含闪击）。 |
| 牵制 | 子力被钉在将/车前，移动即失子或被将。 |
| 弃子抢攻 | 子力净亏损 ≥ 2 兵，而 PV 末评估 ≥ 原评估 - 30。 |
| 弱象 / 缺士 | 象（相）被吃或孤象、单缺士，且对方有车/马攻向该侧。 |

输出 `Explanation(motifs, headline, details)`。`headline` 优先选价值最高的母题（将杀 > 抽将 > 弃子 > 战术 > 子力位置 > 结构）。整段解说由 2~4 句话串成，包括“着法意图 + 引擎结论（胜率变化）+ 后续要点（PV 前 3 步中文）”。

## 7. 模型五：数据管线

```mermaid
flowchart LR
    seed["content/ 种子语料"] --> norm["规范化：UCI/中文 → Move；FEN 校验"]
    pub["公开棋谱：CBL/XQF/PGN（多源回退+缓存）"] --> norm
    norm --> rules["规则校验门：每步 isLegal"]
    rules --> eng["Pikafish 评估：并行进程池，深度/节点预算"]
    eng --> mine["挖掘：陷阱 / 战术题 / 残局关卡 / 转折点"]
    mine --> gate["终检门：非法着=0，引擎复核"]
    gate --> db[("xiangqi_knowledge.db")]
    gate --> report["docs/DATA_REPORT.md"]
```

**语料源（多源回退）**：每个上游源依次尝试 本地缓存目录 → 本机镜像（`~/xq_build/sources`）→ `git clone --depth 1` → GitHub codeload zip → 不可用（仅用种子继续，并在报告中标注）。当前主源为公开仓库 `jxsword/qp-corpus`：
- `CGLemon-PGN`：WXF 41,743 局 + 东萍 99,813 局（ICCS PGN，流式读取，遇非法着截断）→ 开局 DAG 频次与胜负统计；
- `XQF-象棋谱大全`：近代国手名局/大师专集/比赛对局（名局库 + 开局频次）、布局陷阱四集（策展陷阱，引擎复核）、实战中局夺子 150 局与中局妙手 300（战术题，扫描主线寻找“唯一最佳且 ≥150cp”的妙手时刻）、绝对精妙杀局 4000 局（`ccf0` 摆子格式 `.QP`，引擎求解 ≤9 步杀）、实用残局各集（残局关卡）；
- 仓库种子 `content/`（7 大体系开局树、中炮深度树、WXF 主线、中炮分段、黄丹青教程）以最大值合并进 DAG，并保留体系名与 ECO。

**陷阱挖掘算法**：对开局 DAG 中所有人类频次 ≥ `minGames` 的结点 v：
1. 候选诱着 `b`：人类占比 ≥ 8%（或在 业5~7 遭遇率 ≥ 10%），且 `eval(v) - eval(v·b) ≥ 250 cp`（从走 b 的一方看）。
2. 惩罚应着 `r`：在 `v·b` 下用 MultiPV=3 搜索，要求最佳着领先次佳着 ≥ 150 cp（唯一性）。
3. 后续计划：从 `v·b·r` 起取 PV（6~10 步），作为“对方落入后”的变化。
4. 不中招预案：在 v 处取人类最常见的正着 `g`（cpLoss ≤ 30），从 `v·g` 起取引擎 PV，作为“对方不中招”时的平稳计划。
5. 陷阱方向：设陷方是在 v 之前走棋、诱使对手走 b 的一方。**主动陷阱**是用户设陷；**反陷阱**是用户识破，并走 r 惩罚对手。

**通过标准**：所有入库着法都经过 `Position.isLegal` 逐步验证。陷阱/习题/残局的答案必须由 Pikafish 在规定深度复核；不满足阈值的一律丢弃。报告列出各表计数，非法着必须为 0。

## 8. 知识库 Schema（`xiangqi_knowledge.db`，只读，`meta.schema_version = 1`）

DDL 的唯一事实来源是 `tools/data_pipeline/.../KnowledgeDb.kt` 中的 `KnowledgeSchema`；`core-data` 按同一列名读取。着法均为 UCI（`a0..i9`，0 为红方底线），多步着法以空格分隔。

```sql
meta(key, value)   -- schema_version, built_at, engine, nnue_sha256, eval_depth, verify_depth, book_games, quick, sources
systems(id, name, blurb, games, sort)
positions(key PK,                -- 规范 Zobrist（左右镜像取较小者）
          fen,                   -- 规范朝向 FEN
          eval_cp, wdl_w, wdl_d, wdl_l, depth, best, games,
          ply, system_id)
edges(id, from_key, to_key, move,   -- 规范朝向 UCI
      name, eco, games, pct, cp_loss, system_id,
      red_wins, draws, black_wins, source)       -- source = games / seed / games+seed
lines(id, system_id, name, start_fen, moves, chinese, kind,   -- kind: skeleton / preset / seed / course ...
      source, games, parent_id, comments /*JSON 数组，逐步注释*/, preset /*如 "L7|red"*/, explanation)
traps(id, system_id, name, setup, setup_fen, bait, refutation, followup, safe_move, safe_plan,
      trapper /*red|black*/, cp_drop, gap_cp, bait_pct, eval_setup, eval_after,
      freq_l5, freq_l6, freq_l7, freq_l8, freq_l9, explanation, source)
puzzles(id, fen, solution, kind /*tactic|mate|punish*/, themes /*CSV*/, rating, gap_cp, mate, title, source, explanation)
endgames(id, fen, title, category, goal /*win|draw*/, difficulty, eval_cp, mate, pv, source)
games(id, title, event, date, red, black, result, start_fen, moves, system_id, source,
      turning_ply, evals /*CSV，红方视角 cp，长度 = 着数 + 1*/)
course_lessons(id /*C05、C22.2*/, course, seq, chapter, title, subtitle, video_key /*视频文件名编号*/, notes /*讲义 Markdown*/)
course_vars(id, lesson_id, line_id /*→ lines.id，kind=course*/, parent_id, title, start_sec, end_sec /*视频时间段*/, quote, explanation, sort)
```

`course_*` 两表是可选的：旧库没有它们时，`KnowledgeBase.hasCourses = false`，课程入口显示为空，其余功能不受影响。视频文件不入库，App 通过 SAF 选择的文件夹按 `video_key` 匹配本地文件（`CourseVideoMatcher`）。

## 9. 用户库（Room）

`cards`（FSRS 状态 + 局面键 + 期望着法 + 类型 + 来源）、`review_logs`、`repertoire`（自选开局线、备注、预设、剪枝标记）、`user_games`（对局/导入棋谱 + 分析结果）、`mistakes`（错题本）、`daily_stats`（热力日历）、`exams`、`weapons`（从云库收录的着法）。

## 10. 云端与扩展（可降级）
- **ChessDB**：`queryall`/`querypv`，3 秒超时、本地 LRU 缓存；离线或失败时自动回落到本地 Pikafish。
- **BYOK 教练**：OpenAI 兼容 `/v1/chat/completions`，密钥只存在本机加密的 DataStore 里。Prompt 里包含 FEN、中文着法、本地解说器结论和引擎 PV；请求失败时回落到本地解说器。
- **扩展包**：NNUE 与棋谱包通过 URL 下载，先校验 SHA-256，再试加载/解析验证，通过后才启用。

## 11. App 层（`:app`）

```mermaid
flowchart LR
    act["MainActivity<br/>Splash 等待设置加载 · 音量键步进"] --> shell["YiJieAppShell<br/>5 Tab 底栏"]
    act -->|"CompositionLocal"| locals["LocalDataGraph · LocalAppNavigator · LocalGameFeedback"]
    shell --> o["openings/ 开局背谱"]
    shell --> t["traps/ 飞刀实验室"]
    shell --> s["study/ 高速打谱（视频课程 + 打谱复盘）"]
    shell --> p["spar/ 进阶实战"]
    shell --> m["mastery/ 段位成长"]
    o & t & s & p & m -->|"NavRequest"| nav["AppNavigator"]
    nav -->|"切 Tab + 投递请求"| shell
```

- **单一数据入口**：`YiJieApp.graph: DataGraph`（core-data）持有知识库、训练/段位/棋谱仓库、设置、引擎服务、云库、教练、扩展包与导入器。设置是 DataStore 的唯一真源，`AppPreferences` / `MutableFeedbackSettings` 只是只读镜像（主题、记谱字形、坐标、动画、音效、触感、音量键步进），写入一律走 `graph.settings.update`。
- **每个 Tab 一个 ViewModel**（Activity 作用域）：切 Tab 不丢筛选、对局、刷题进度；引擎工作放在 `LaunchedEffect`/`viewModelScope` 里，离开页面或局面变化即取消，主线程不做阻塞调用。
- **跨 Tab 导航**：`NavRequest.Spar(startFen, moves, title, rank, source, referenceLine, examId, userSide)`、`Study(masterGameId | userGameId | startFen+moves, startPly)`、`Trap(trapId)`、`Opening(startFen, moves, lineId)`、`Mastery(section)`。目标 Tab 用 `ConsumeNavRequests(tab)` 消费，同一请求只处理一次。典型链路：陷阱详情 →「开打」陪练 → 赛后「收入错题」(FSRS) →「打谱台复盘」→ 段位考核（`examId` 回写 `MasteryRepository.recordExamGame`）。
- **统一胜率口径**：陪练实时胜率、赛后曲线、复盘徽章都使用 `GameAnalyzer.humanWin`（cp logistic，杀棋饱和），避免引擎 WDL 在业余段位过陡。
- **棋盘套件**（`ui/board`）：Canvas 绘制、拖拽/点选、箭头（主选金、次选青、威胁红）、着法徽章、动画、三套主题纹理；`GameRecord` 负责分支与截断，非法着法一律在规则内核处拒绝。
