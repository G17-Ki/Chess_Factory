# 弈阶（Xiangqi Mastery）

面向《天天象棋》**业3~业5 → 业9** 进阶需求的中国象棋 Android 原生训练应用。离线优先：内置 Pikafish（NDK 编译）+ 引擎双重校验的只读知识库；ChessDB 云库与 BYOK 大模型教练均可降级。

- 完整需求：[PROMPT.md](./PROMPT.md)
- 架构与五大模型：[docs/ARCHITECTURE.md](./docs/ARCHITECTURE.md)
- 知识库数据报告（362,731 项复核，非法着法 0）：[docs/DATA_REPORT.md](./docs/DATA_REPORT.md)
- 交付与验证报告：[docs/DELIVERY_REPORT.md](./docs/DELIVERY_REPORT.md)
- 真机截图：[docs/screenshots/](./docs/screenshots/)

## 五个 Tab

| Tab | 内容 |
|---|---|
| 开局背谱 | 七大体系骨架速背（导读 + 默写）、FSRS 盲背、变例星图（实战占比/引擎评估）、我的武器库（谱线收录与秘密武器） |
| 飞刀实验室 | 名家经典 26 把 + 实战挖掘 295 把陷阱；主动飞刀/排雷反飞刀双视角；高压限时诱导训练（引擎判定、FSRS 记录） |
| 高速打谱 | **视频课程**（黄丹青《布局一点通》48 讲：本地视频播放 + 讲义 + 655 条逐帧核实的逐着变化上棋盘、点变化跳到讲解时间点、已学进度）、我的棋谱、全能导入（PGN/XQF/CBR/CBL/OBK/文本/FEN）、胜负手跳转、猜招、一键倒序复盘（置换表复用提速）+ 收错题 + 开局补课推荐、AI 教练；2,400 局名局库收在「更多 › 名局库（进阶）」 |
| 进阶实战 | 定式断点拟人陪练（业5~业9、三种棋风、实战棋钟与大漏防漏自查）、中局战术专题 1,183 题（自适应 Elo + 同型再练）、400 个实用残局闯关 |
| 段位成长 | 五维雷达、业5→业9 天梯与晋级考核、错题本回流、热力图、引擎/云库/BYOK/外观/扩展包设置 |

训练闭环：背谱 → 飞刀 → 打谱 → 陪练 → 错题回流（FSRS）→ 段位考核，各 Tab 之间通过 `AppNavigator` 的 `NavRequest` 互相跳转（例如陷阱一键「开打」、对局一键「打谱台复盘」、考核对局直达陪练）。

## 模块

| 模块 | 说明 |
|---|---|
| `:core-xiangqi` | 规则内核（飞将、困毙、长将/长捉裁决）、ICCS⇄中文记谱、FEN/PGN/XQF/CBR/CBL 导入 |
| `:engine-uci` | 纯 Kotlin UCI 客户端（互斥命令队列、MultiPV/WDL、实时分析 Flow） |
| `:engine-pikafish` | Pikafish 源码 + NDK/CMake 构建，NNUE 校验与进程生命周期 |
| `:core-training` | 开局 DAG、Xiangqi-FSRS、拟人陪练、中文棋理解说器、对局分析 |
| `:core-data` | 只读知识库、Room 用户库、DataStore 设置、ChessDB、BYOK 教练、扩展包 |
| `:app` | Compose 新中式 UI（胡桃木/宣纸/墨玉三主题）、Canvas 棋盘、音效触感、五个 Tab |
| `:tools:data_pipeline` | 知识库构建：语料 → 规则 + Pikafish 双重校验 → 挖掘 → `xiangqi_knowledge.db` |

## 构建

前置：JDK 17+、Android SDK（compileSdk 35）、NDK r27c（`local.properties` 中 `sdk.dir`）。

```bash
./gradlew test             # 全部单元测试（含宿主机 Pikafish 冒烟测试）
./gradlew assembleDebug    # app/build/outputs/apk/debug/app-debug.apk（arm64-v8a + x86_64）
./gradlew :tools:data_pipeline:buildKnowledgeDb   # 重新生成知识库（需要语料镜像，见 DATA_REPORT）
```

多人/多 agent 共享机器时的辅助脚本：

- `tools/dev/gw.sh <tasks>`：限槽位（默认 3）、限内存的 Gradle 包装，跳过已构建的原生引擎任务。
- `tools/dev/device.sh <cmd>`：用文件锁独占真机，例如
  `tools/dev/device.sh adb install -r app/build/outputs/apk/debug/app-debug.apk`。

## 预清洗种子语料（`content/`，只读参考）

- `content/openings.json`：141,556 盘大师对局的 7 大开局体系 24 半回合频率树。
- `content/zhongpao-deep.json`、`content/zhongpao-sections.json`、`content/mainline-wxf.json`：中炮深度分支树、主线分段与 WXF 主线统计。
- `content/huangdanqing-opening-analysis.md`、`content/huangdanqing-moves/`：《布局一点通》48 讲 655 条（47 讲可摆谱，最深 42 半回合）经视频逐帧核实的结构化逐着数据。
- `content/huangdanqing-lessons.json`：《布局一点通》48 讲目录（讲次、章节、视频文件编号），管线据此把讲义与变化按讲入库（`course_lessons` / `course_vars`）。

### 视频课程怎么用

视频（约 2.7 GB）**不打包进 APK、也不进仓库**。把课程文件夹拷到手机，例如：

```bash
tools/dev/device.sh adb push "<本机路径>/1.布局一点通/." /sdcard/Movies/布局一点通/
```

然后在「高速打谱 › 课程 › 选择视频文件夹」里选中该文件夹（系统文件选择器，App 只取得该文件夹的只读权限）。文件名开头的编号（`05、…mp4`、`22.2…mp4`）自动对应到各讲；没有视频也能看讲义、摆变化。

以上语料全部经过数据管线的规则校验和 Pikafish 验算后才入库。

## 许可

Pikafish 以 GPLv3 发布（源码位于 `engine-pikafish`），棋子字体 YiJie Kai 以 OFL 发布；App 内「段位成长 › 设置 › 关于」页面列出全部许可证。
