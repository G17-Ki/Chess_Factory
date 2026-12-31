# Cycle 4C 高放权 AI 开发任务书（待签发 · `DEC-016`）

> 决策依据：`DEC-016`（创始人实测 `v0.1.0-beta.4` 反馈 `FB-005` + `FB-006`：全量正着双源重审 & 全局默写全套 6 项升级）
> 规格依据：`docs/governance/proposals/cycle4c_audit_and_quiz_ux_spec.md`（`SPEC-CYCLE4C`）
> 代码基线：`9307a98`（治理 `3ef0575`）｜目标版本：`versionCode = 5` / `versionName = "0.1.0-beta.5"`

```markdown
## 1. 我们要打赢什么（痛点 & 理想体感）
创始人实测 `v0.1.0-beta.4` 给出两记直击命门的反馈并拍板 **全套一起干（`DEC-016`）**：
- **`FB-006`（内容公信力红线）**：现网 292 条 `✅` 变例中有 **112+ 条（38.4%）** 是红/黑双面变招（如 `HDQ-C08-10`「✅ 黑现代好棋 / ⚠️ 红贪打中卒陷阱」），因现行 `VariationNature.parse()` 仅看首字符 `✅` 且缺少单步执方定性，执红走入丢子陷阱竟也被标成「✅ 正着」！必须用 **原生 Pikafish NNUE + 黄丹青原声** 对全部 **48 讲 / 655 变例 / 11,178 步 / 3,898 唯一节点** 做全量双源重审。
- **`FB-005` + 全套 6 项体验升级**：
  1. **落子前 0 剧透、落子后瞬间判性**：分叉落子后立刻弹出四阶色标卡片（🟢 `✅正着/🧭棋理`、🔵 `⚔️激斗/⚖️均势`、🟠 `⚠️警告：误区·陷阱`、🔴 `❌警告：反例·败着`）+ 1 句黄丹青原声点评，并在对手应着后留存不被秒刷掉；**彻底根治 `CourseTreeQuizPane.kt:238-261` 踩陷阱误打绿色 `GOOD` 角标与误播 `success()` 音效的 Bug**，改示 `INACCURACY`/`BLUNDER` 警告角标 + 新增温和提示音 `warning()`，警示卡内置 **`悔一步改走正着`**；单变默写兄弟变招卡同步展示所走兄弟招性质。
  2. **选边开考可选「全讲全量（含反例）」（默认）vs「只考我方正着」**：基于单步执方审计，仅剔除“需我方主动走 `⚠️/❌` 亏棋”的线，**100% 保留“对手踩陷阱、我方走出反杀正着”的实战必考变招**；针对实库中如 `C17`/`C30` 执黑可能出现 `0` 条纯正着线的边界，提供清晰的置灰说明或平滑自动回落全量模式，绝不出现空页。
  3. **「悔一步」& 步数条点选历史步无损回退重走**：不扣减 `sessionPassedVarIds`、不计错；点历史步落在我方直接重走、落在对手步由对手顺畅自动应着。
  4. **顶栏 `k/N` 进度胶囊可点开「本轮通关清单」零剧透抽屉**：已通亮完整标题+性质+零错/有错+一键精读；未通严格遮罩 `待解锁变招 #k`（0 剧透）。
  5. **单变切全讲断点续考（`4B-P3-2`）+ 大讲中途断点暂存**：单变走中兄弟变招点「切换全讲全局默写 →」带已走合法前缀无缝续考；大讲默写中途退出用 DataStore `Settings` 轻量化暂存断点（最多保留 10 条未完记录，零 Room 迁移），再进时提示「继续上次 k/N」或「重头考」。
  6. **顺手清零 `4B-P3-1` / `4B-P3-3` / `4B-P3-4`**：`ALREADY_PASSED_PROMPT` 自动收起分叉蓝条、`CourseSeries.kt` 文案改为「全讲/单变默写」、双选弹窗次按钮改为简洁 `仅默当前单变（变例 k/N）` 防截断。

## 2. 参考线索（起点地图，不限范围）
- 引擎与数据管线：`/home/gaoyq/xq_build/release/Pikafish-Linux-x86-64-universal` + `/home/gaoyq/xq_build/release/pikafish.nnue`（兜底 `tools/engine/bin/pikafish`）；`tools/data_pipeline/.../CourseBackfill.kt`；`content/huangdanqing-moves/C03.json..C47.json`；`core-data/src/main/assets/xiangqi_knowledge.db`；`RealKnowledgeDbTest.kt`。
- 单步注释与状态机：`core-training/.../CourseStepNote.kt`（扩展 `[原声|✅]`/`[基础|✅]` 六档 `StepQuality` 向后兼容编解码）；`LessonTreeQuizEngine.kt`、`CourseTreeQuizPane.kt`（L238-261 绿勾/成功音 Bug）、`CourseLessonDetailPane.kt`、`CourseStudyPane.kt`（L802 `4B-P3-4`）、`CoursesViewModel.kt`、`CoursesScreen.kt`、`SkeletonSprintPane.kt`（L615/883 兄弟变招 & `4B-P3-2`）、`CourseBranchTree.kt`、`CourseSeries.kt`（L40 `4B-P3-3`）。
- 音画与轻持久化：`app/.../audio/GameFeedback.kt` & `PcmSynth.kt`（新增柔和警示音 `warning()`）；`BoardModels.kt`（`MoveBadge` 配色已完备）；`SettingsRepository.kt` & `BackupRepository.kt`。
- 完整判定阈值、冲突裁决与边界设计见 `docs/governance/proposals/cycle4c_audit_and_quiz_ux_spec.md`。

