# Cycle 4B 高放权 AI 开发任务书（已签发 · `DEC-015`）

> 决策依据：`DEC-015`（创始人实机反馈 `FB-004`：每一讲「全讲变招树全局默写」）
> 规格依据：`docs/governance/proposals/cycle4b_lesson_tree_quiz_spec.md`（`SPEC-CYCLE4B-TREE-QUIZ`）
> 代码基线：`b065bd3`（`v0.1.0-beta.3`）｜目标版本：`versionCode = 4` / `versionName = "0.1.0-beta.4"`

```markdown
## 1. 我们要打赢什么（痛点 & 理想体感）
创始人实测 `v0.1.0-beta.3` 给出直击命门的一手反馈（`FB-004`）并拍板 `DEC-015`：现在学完黄丹青一讲去默写，只能先锁死某一条变招单线背诵；同一局面本讲明明有 2~3 路有效变招，棋友走了另一路竟被判「走错」，既违背真实下棋逻辑，也让人没法酣畅淋漓地把整讲全变招一口气默通。

改完后，必须交付以下「私教陪练级」体感（参考 Chessable MoveTrainer 变例树练谱，并结合象棋名师课程做降维打磨）：
1. **单讲直达「全讲全局默写」（执红 / 执黑可选）**：在单讲通关工作台（`CourseLessonDetailPane`）醒目提供 **「全讲全局默写」** 入口，以本讲全部变招合并前缀树开考（保留单变快速默写；`C02` 0 变例纯原理讲不展示默写按钮）。注意全库实查真实边界：`C03` 含 4 条仅红方走 1 步的演示变例，执黑开考时自动过滤仅考有黑方应着的 9 变并轻提示 `已略 4 条红方单步演示`，其余 46 讲红黑均 100% 全量可考；底层按 `startFen` 分组兼容未来大境象棋残局/中局多局面讲次。
2. **我方遇多变招 → 自动识别、绝不误判走错**：轮到棋友落子，只要命中本讲当前局面的任意课内分支即顺畅承接推进，绝不判错；只有走出本讲之外的招法才判错并仅绘 **1 条** 推荐未默分支提示箭头（优先正着/激斗/均势，后提示反例）。**关键镜像铁律**：全库树内有 46 处左右镜像代表完全不同的真变招（如顺炮 vs 列炮、屏风马 vs 反宫马），匹配必须严格精确 UCI、严禁全局折叠；仅在 `ply == 0` 对称初始盘面走出课程对称侧时给不计错的善意方位提示。
3. **对手遇多变招 → 优先走未默应法 + 1 键直跳最近未默分叉口**：轮到对手走棋时，确定性优先选本轮尚未默通的分支（按原课序号最小优先；妥善处理全库 76 处“分叉下直接叶子”的平滑收官）。每默通 1 变，立即同步累计 `本轮已默通 k/M 变` 并持久化到 `Settings.learnedCourseVars`（集齐本讲全 N/N 自动点亮 `watchedLessons`），并弹出醒目 **「考下一路未默变招 →」**——点击后**直接跳回最近的未默分叉口**（免重摆前 15 步重复开局），轮我方则待走另一路，轮对手则自动改走另一未默应法！
4. **两大锁定善意细节 + 单变入口彻底消误判**：
   - **踩入 `❌反例 / ⚠️陷阱` 不判错**：我方首次步入纯反例/陷阱子树时绝不红叉扣错，弹琥珀色柔和提示「已步入本讲反例/陷阱变招，看对手如何反击」并继续演完对手反击招法强化记忆；对手踩入时提示棋友走出反击正着；
   - **重走本轮已默通变招不判错**：柔和提示「这路本轮已默通，试试本步另一路变招」并退回该分叉口引导扫清余枝，同时提供 **「就重练这路」** 按钮允许自由复练；
   - **单变默写顺手防误判**：保留课内单变默写（`SkeletonSprintPane`），但当棋友走中同讲另一条有效兄弟变招时绝不判错，改弹善意识别提示并附 1 键切换「全讲全局默写」。
5. **100% 零剧透 & 零污染 FSRS**：默写等待态严守 `4A-P2-1` 零剧透红线（隐藏变例名、目标着法名、分叉徽标与原声讲评），仅在走错/求提示/反例提醒/单变完成时揭晓黄丹青原声精讲（`CourseStepNote`）。绝不强行把整讲 26 变塞进每日 FSRS 队列，仅静默更新武器库已有卡并在通关总结页提供可选「将错步变招收入 FSRS 复习」。

## 2. 参考线索（起点地图，不限范围）
- 课程与单讲入口：`CoursesScreen.kt`、`CoursesViewModel.kt`（`CoursePage`、`markVariationLearned`）、`CourseLessonDetailPane.kt`、`CourseStudyPane.kt`、`CourseProgressLogic.kt`（`formatSprintHeaderTitle` 与进度统计）。
- 现有默写、变例树与原声注解：`SkeletonSprintPane.kt`（`SprintSession`）、`CourseBranchTree.kt`（`VariationNature` 解析与性质色）、`CourseStepNote.kt`、`core-xiangqi/.../Move.kt`（`Move.mirror()`）。
- 版本与现有单测：`app/build.gradle.kts`、`app/src/test/kotlin/com/yijie/xiangqi/ui/screens/courses/CourseHubAndNavigatorTest.kt`。
- 全库 48 讲/655 变实查数据与完整状态机契约见 `docs/governance/proposals/cycle4b_lesson_tree_quiz_spec.md`。

## 3. 充分放权与高标准期待
- 你拥有完整的架构拆分与交互打磨权：请把纯 Kotlin 状态机（建议 `LessonTreeQuizEngine`）与 Compose UI 彻底解耦，复用现有棋盘、音频、主题色板与 `CourseStepNote` 渲染组件，不做代码克隆。
- 「刚默通一路 → 点一下立刻飞回第 9 回合分叉口，对手无缝改走另一路飞刀」是本轮最让人拍案叫绝的 Aha Moment——只要你能把节奏感、分叉跳转反馈、进度条、反例/已通提示卡和三主题（胡桃木/宣纸/墨玉夜）质感打磨得比规格更惊艳，直接按最优解落地！

## 4. 仅有的硬底线 & 验证方式
- **硬底线**：
  1. 严守 `UserDatabase version = 1` 与 `xiangqi_knowledge.db` `schema_version = 1` 零迁移；绝不触碰 `docs/governance/`；严守 `DEC-014` 课程全量完全体不裁剪，严守默写等待态 100% 零剧透红线；
  2. 严守 `DEC-013`：所有 `adb` / 外设命令必须加显式硬超时（如 `timeout 60`），红魔装包用非流式 `timeout 60 adb push` + `timeout 60 adb shell pm install -r`，严禁裸跑无限期 `adb install`；严守 `DEC-011` 不向桌面拷包。
- **版本更新与正式签名校验**：
  - 将 `app/build.gradle.kts` 更新为 `versionCode = 4`、`versionName = "0.1.0-beta.4"`；
  - `./tools/dev/gw.sh test :app:assembleDebug :app:assembleRelease` 全部 PASS，并用 `apksigner verify --min-sdk-version 21 --verbose --print-certs app/build/outputs/apk/release/app-release.apk` 确认 V1 + V2 + V3 均 `true` 且证书 SHA-256 与现有 `847bbcde87c964d069f304acd6bbcd9351ac5a8ba337ecceeead7d5dc2184769` 一致。
- **纯逻辑 JVM 单测断言（`./tools/dev/gw.sh test` 全绿）**：
  - 完整覆盖 `LessonTreeQuizEngine`：多变招自动识别、课外错招+非反例优先单箭头、对手确定性未默优先与分叉下直达叶子、自底向上直跳我方/对手最近未默分叉口、`❌/⚠️` 我方不计错柔和提示 vs 对手踩坑反击、已默通分支不计错退回+「就重练这路」、`C03` 执黑 9 变过滤与执红 13 变、`ply == 0` 对称善意提示 vs 树内镜像严格精确匹配、合成多 `startFen` 与严格前缀嵌套、零剧透顶栏标题断言；
  - **必跑全库冒烟单测**：加载真实 `xiangqi_knowledge.db`（或导出测试资产），对全部 **47 讲可考讲次 × 红/黑双方（94 组）** 自动模拟通关，断言 0 死循环、0 异常、通关数严格等于该方 `testableVars.size`！
- **红魔真机自验（Release APK 同签覆盖升级 `versionCode 3 → 4`，0 Crash / 0 ANR）**：
  - 用 `timeout 60 adb push app/build/outputs/apk/release/app-release.apk /data/local/tmp/yijie4b.apk && timeout 60 adb shell pm install -r /data/local/tmp/yijie4b.apk` 实测原地升级成功且旧进度无损；
  - 实操验证：① `C08`（12 变）执红 & 执黑全局默写：任意多分支自动识别、踩 `⚠️/❌` 柔和提示演完反击、重走已默通变招柔和回退与「就重练这路」、点「考下一路未默变招 →」直跳最近未默分叉口、退回工作台已学进度实时递增；② `C03` 执黑显 9 变并带跳过红方单步提示；③ `C02` 纯原理讲无默写按钮；④ 单变默写走同讲兄弟变招不判错且可 1 键切全局默写；⑤ 默写态零剧透、胡桃木 × 宣纸双主题正常，收尾复位默认胡桃木标准态后定向提交代码，确保 `git status` 完全干净。
```
