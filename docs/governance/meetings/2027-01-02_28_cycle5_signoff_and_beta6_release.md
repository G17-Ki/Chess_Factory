# 会议纪要 #28 · Cycle 5 平板/手机横屏/折叠屏全形态自适应终审放行与 `v0.1.0-beta.6` 发布

- **日期**：2027-01-02（12:15–15:15 CST）
- **主持 / 归档**：合作创始人（Co-Founder）
- **参会角色**：创始人（Founder · 提出 `FB-007` 并拍板 `DEC-017` 跟随系统旋转）、产品经理（`SPEC-CYCLE5-ADAPTIVE`）、AI 开发团队（`b07d308` 主开发 + `3449d41` 定点热修）、用户角度（红魔 NX809J 69 图五形态两轮独立终审）
- **关联决策**：`DEC-008`、`DEC-011`、`DEC-013`、`DEC-017`

---

## 一、全链路执行回顾

1. **创始人需求拍板与前置代码核查（`0f7bd61`）**：
   - 创始人确认平板（横/竖屏）有直接刚需、手机横屏同步需要、折叠屏后续会有，并拍板屏幕方向策略为 **「跟随系统自动旋转」**（`DEC-017` / `FB-007`）。
   - 前置核查确认 `MainActivity` 仅存在一处 `screenOrientation="portrait"` 硬锁且已具备完整 `configChanges` 保活基础，同时可借本次一并清零 Cycle 4C 遗留的 3 项非阻塞 P3（`4C-P3-1/2/3`）。
2. **产品经理实查源码锁盘规格（`46959df`）**：
   - 交付 [cycle5_tablet_landscape_spec.md](../proposals/cycle5_tablet_landscape_spec.md)（115 行）与 [cycle5_dev_prompt.md](../handoffs/cycle5_dev_prompt.md)（42 行），提前拆掉 `CourseVideo.kt` 全屏状态滞留旧槽位触发重排闪退、`StudyLibrarySheet`/`CourseTreeQuizPane` 写死高度与 360dp 手机横屏侧轨溢出等实码暗坑，定死按序互斥五态 `LocalAdaptiveLayout`、象棋 9:10 双栏几何守门及平板三区旗舰看课架构。
3. **AI 开发团队全形态落地（`b07d308`）**：
   - 42 文件重构落地，主动排查补齐全部 **16 处棋盘工作台**（原定 14 处 + `MasteryDrill` / `MasteryMistakes`）+ **2 处全屏覆盖层**（`BoardCropOverlay` / `OnboardingScreen`）；采用 `rememberSaveableStateHolder` + `movableContentOf` 跨 `NavigationBar ↔ NavigationRail` 无损迁移页签树；新增 `AdaptiveLayoutSpecTest` 覆盖全部 5 形态、双栏几何守门、单栏宽屏封顶与 `CourseVideoOrientationPolicy` 纯逻辑单测；`4C-P3-1..3` 同步清零。
4. **用户角度 7+1 维度首轮真机终审（60 图）精准拦截唯一 P2 → 极速热修闭环（`3449d41`）**：
   - 首轮 60 图独立实测中，**11 寸平板横屏（`1280×800dp` 旗舰三区真 MP4 视频联动 + 双师等高卡 + 3 列目录 + 横屏进出全屏不回跳竖屏）、平板竖屏（`800×1280dp`）、折叠屏双向展开（`720×840dp ↔ 840×720dp`）、手机竖屏零回归 + `4C-P3-1..3` 及三材质宽屏** 全部一次 PASS，仅在手机原生横屏（`915×411dp`）绑定本地 MP4 视频后揪出 1 个实机 P2（**`5-P2-1`**：视频页签 `VideoControls` 与 `全屏` 按钮被裁切）。
   - AI 开发团队在 18 分钟内完成精准热修（`3449d41`）：在 `CourseStudyPane` & `StudyScreen` 手机横屏视频态启用 `compactVideoOnlyMode` 动态实测剩余高度并隐藏冗余非视频区，同步顺手收口 `5-P3-1`（选边弹窗红黑双卡并排）、`5-P3-2`（横屏书院 CTA 首屏免滚）与 `5-P3-4`（折叠屏窄双列按钮 `续学 第08讲 · 2/12 →` 零省略），`app` 单测 **190/190 PASS**。
5. **用户角度热修单点复验升级放行（69 图全绿 PASS）**：
   - 独立复验（[cycle5_user_verification.md](../audits/cycle5_user_verification.md)，69/69 实证图 0 缺图/0 孤图/0 `carousel`）确认 **`5-P2-1` / `5-P3-1` / `5-P3-2` / `5-P3-4` 4/4 闭环且平板三区零回归**，终审裁定正式升级为 **`✅ 准予放行（PASS）`**（**`P0 = 0, P1 = 0, P2 = 0, P3 = 2`**，冷启 `186ms`，0 Crash / 0 ANR，`wm size`/`wm density` 0 Override 完整还原）。

---

## 二、`v0.1.0-beta.6` 正式发布清单（`DEC-011`）

- **Release Tag**：`v0.1.0-beta.6`（`https://github.com/G17-Ki/Chess_Factory/releases/tag/v0.1.0-beta.6`）
- **资产文件**：`YiJie-v0.1.0-beta.6-3449d41-release.apk`（`83,577,109 bytes` / `79.7 MB`）
- **代码版本**：`3449d41`（`versionCode = 6`，`versionName = 0.1.0-beta.6`，`debuggable = false`）
- **APK SHA-256**：`af2044d42602e2209331b9b716ad2fa0da7c3ce61d00bf1ce1f5aa73ef9f4c69`
- **正式签名**：V1 + V2 + V3 全真，复用同一持久化证书（`847bbcde87c964d069f304acd6bbcd9351ac5a8ba337ecceeead7d5dc2184769`），支持从 `beta.2` / `beta.3` / `beta.4` / `beta.5` 直接同签原地覆盖升级，零 DB 迁移，100% 保留学习进度与本地视频目录授权。
- **运维卫生**：全部 Paseo 巡检心跳（`10d27651` / `c9ea379d` / `91ef080c` / `98cefd97` / `0552763c`）均已及时注销（0 活跃），仓库与红魔真机均处于洁净默认态。