## 3. 充分放权与高标准期待
- 你拥有完整的架构拆分、审计脚本编写、音效合成调教与交互打磨权：请让 Pikafish 20 核跑足 `depth = 16`（`MultiPV = 2`）做扎实客观评测，结合黄丹青原声逐条把关，绝不敷衍走过场，也不误杀大师弃子激斗正着。
- 落地“落子瞬间给出精准正着/警告反馈 + 一键悔一步改走正着 + 点历史步随时复练 + 中途断点无感续考”后，体验将真正跃升为私教级练谱神器；若你在细节交互上有比规格更顺手、更克制的方案，直接按最优解实现！

## 4. 仅有的硬底线 & 验证方式
- **硬底线**：
  1. 严守 `UserDatabase version = 1` 与 `xiangqi_knowledge.db` `schema_version = 1` 零迁移（SAF v1 旧备份恢复 100% 兼容）；必须同步更新 `content/huangdanqing-moves/C*.json`、`xiangqi_knowledge.db` 与 **`meta.built_at`**（非课程表 0 改动、`KnowledgeGate` 0 非法着）；
  2. 治理目录仅允许新增/落盘本轮专属审计清单 **`docs/governance/audits/cycle4c_variation_nature_audit.md`**，绝不触碰 `docs/governance/` 下其他文档；严守 `DEC-014` 全量默认与默写等待态 100% 零剧透；
  3. 严守 `DEC-013`：所有 `adb`/引擎批跑命令必须带显式硬超时（如 `timeout 60` / `timeout 300`），红魔装包用非流式 `timeout 60 adb push` + `timeout 60 adb shell pm install -r`，绝不裸跑 `adb install`；严守 `DEC-011` 不向桌面拷包。
- **版本与正式签名校验**：
  - `app/build.gradle.kts` 升级为 `versionCode = 5`、`versionName = "0.1.0-beta.5"`；
  - `./tools/dev/gw.sh test :app:assembleDebug :app:assembleRelease` 全 PASS，并用 `apksigner verify --min-sdk-version 21 --verbose --print-certs app/build/outputs/apk/release/app-release.apk` 确认 V1+V2+V3 全 `true` 且证书 SHA-256 严格一致于 `847bbcde87c964d069f304acd6bbcd9351ac5a8ba337ecceeead7d5dc2184769`。
- **JVM 单测断言（`./tools/dev/gw.sh test` 全绿）**：
  - `CourseStepNote` 新协议 `[原声|X]`/`[基础|X]` 六档编解码 + 旧协议向后兼容；`RealKnowledgeDbTest` 校验全库 11,178 步 100% 含非空 `StepQuality`、`HDQ-C08-10` 第 23 步红方为 `⚠️/❌` 且黑方反杀为 `✅`、`meta.built_at` 已刷新；
  - `LessonTreeQuizEngine` 单测覆盖：四阶 `lastUserMoveVerdict` 留存、只考我方正着过滤（保留对手踩陷阱反杀 + 0 线优雅兜底）、`undoLastUserMove`/`rewindToPly` 无损不扣分（含落对手步）、`restorePrefix` 与断点序列化恢复、`4B-P3-1` 清蓝条、零剧透抽屉掩码逻辑；
  - **全库 188 组自动化冒烟遍历**：真实库 **47 讲 × 红/黑 ×（全量 + 只考我方正着）** 全部自动打通，断言 0 死循环、0 异常、通关数严格吻合。
- **红魔真机自验（Release APK 同签覆盖升级 `versionCode 4 → 5`，0 Crash / 0 ANR）**：
  - 非流式 `timeout 60 adb push app/build/outputs/apk/release/app-release.apk /data/local/tmp/yijie4c.apk && timeout 60 adb shell pm install -r /data/local/tmp/yijie4c.apk` 实测升级无损保留旧进度，且新 `meta.built_at` 触发知识库自动热更新；
  - 实操验证：① `C08` 执红走入 `HDQ-C08-10` 第 23 步贪打中卒陷阱：无绿 `GOOD` 勾、无成功音、弹警告角标与警示卡 + 点 `悔一步改走正着` 回退重走正着；② 选边体验「全量 vs 只考我方正着」与 `C17` 执黑边界兜底；③ `MoveListStrip` 点历史步无损回退重走；④ 点顶栏 `k/N` 展开零剧透通关清单抽屉；⑤ 单变走兄弟变招（显性质）点切换全讲无缝续考 + 大讲中途退出再进恢复断点；⑥ 确认 `4B-P3-1/3/4` 清零、胡桃木 × 宣纸双主题正常，收尾复位默认胡桃木标准态后定向提交代码与审计报告，确保 `git status` 完全干净。
```
