# 会议纪要 #24 · Cycle 3C 9/9 独立终审放行、`DEC-013` 心跳机制根因修正与 `v0.1.0-beta.2` 发布

- **日期**：2026-12-30
- **主持 / 归档**：合作创始人（Co-Founder）
- **参与产出**：产品经理（`SPEC-CYCLE3C`）、AI 开发团队（`694c79e`）、独立验收官「用户角度」（`cycle3c_user_verification.md` + 27 张实证图）
- **关联决策**：`DEC-008`、`DEC-011`、`DEC-012`、`DEC-013`

---

## 一、Cycle 3C 终审结论：✅ 9/9 全绿放行（`0 P0 / 0 P1 / 0 P2`，`0 Crash / 0 ANR`）

独立验收官在红魔 NX809J（`912615210575`）对 **`694c79e`**（`lastUpdateTime=2026-12-30 19:47:20`）完成全链路 9 大维度实机审计，结论如下：
1. **100% 原声回灌热更新到位**：真机 `no_backup/knowledge/xiangqi_knowledge.db` 与资产库逐字节一致，`built_at=2026-12-29T22:41:42.992841199`，**655/655 变例 & 11,178/11,178 步（100.00%）**全覆盖，`0` 裸 Markdown / `0` 旧 ASR 错字 / `0` 旧「逐帧核验」冷数据；冷启 **`432ms`**，全程 **`0 Crash / 0 ANR`**。
2. **每步变招三层感知 + 首屏零滚屏重构全面过关**：`C08`（ply 15/17/18）、`C03`（ply 0 七变）、`C02`（纯原理讲）、`C15`、`C34` 均在收起视频态一屏同框呈现棋盘分叉箭头、走法条 `N变` 角标、单行 `CourseForkBar` 与黄丹青原声主卡；原地切变不丢步数、`↩` 返回栈、`CourseBranchTreeSheet` 缩进引导线、`课程箭头 ↔ 引擎箭头` 严格互斥均实拍通过。
3. **红线与矩阵零破防**：`StudyScreen` 猜招等待态与 Tab 1 `SkeletonSprintPane` `QUIZ` 默写态均实现 **100% 零剧透**；Tab 1 导读态同步原声精讲与 `本步 N 变` 原地切变；胡桃木金漆 × 宣纸古韵 × 标准/Pro 矩阵表现优良；首页 Cycle 3B P3 `「炮二平一」中绝杀` 完整无截断；真机已复位至胡桃木标准态首页。
4. **3 项非阻塞 P3 记入后续打磨池**（不阻塞发版）：`3C-P3-1` 猜招顶栏 `第C08讲` 去 `C`、`3C-P3-2` 猜招揭晓态原因第 2 行微压边、`3C-P3-3` Tab 1 导读态红方招法标题暗底对比度。

---

## 二、流程与基础设施根因复盘（`DEC-013` 升级为 Paseo `create_heartbeat`）

- **问题现象**：Cycle 3C 期间两度出现子 Agent 已经完成但合作创始人未及时自动唤醒的现象。
- **实锤根因**：联创此前调用的是 Antigravity CLI 本地 `schedule` 工具作为 1 小时看门狗，导致本会话 turn 一直保持 `running` 挂起态，反而阻挡了 Paseo 守护进程在子 Agent 完工时立即推送 `<paseo-message kind="agent-notification">`！
- **永久修正（写入 `DEC-013`）**：
  1. 派单看门狗一律改用 **Paseo MCP `create_heartbeat` / `delete_heartbeat`**（由 Paseo 守护进程侧计时，联创本轮立即干净落回 `idle`），兼得「完工即秒唤醒」与「满 1 小时无回复自动巡检」；
  2. 红魔 USB 装包优先使用 `timeout 60 adb push` + `timeout 60 pm install -r -t` 非流式部署，彻底绕开 `Performing Streamed Install` USB 通道卡死。

---

## 三、发布决议（`v0.1.0-beta.2`）

1. 立即执行 `DEC-008` 治理统一归零提交，并推送 `draft/xiangqi-codex-android-prompt` 至远端；
2. 严守 `DEC-011` 发布 GitHub Release **`v0.1.0-beta.2`**，上传经红魔 9/9 终审的 `YiJie-v0.1.0-beta.2-694c79e-debug.apk`（SHA-256：`918b6c05278c9db016fccc258a99bd3dba20aa4949f32d8536bd1b3ebf40d295`），提供远程下载直链供创始人实机体验。
