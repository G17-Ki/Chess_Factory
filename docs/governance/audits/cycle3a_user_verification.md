# Cycle 3A 红魔 NX809J 真机独立深度验收报告

- **验收角色**：独立「真实棋友验收官」（每日通勤刷 1 分钟的《天天象棋》业5~业7 实战爱好者视角）
- **被测版本**：Cycle 3A（commit `cd5b74d`，干净工作树基线 `61f6dc7`，APK 构建 `2026-12-26 01:22:15`，红魔装包 `2026-12-26 01:24:49`）
- **真机环境**：RedMagic NX809J（`912615210575`，1216×2688，Android 16）
- **验收原则**：全程 **0 业务代码修改、0 本地构建、0 `git commit`**；实拍截屏与 3 张 `/sdcard/Pictures/YiJie/` 原生拉取的 `1080×1560` 海报原图全部归档至 [`./cycle3a_images/`](./cycle3a_images/)。

---

## 一、最终裁定与一句话总结

> **最终裁定（热修复验后更新）：`✅ 复验通过（建议放行）`**（commit `3ec15a3`，APK `2026-12-26 02:45`）
>
> **复验快报**：原初验（`cd5b74d`）拦下的 **2 项 P1（`3A-P1-1` / `3A-P1-2`）+ 2 项 P2（`3A-P2-1` / `3A-P2-2`）+ 3 项顺带 P3（`3A-P3-1` / `3A-P3-2` / `3A-P3-5`）以及创始人实机反馈 `FB-001`（过宫炮 / 仕角炮基本形与简介）** 经红魔 NX809J 全项实拍与双版 `1080×1560` 原图逐像素复核 **5/5 全部一次通过**，全程 **0 崩溃 / 0 ANR**，建议直接签发放行！（详见文末 [第六节：热修 + `FB-001` 定点复验](#六热修--fb-001-定点复验commit-3ec15a3)。）

---

### 初验记录摘要（commit `cd5b74d`，已归档留痕）

> **初验裁定：`⚠️ 需先热修`**（现已全部收口）
>
> **总评**：Cycle 3A 的产品方向极其对路——首页「今日开战台」成功做减法、三档「今日一刀」与 10 秒一雪前耻的通勤微习惯闭环爽感拉满、4 层防污染硬隔离经受住了 48 讲课程与 2,400 局名局库拷打、Tab 5 `0→1→2→3 盘` 渐进体检与双私教口径 + 三主题的完成度都很高，且全程 **0 崩溃、0 ANR**。
>
> 但我们在真机实战中抓出了 **2 个必须先修的 P1 阻塞 Bug**（① 复仇战走对正解后反而触发 FSRS 判错并反写一条新的「白丢一车」假错题卡死首页计数；② 经 Tab 5/首页主力入口「导局抓漏」粘贴导入的对局因 `source="paste"` 漏加白名单，彻底丢失「记为我的对局」认领栏且裸露英文 `· paste`），以及 **2 个肉眼极其显眼的 P2 视觉硬伤**（① `FocusedMiniBoard` 遇到长距离炮/车飞刀把起子落子双双裁出画外；② `1080×1560` 涨棋体检海报右上角朱砂印「大漏↓100%」文字向左右刺穿双边框）。这 4 项均已定位到精准代码行，合计改动不足 30 行，建议 AI 开发团队 **15 分钟极速定点热修**后即刻复验放行！

---

## 二、六大验收维度总览

| 维度 | 核心验收内容 | 结论 | 关键发现 |
| --- | --- | --- | --- |
| **① 首页开战台 & 今日一刀** | 首页减法高度、局部棋盘清晰度、三档确定性轮换、错→对→朱砂印、`1080×1560` 破刀图 | **⚠️ 部分通过（含 `3A-P2-1`）** | 一屏完整露出 6 枚入口+开局体系；三档轮换、破刀朱砂印、破刀海报质感极佳；但长步炮飞刀局部裁剪丢起子留半圈蓝环 |
| **② 昨日大漏复仇闭环** | 摆盘/OCR「收入复仇错题」、Tab 5 错题本中文语义化、`10 秒报仇` 走错/走对消账 | **❌ 存在 P1 阻塞（`3A-P1-1`）** | 摆盘/OCR 收入与 Tab 5 中文标签 100% 干净；但重犯旧错题走对 `兵三进一` 盖章后反而反写一条新「白丢一车」错题回队列，计数卡死 |
| **③ 防污染硬隔离 & 显性认领** | 48 讲课程/2400 名局零污染、外部导入显性认领持久化、`0→1→2→3 盘` 渐进演进 | **❌ 存在 P1 阻塞（`3A-P1-2`）** | 课程与名局库硬隔离 100% 达标；`全能导入(import)` 认领+冷重启持久化+`0→1→2→3 盘` 完美；但主力入口「导局抓漏」粘贴(`paste`) 漏白名单导致认领栏消失 |
| **④ 涨棋体检卡 & 专治 & 双主题海报** | 4 项指标、6 大弱点桶、`3 分钟专治（6 题）` 实操、宣纸 & 胡桃木 `1080×1560` 海报 | **⚠️ 部分通过（含 `3A-P2-2`）** | 体检卡与 `3 分钟专治`（真实错题+战术库丝滑切换）体验上佳；但 2 张体检海报右上角朱砂印 `大漏↓100%` 文字双边溢出红框 |
| **⑤ 三主题 · 双私教 · Pro · 零回归** | 胡桃木/宣纸/墨玉三主题、直白/沉稳双口径、Pro `ACPL/n=3`、48/48 视频 & OCR | **✅ 通过** | 三主题对比度全部锐利高级；双私教口径自然不尬；Pro `ACPL 166→9, n=3` 精准；48/48 本地视频与 382ms 离线 OCR 零回归 |
| **⑥ 稳定性 · 清理 · 真机复位** | `logcat`/`crash`/`dropbox` 零崩溃、清理临时测试局、恢复胡桃木+标准+直白首页 | **✅ 通过** | 全程 **0 Crash / 0 ANR**；4 盘临时测试对局与 `/sdcard` 临时文件已删净，真机已完整复位至默认状态 |

---

## 三、问题清单与精准修复指引（按严重度排序）

### 【P1 阻塞 · 2 项】必须热修后再放行

#### 1. `3A-P1-1`：`RevengeDuelPane` 复仇走对正解后反被 FSRS 判错，并在错题本反写一条新的「白丢一车」假错题

- **真实棋友体感**：我点首页「实战第 5 手 · `兵七进一` 白丢一车 → 10 秒报仇」，先试走错招被拦截，再老老实实走出 `RevengeDuelPane` 要求的正解 **`兵三进一`**——棋盘华丽地盖上朱砂大印 **`一雪前耻 · 复仇成功`**，文案明确写着 *「正解正是『兵三进一』· 已从复仇队列消账」*。结果点返回首页一看，`昨日大漏复仇(4)` 纹丝不动还是 `4`！切进 Tab 5 错题本一看当场裂开：**系统刚刚新建了一条 `白丢一车 · 你走 兵三进一 · 正解 相七进五` 的新错题，反过来骂我刚走的正解是白丢一车！**
- **实证截图**：
  | 复仇走对盖章「一雪前耻」并宣告消账 | 切错题本后反而多出一条骂正解的新错题 |
  | :---: | :---: |
  | ![RevengeDuelPane 走对兵三进一盖章](./cycle3a_images/12_revenge_duel_seal.png) | ![反写假错题实锤](./cycle3a_images/13_bug_p1_1_false_mistake_written.png) |
- **代码根因定位**：
  - [`DailyDuelPane.kt:163-180`](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/screens/openings/DailyDuelPane.kt#L163-L180)：界面判定接受 `reviewItem?.accepted.orEmpty() + bestMove.uci`，命中后虽然标记了 `markMistakeResolved`，但第 179 行调用 `model.graph.training.submit(item, move.uci, latency, retries, usedHint)` **未传 `engineAccepted = true`**。
  - [`TrainingRepository.kt:264-281,297-309`](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/core-data/src/main/kotlin/com/yijie/xiangqi/data/user/TrainingRepository.kt#L264-L281) 与 `ReviewScheduler.kt:106`：当同一局面重犯（`重犯×3`）刷新了 `MistakeEntity.best`（`兵三进一`），而早期生成的关联 `CardEntity.expectedMove` 仍保留旧引擎着法（`相七进五`）时，`move.uci !in item.accepted && !engineAccepted` 会把用户的正确复仇判成 `o.correct = false`，触发 `TrainingRepository.submit()` 反向写入一条新的 `origin = "review"` 错题。
- **建议修复（< 10 行）**：
  1. 在 `DailyDuelPane.kt:179` 调用 `training.submit(...)` 时显式传入 `engineAccepted = true`（因前端已校验该步命中 `accepted + bestMove.uci`）；
  2. 在 `TrainingRepository.recordMistake()` 更新已有错题的 `best` 时同步刷新关联 `CardEntity.expectedMove`（并在 `mistakeReviewItem()` 将 `mistake.best` 并入 `accepted` 集合）。

#### 2. `3A-P1-2`：经「导局抓漏（`ImportHubSheet`）」粘贴文本导入的对局，彻底缺失「记为我的对局」认领栏且副标题裸露英文 `· paste`

- **真实棋友体感**：新用户进 Tab 5 空白态，看到引导 *「导一盘外部棋谱认领执方，立刻帮你揪出失分病根」*，顺手点按钮 **`导局抓漏`**，把《天天象棋》UBB 棋谱粘进文本框点 **`一键抓漏复盘`**。复盘 2 秒跑完非常爽，但翻遍整张复盘报告**根本找不到「记为我的对局（执红/执黑）· 确认记入」按钮**，副标题还赤裸裸挂着英文 `· paste`！用户只能干瞪眼看着 Tab 5 永远停在 0 盘空白态——只有绕道进很深的「高速打谱 → 课程 → 全能导入 → 粘贴文本」才能认领。
- **A/B 对照实证（同一段 UBB 棋谱）**：
  | 主力入口「导局抓漏」粘贴（`source="paste"`）缺失认领栏 | 绕道「全能导入」（`source="import"`）认领栏正常出现 |
  | :---: | :---: |
  | ![粘贴导入丢失认领栏与裸露paste](./cycle3a_images/19_bug_p1_2_paste_missing_claim.png) | ![全能导入正常显性认领](./cycle3a_images/20_import_claim_confirmed.png) |
- **代码根因定位**：
  - [`ImportHubSheet.kt:349`](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/screens/study/ImportHubSheet.kt#L349)：`一键抓漏复盘` 传入 `source = "paste"`；
  - [`Entities.kt:23-26`](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/core-data/src/main/kotlin/com/yijie/xiangqi/data/user/Entities.kt#L23-L26)：`PersonalGameSources.ALL = setOf("sparring", "exam", "import", "clipboard", "share_link", "file")` **漏掉了 `"paste"`**，导致 `StudyGame.canClaimAsMine` 返回 `false`、`StudyPanels.kt:331` 直接隐藏认领栏；
  - [`StudyGame.kt:235-242`](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/screens/study/StudyGame.kt#L235-L242)：`sourceLabel()` 也漏了 `"paste"` 映射，导致界面显示 raw 英文 `paste`。（而单测只覆盖了 `"import"/"clipboard"/"share_link"`，恰好漏测了 `"paste"`。）
- **建议修复（3 行）**：
  - 将 `"paste"` 加入 `PersonalGameSources.ALL`（并补充单测），同时在 `StudyGame.sourceLabel()` 增加 `"paste" -> "粘贴导入"`。

---

### 【P2 视觉硬伤 · 2 项】强烈建议同轮顺手清账

#### 3. `3A-P2-1`：`FocusedMiniBoard` 遇长距离炮/车飞刀（跨度 > 6 格）时居中裁剪反而把起子与落子双双裁出画外

- **真实棋友体感**：象棋里最常见的飞刀就是「炮打底相 / 沉底车抽将」这类长跨度招法。现在 `FocusedMiniBoard` 用 6×6 固定窗口取起止点中点裁剪：
  - 在 `业3~4` 今日一刀（`两头蛇 · 贪吃炮9进4`）里，左下角居然只露出一小段**悬空半圈蓝环**，真正的黑炮已经被裁出棋盘下沿；
  - 在摆盘复仇战（`炮3进7`，跨度 8 行）里，中点裁剪更直接把**起子黑炮与落子红相双双裁出画外**，首页局部小盘只剩一片空荡荡的楚河汉界，一眼完全看不出考什么！
- **实证截图**：
  | `业3~4` 裁掉黑炮仅剩左下角半圈蓝环 | 摆盘复仇 `炮3进7` 起子与落子双双出界 |
  | :---: | :---: |
  | ![业3~4局部盘左下角半圈蓝环](./cycle3a_images/02_daily_trap_l34_crop_issue.png) | ![炮3进7起子落子均裁出画外](./cycle3a_images/14_bug_p2_1_long_cannon_cropped.png) |
- **精准定位**：[`FocusedMiniBoard.kt:50-77,178-190`](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/board/FocusedMiniBoard.kt#L50-L77)
- **建议修复**：当单步跨度 > 5 行/列时，不再盲目对中点居中，而是**优先保证目标区（`to`）+ 关键起子（`from`）至少一端完整入画**（可按需将窗口放宽到 7×7 或贴近攻击落点侧），且 `highlightSquare` 在窗口外时严禁绘制残缺半环。

#### 4. `3A-P2-2`：`1080×1560` 涨棋体检战报图右上角朱砂方印遇 3 位数降幅（`大漏↓100%`）文字刺穿左右双边框

- **真实棋友体感**：两张体检海报整体配色、水墨曲线、三阶段条都很高级，但一眼扫到右上角最显眼的朱砂印章时立刻破功——**「大」字和「%」号硬生生压过并冲出了红色双边框**（宣纸版与胡桃木金漆版双双复现），棋友发朋友圈前一眼就能看出排版穿帮。
- **实机拉取原图实证（`1080×1560`）**：
  | 宣纸古韵版（右上角「大漏↓100%」溢出红框） | 胡桃木金漆版（同样左右溢出红框） |
  | :---: | :---: |
  | ![宣纸体检海报印章溢出](./cycle3a_images/26_poster_growth_paper_1080x1560.png) | ![胡桃木体检海报印章溢出](./cycle3a_images/27_poster_growth_walnut_1080x1560.png) |
- **精准定位**：[`SharePosterRenderer.kt:289-321`](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/share/SharePosterRenderer.kt#L289-L321) 与 [`SharePosterModels.kt:304`](file:///home/gaoyq/.paseo/worktrees/0nfig02o/round-bumblebee/app/src/main/kotlin/com/yijie/xiangqi/ui/share/SharePosterModels.kt#L304)——`sealW = 172f`，`sealMain` 仅写死 `if (length <= 3) 44f else 32f`，漏了标题区已有的 `while (measureText > sealW - 28f)` 自适应缩字循环。
- **建议修复（3 行）**：在 `canvas.drawText(payload.sealTitle, ...)` 前加上 `while (sealMain.textSize > 20f && sealMain.measureText(payload.sealTitle) > sealW - 28f) sealMain.textSize -= 2f`。

---

### 【P3 体验打磨 · 5 项】不阻塞放行，可随手优化

1. **`3A-P3-1`（局部盘短步红箭头压字）**：首页 `FocusedMiniBoard` 1 格短步吃子（如 `兵七进一` 吃卒）时，因局部盘棋子直径达 `0.88 * cell`，红箭头尖端轻微侵入目标棋子「卒」字下半部（见 [`01_home_battle_deck.png`](./cycle3a_images/01_home_battle_deck.png)）。建议按棋子半径微调局部盘箭头终点回缩量。
2. **`3A-P3-2`（首页「今日一刀」标题过早单行截断）**：`业3~4`、`业5~6`、`业7+` 三档标题均在 9~10 字处省略（如 `两头蛇对进右马转卒底…`），最核心的 `· 贪吃XXX` 全被截掉；尤其「排雷反杀」模式副标题不重复招法名，卡片上看不到考哪步（见 [`02_daily_trap_l34_crop_issue.png`](./cycle3a_images/02_daily_trap_l34_crop_issue.png)、[`04_daily_trap_l7plus.png`](./cycle3a_images/04_daily_trap_l7plus.png)）。建议允许 2 行或精简开局前缀。
3. **`3A-P3-3`（破刀结算条孤字换行 & 破刀图标题拆词）**：今日一刀答对后结算绿字出现孤字换行（`今日已破！关键招「马6退8」一击命\n中`），破刀图长标题将 `贪吃` 拆行（`贪\n吃兵三进一`）（见 [`06_daily_trap_solved_seal.png`](./cycle3a_images/06_daily_trap_solved_seal.png)、[`08_poster_daily_strike_1080x1560.png`](./cycle3a_images/08_poster_daily_strike_1080x1560.png)）。
4. **`3A-P3-4`（`ImportHubSheet` 唤起软键盘后主按钮需上滑露全）**：在「导局抓漏」粘贴较长 UBB 文本后，软键盘把「一键抓漏复盘」推到视口下方，用户需在弹窗内手动上滑才看得到按钮；另 `BoardEditorScreen` 命中飞刀后「收入复仇错题」在破招卡下方需轻滑露全（见 [`09_editor_save_revenge.png`](./cycle3a_images/09_editor_save_revenge.png)）。
5. **`3A-P3-5`（体检海报单弱点卡片下半部留白偏大）**：当仅命中最突出 1 个弱点（TOP 1）时，「头号弱点与专治处方」卡片因固定预留 3 行高度，下半部空出约 140px 空白，且折线图起点 `46%` 数字紧贴折线（见 [`26_poster_growth_paper_1080x1560.png`](./cycle3a_images/26_poster_growth_paper_1080x1560.png)）。

---

## 四、六大维度详细实测记录与实证图集

### 维度 ①：首页「今日开战台」减法体感 &「今日一刀」三档与破刀图

- **一屏减法体感**：**优秀**。旧 `TodayPlanCard` 原地替换为「今日开战台」后，红魔 1216×2688 首屏内**一次性完整露出「开战台 + 4 枚微胶囊进度 + 6 枚核心功能入口 + 下方开局体系首条」**，零臃肿压迫感，通勤打开 1 秒就能知道点哪里。
- **三档确定性轮换**：实测切换 `业3~4`（两头蛇 ★★★ 排雷反杀）→ `业5~6`（中炮七路马 ★★★ 设伏痛击）→ `业7+`（对兵转兵底炮 ★★★★★ 排雷反杀），每档局面、难度星级与攻守角色均稳定独立且互不撞车。
- **走错→走对→朱砂印→破刀图全链路**：在 `业5~6` 档故意走错 `卒9进1`，立刻出现红箭头与大白话私教纠偏；走出关键杀招 `马6退8` 后，朱砂印 **`今日已破 · 业5~6 · 设伏`** 自动避让棋盘杀子位置，质感高级克制；首页同步点亮 **`今日一刀 ✓`**、绿金箭头、**`已点亮今日`**，底部 **`晒今日破刀图` + `重练`** 双键完整无裁切；实机拉取 `1080×1560` 破刀图（[`08_poster_daily_strike_1080x1560.png`](./cycle3a_images/08_poster_daily_strike_1080x1560.png)）构图、棋盘标注、招法箭头与宣纸肌理均达朋友圈可直发水准。

| 首页开战台一屏全览 | `业5~6` 设伏档位 | `业7+` 排雷档位 |
| :---: | :---: | :---: |
| ![首页开战台](./cycle3a_images/01_home_battle_deck.png) | ![业5~6今日一刀](./cycle3a_images/03_daily_trap_l56.png) | ![业7+今日一刀](./cycle3a_images/04_daily_trap_l7plus.png) |

| 故意走错拦截 | 走对 `马6退8` 朱砂印 | 首页点亮 `今日一刀 ✓` | 实机拉取 `1080×1560` 破刀图 |
| :---: | :---: | :---: | :---: |
| ![走错拦截](./cycle3a_images/05_daily_trap_wrong.png) | ![今日已破朱砂印](./cycle3a_images/06_daily_trap_solved_seal.png) | ![首页已点亮](./cycle3a_images/07_home_daily_trap_solved.png) | ![今日破刀海报](./cycle3a_images/08_poster_daily_strike_1080x1560.png) |

---

### 维度 ②：昨日大漏复仇闭环 & OCR/摆盘导入（抓获 `3A-P1-1`、`3A-P2-1`）

- **摆盘查飞刀 & 截屏识盘一键收入**：
  - 摆盘走出 5 步野路子命中 `炮3进7`，点击 **`收入复仇错题`** → 变为 `✓ 已收入` + Toast `已收入首页「昨日大漏复仇战」`，首页计数 `2 → 3`；
  - 通过 `ACTION_SEND` 传入真机截图经离线 OCR（**382ms**，顺手验证 Cycle 2C 识盘零回归）查出破招 `炮五退二` → 点 **`收入复仇错题`**，首页计数 `3 → 4`。
- **Tab 5 错题本文案语义化**：切入 Tab 5 错题本核查，两条新增记录清晰显示 **`截屏识盘 · 复仇 / 截屏识盘复仇局面`** 与 **`摆盘录入 · 复仇 / 摆盘录入复仇局面`**，**彻底清零 `"你走 "` 裸占位符**。
- **`10 秒报仇` 实测**：
  - 对「摆盘破招复仇战」（首次录入，卡片与错题一致）走对 `炮3进7`：朱砂印 **`一雪前耻 · 复仇成功`** 丝滑避让左上角，返回首页 `昨日大漏复仇(4) → (3)` 正常消账并自动轮换出下一条「识盘复仇」；
  - 对「实战第 5 手（重犯×3）」走对 `兵三进一`：**稳定复现 P1 阻塞 Bug `3A-P1-1`**（详见第三节）。

| 摆盘收入复仇错题 | 截屏识盘 382ms + 收入复仇 | Tab 5 错题本中文语义化 | 摆盘复仇正常消账(4→3) |
| :---: | :---: | :---: | :---: |
| ![摆盘收入复仇](./cycle3a_images/09_editor_save_revenge.png) | ![OCR收入复仇](./cycle3a_images/10_ocr_save_revenge.png) | ![错题本无你走占位](./cycle3a_images/11_tab5_mistakes_clean_labels.png) | ![摆盘复仇消账轮换](./cycle3a_images/15_editor_revenge_resolved.png) |

---

### 维度 ③：防污染硬隔离 & 显性认领 & `0→1→2→3 盘` 渐进演进（抓获 `3A-P1-2`）

- **4 层防污染硬隔离（100% PASS）**：
  - **48 讲课程隔离**：核实课程列表 **`视频可播放 48/48 讲`**（离线本地视频零回归），打开第 09 讲跑完 Pikafish 全盘复盘（红 98% / 黑 96%），确认复盘报告中**零「记为我的对局」入口**；
  - **2,400 局名局库隔离**：打开《1956 年全国象棋锦标赛 保定邓裕如 vs 哈尔滨王嘉良》跑完复盘，确认**零「记为我的对局」入口**；
  - **未认领外部导入隔离**：导入 `3ATest1` 并跑完复盘但**不点认领**，切 Tab 5 确认依然保持 `0 盘 (EMPTY)`，零误污染。
- **显性认领 + 冷重启持久化 + `0→1→2→3 盘` 演进**：
  - 经「高速打谱 → 课程 → 全能导入」（`source="import"`）导入 `3ATest1_Imp`（46%，含大漏）、`3ATest2_Imp`（中局稳健）、`3ATest3_Imp`（98% 零漏），逐局显性点击 **`确认记入`**，并在第 1 局认领后执行 `am force-stop` 冷重启验证数据库持久化 100% 生效；
  - Tab 5 精准呈现 4 阶段平滑演进：`EMPTY (0 盘)` → `EARLY (首检 · 1 盘 · 差 2 盘看走势)` → `EARLY (首检 · 2 盘 · 差 1 盘看走势)` → `READY (近 3 盘实战 · 大漏 ↓100% · 1.0 → 0.0 · 第2→5回 (+3) · 46% → 98% 走势曲线)`！
  - 但经主力入口「导局抓漏」粘贴导入时触发 **`3A-P1-2`**（详见第三节）。

| 48 讲视频全绿 | 课程复盘零认领入口 | 名局库复盘零认领入口 |
| :---: | :---: | :---: |
| ![48/48本地视频](./cycle3a_images/17_course_list_48_of_48.png) | ![课程零污染](./cycle3a_images/16_course_no_claim.png) | ![名局零污染](./cycle3a_images/18_master_game_no_claim.png) |

| `0 盘 (EMPTY)` | `1 盘 (EARLY · 冷重启验证)` | `2 盘 (EARLY · 差1盘)` | `3 盘 (READY · 走势解锁)` |
| :---: | :---: | :---: | :---: |
| ![Tab5空态](./cycle3a_images/21_tab5_stage_empty.png) | ![Tab5首检1盘](./cycle3a_images/22_tab5_stage_early_1.png) | ![Tab5首检2盘](./cycle3a_images/23_tab5_stage_early_2.png) | ![Tab5满3盘READY](./cycle3a_images/24_tab5_stage_ready_3.png) |

---

### 维度 ④：涨棋体检卡 + `3 分钟专治（6 题）` + 双主题 `1080×1560` 体检海报

- **4 大核心指标与 6 大弱点桶**：Tab 5 满 3 盘后完整展示 `场均大漏 (1.0 → 0.0 / ↓100%)`、`开局存活深度 (第2→5回 (+3))`、`近期精准度走势 (46% → 98%)` 与 `失分阶段分布 (开局 100% · 中局 0% · 残局 0%)`，并准确归因至 6 大弱点桶中的 **`防不住抽将 / 一子双捉`**。
- **`3 分钟专治「防抽将双捉」（6 题）` 实操**：一键拉起专治训练，第 1 题先出个人未解错题（提示起子高亮正常），第 2/3 题无缝衔接本地战术库真实抽将/双捉题（`D022`、`A090`），无空屏、无死循环、无报错，随时可「结束」返回。
- **双主题 `1080×1560` 体检海报**：通过「晒体检图」分别保存宣纸古韵与胡桃木金漆双版本至 `/sdcard/Pictures/YiJie/` 并原图拉取核验，尺寸均为严格 `1080×1560`；除右上角朱砂印文字溢出（`3A-P2-2`）及单弱点底部留白略大（`3A-P3-5`）外，整体视觉高级感与数据可读性极佳。

![3分钟专治第2题战术题](./cycle3a_images/25_remedial_drill_q2_tactics.png)

---

### 维度 ⑤：Pro 模式 `ACPL` & 双私教口径 & 三主题全景适配

- **Pro 模式指标**：开启「专业棋手 Pro」后，Tab 5 体检卡自动追加 **`（ACPL 166 → 9，n=3）`**、**`46% → 98% · ACPL 166→9`** 与开局体系归属 **`开局存活 · 中炮开局体系`**；切回标准私教模式立刻隐藏术语，回归大白话零压力视图。
- **双私教口径实测对比**：
  - **直白实战派**：*「进步肉眼可见！近期场均大漏直降 100%（1.0 → 0.0 次/局），下一步死磕『防抽将双捉』还能再涨一档！」* / *「对手一步抽将或双捉你就顾此失彼，落子前先扫一眼老将和无根大子。」*
  - **沉稳名师派**：*「近 2 盘稳定性显著提升，场均大漏下降 100%（1.0 → 0.0 次/局）；若进一步补强『防抽将双捉』，涨棋节奏会更顺。（ACPL 166 → 9，n=3）」* / *「面对抽将、牵制与一子双捉时应对偏急，建议先核查将帅与大子的联动关系。」*
- **胡桃木 / 宣纸古韵 / 墨玉暗夜护眼三主题**：在首页开战台、复仇实战盘、Tab 5 体检卡三处抽查，浅色宣纸朱砂 CTA 锐利通透，深色墨玉薄荷绿与暖珊瑚红按钮文字对比度均无发灰发糊现象。

| Pro `ACPL` + 沉稳名师派 | 宣纸古韵 · 首页开战台 | 宣纸古韵 · Tab 5 体检 | 墨玉暗夜 · 首页开战台 | 墨玉暗夜 · Tab 5 体检 |
| :---: | :---: | :---: | :---: | :---: |
| ![Pro+沉稳名师](./cycle3a_images/28_tab5_pro_calm_acpl.png) | ![宣纸首页](./cycle3a_images/29_theme_paper_home.png) | ![宣纸Tab5](./cycle3a_images/30_theme_paper_tab5.png) | ![墨玉首页](./cycle3a_images/31_theme_jade_home.png) | ![墨玉Tab5](./cycle3a_images/32_theme_jade_tab5.png) |

---

### 维度 ⑥：零崩溃审计、测试数据清理与真机复位

- **崩溃与 ANR 审计**：
  - `logcat -d -s AndroidRuntime:E *:F`（过滤 `yijie|FATAL|Exception`）：**0 条**；
  - `logcat -b crash -d`（过滤 `yijie`）：**0 条**；
  - `dumpsys dropbox | grep data_app_crash`：最近一条无关系统记录为 `2026-12-25 19:14:05`（早于 Cycle 3A 装包 > 6 小时），Cycle 3A 全程 **0 崩溃、0 ANR**。
- **清理与复位**：已通过 UI 删除全部 4 盘临时导入测试局（`3ATest1` / `3ATest1_Imp` / `3ATest2_Imp` / `3ATest3_Imp`），清除 `/sdcard/sc3a.png`、`/sdcard/ui3a.xml` 与 `/sdcard/Pictures/YiJie3ATest` 测试图，并将真机完整恢复至 **经典胡桃木 + 标准私教模式 + 直白实战派 + 开局背谱首页**（见 [`33_final_restored_home.png`](./cycle3a_images/33_final_restored_home.png)）。

![验毕复位经典胡桃木首页](./cycle3a_images/33_final_restored_home.png)

---

## 五、热修清单（建议 15 分钟极速收口后复验）

| 优先级 | 编号 | 文件与行号 | 一句话修复动作 |
| :---: | :---: | --- | --- |
| **P1** | `3A-P1-1` | `DailyDuelPane.kt:179` & `TrainingRepository.kt:264-281` | `RevengeDuelPane` 走对后调用 `training.submit(...)` 必传 `engineAccepted = true`，并在更新重犯 `best` 时同步更新关联 `CardEntity.expectedMove` |
| **P1** | `3A-P1-2` | `Entities.kt:24` & `StudyGame.kt:235-242` | 将 `"paste"` 加入 `PersonalGameSources.ALL` 并补映射 `"paste" -> "粘贴导入"`（顺补单测） |
| **P2** | `3A-P2-1` | `FocusedMiniBoard.kt:50-77,178-190` | 长步跨度（>5 格）裁剪窗口以主落点/起子为锚点，不再盲取中点导致双方出界；窗外禁画残缺高亮环 |
| **P2** | `3A-P2-2` | `SharePosterRenderer.kt:311-319` | 朱砂方印主标题增加 `while (measureText > sealW - 28f)` 自适应缩字循环，根治 `大漏↓100%` 冲破红框 |
| **P3** | `3A-P3-1~5` | `FocusedMiniBoard.kt` / `DailyBattleDeck.kt` / `SharePosterRenderer.kt` | 视排期顺手微调短步箭头回缩、今日一刀标题 2 行显示与单弱点海报自适应卡片高度 |

---

## 六、热修 + `FB-001` 定点复验（commit `3ec15a3`）

- **复验版本**：commit `3ec15a3`（`app/build/outputs/apk/debug/app-debug.apk` 构建 `2026-12-26 02:45`，红魔装包 `lastUpdateTime=2026-12-26 02:45:22`）
- **复验纪律**：全程 **0 业务代码修改、0 构建、0 `git commit`**；所有新实拍截屏与双版 `1080×1560` 原生拉取海报归档于 [`./cycle3a_images/`](./cycle3a_images/)（编号 `34~45`）。

### 5 项定点复验逐项裁定

| 序号 | 复验项 | 真机实测结果 | 裁定 |
| :---: | --- | --- | :---: |
| **1** | **`3A-P1-1` 复仇消账与防反写** | 在首页对原触发场景（`实战第5手 · 重犯×4 · 兵七进一`）点 `10 秒报仇` 走出正解 `兵三进一` 盖印「一雪前耻」；Tab 5 错题本未解总数严格 **4 → 3**、该重犯条目彻底清零、**零反写任何假错题**；首页同步扣减至 `昨日大漏复仇(2)` 并自然轮换至下一条「截屏识盘复仇战」。 | **✅ PASS** |
| **2** | **`3A-P1-2` 主力粘贴导入认领** | 从首页/Tab 5「导局抓漏（`ImportHubSheet`）」直接粘贴 `3ARev1/2/3` 三盘 UBB 点 `一键抓漏复盘`：顶栏副标题与「我的棋谱」均显示中文 **`粘贴导入`**（零裸露 `paste`）；复盘报告完整呈现 **`记为我的对局（执红）` · `确认记入`**；点击认领后实时并入 Tab 5 涨棋体检（`首检 · 1 盘 → 近 3 盘实战 · 场均大漏 ↓100%`）。 | **✅ PASS** |
| **3** | **`3A-P2-1` + `P3-1 / P3-2` 局部小盘与标题** | ① `业3~4` 长跨度飞刀 `贪吃炮9进4` 中左下角黑炮完整入画并套满清晰蓝环，彻底消灭残缺半环；② `兵七进一` 1 格短距吃子红箭头止于目标「卒」字外沿零压字；③ 三档「今日一刀」标题全部升级 2 行展示，关键招法名（`贪吃炮9进4` / `贪吃兵三进一` / `贪吃炮五平九`）100% 完整无截断。 | **✅ PASS** |
| **4** | **`3A-P2-2` + `P3-5` 双版 `1080×1560` 体检海报** | 在 `大漏↓100%`（3 位数降幅）场景下分别保存并 `adb pull` **宣纸古韵** 与 **胡桃木金漆** `1080×1560` 原图：右上角朱砂方印 **`大漏↓100%`** 自动缩字居中、完整落于红双边框内**零冲框**；折线起点 `48%` 移至圆点下方零压线；单弱点「头号弱点与专治处方」卡片底部留白紧凑均衡。 | **✅ PASS** |
| **5** | **`FB-001` 过宫炮 / 仕角炮开局体系与第 3 讲** | 首页「开局体系」核验：`仕角炮（士角炮）` 简介已纠正为 **`红方炮二平四（或炮八平六）走仕角，含蓄灵活，可转中炮、进马等多种计划。`**（零 `炮八进四`）；点进 **`过宫炮`** 课程首条 = `第03讲 · 过宫炮基本形 · 炮二平六`；点进 **`仕角炮`** 课程首条 = `第03讲 · 仕角炮基本形 · 炮二平四`；第 3 讲《布局的四大体系》内 `1. 过宫炮基本形（1:25）` 与 `2. 仕角炮基本形（1:32）` 100% 一致。 | **✅ PASS** |

### 关键修复实证对照图集

#### ① `3A-P1-1`（零反写假错题 & 首页正常消账）与 `3A-P1-2`（主力粘贴导入认领 & 中文 `粘贴导入`）

| 复仇后错题本严格减至 3 且零假错题 | 首页消账并轮换至「识盘复仇」 | 粘贴导入正常出认领栏与中文副标题 | 我的棋谱显示「粘贴导入」 |
| :---: | :---: | :---: | :---: |
| ![3A-P1-1错题本零反写](./cycle3a_images/34_reverify_p1_1_revenge_resolved_mistakes.png) | ![3A-P1-1首页消账](./cycle3a_images/35_reverify_p1_1_home_decremented.png) | ![3A-P1-2粘贴导入认领栏](./cycle3a_images/36_reverify_p1_2_paste_claim_card.png) | ![3A-P1-2我的棋谱粘贴导入](./cycle3a_images/37_reverify_p1_2_my_games_chinese_label.png) |

#### ② `3A-P2-1` / `P3-1` / `P3-2`（局部小盘 & 2 行标题）与 `3A-P2-2` / `P3-5`（双版 `1080×1560` 体检海报零冲框）

| `业3~4` 黑炮完整入画 + 2 行全标题 | 1 格短距吃子箭头零压「卒」字 | 宣纸版 `1080×1560` 印章零冲框 | 胡桃木版 `1080×1560` 印章零冲框 |
| :---: | :---: | :---: | :---: |
| ![业3~4局部小盘与标题修复](./cycle3a_images/38_reverify_p2_1_l34_mini_board_fixed.png) | ![短距箭头不压字](./cycle3a_images/39_reverify_p3_1_short_arrow_fixed.png) | ![宣纸体检海报修复原图](./cycle3a_images/40_reverify_p2_2_poster_paper_fixed_1080x1560.png) | ![胡桃木体检海报修复原图](./cycle3a_images/41_reverify_p2_2_poster_walnut_fixed_1080x1560.png) |

#### ③ `FB-001`（开局体系简介 + 过宫炮/仕角炮课程首条 + 第 3 讲一致性）

| 开局体系简介纠错（零 `炮八进四`） | 过宫炮首条 = `炮二平六` | 仕角炮首条 = `炮二平四` | 第 3 讲《布局的四大体系》一致 |
| :---: | :---: | :---: | :---: |
| ![FB-001体系简介](./cycle3a_images/42_reverify_fb001_systems_list.png) | ![FB-001过宫炮基本形](./cycle3a_images/43_reverify_fb001_guogong_first.png) | ![FB-001仕角炮基本形](./cycle3a_images/44_reverify_fb001_shijiao_first.png) | ![FB-001第3讲一致](./cycle3a_images/45_reverify_fb001_lesson03.png) |

### 复验稳定性与真机复位确认

- **崩溃审计**：`logcat -d -s AndroidRuntime:E *:F`、`logcat -b crash -d` 与 `dumpsys dropbox` 在 `3ec15a3` 装包（`2026-12-26 02:45:22`）后均为 **0 崩溃、0 ANR**。
- **清理与复位**：已删除复验期间全部 3 盘临时导入局（`3ARev1 / 3ARev2 / 3ARev3`）及 `/sdcard/sc3r.png`、`/sdcard/ui3r.xml`，红魔真机已恢复至默认 **经典胡桃木 + 标准私教模式 + 直白实战派 + 开局背谱首页**。
- **最终签发结论**：**`✅ 复验通过，建议放行 Cycle 3A（3ec15a3）！`**

