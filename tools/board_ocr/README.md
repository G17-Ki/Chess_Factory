# 弈阶端侧截屏识盘训练与热微调流水线（`tools/board_ocr`）

遵循 `DEC-007`（方案 A：零依赖自研 C++17 INT8 微核）与 `DEC-008`（合成优先、后续实图 5 分钟热微调、仅干净代码与 ~110 KB `.xqocr` 权重入库）。

## 1. 环境初始化（RTX 5060 / CUDA）

```bash
uv venv tools/board_ocr/.venv --python 3.12
uv pip install --python tools/board_ocr/.venv/bin/python torch torchvision --index-url https://download.pytorch.org/whl/cu128
uv pip install --python tools/board_ocr/.venv/bin/python pillow numpy
```

## 2. 从零合成训练并导出 `.xqocr` 与 Golden 校准样本

```bash
tools/board_ocr/.venv/bin/python tools/board_ocr/train.py \
  --train-samples 64000 \
  --val-samples 6000 \
  --epochs 22
```

产物：
- `app/src/main/assets/board_ocr.xqocr`（~110 KB，每通道对称 INT8 权重，随 APK 打包）
- `app/src/test/resources/board_ocr_golden.json`（15 类黄金样本与量化 logits，供 Gradle 单测校准 C++17 微核误差 `< 1e-2`）

## 3. 5 分钟实拍截图热微调（`--finetune-dir`）

后续收集到一批真实《天天象棋》/ 各皮肤手机截图的 36×36（或任意裁切）单格标注图后，按 15 类子目录摆放：

```text
my_real_cells/
  EMPTY/
  R_KING/ R_ADVISOR/ R_ELEPHANT/ R_HORSE/ R_ROOK/ R_CANNON/ R_PAWN/
  B_KING/ B_ADVISOR/ B_ELEPHANT/ B_HORSE/ B_ROOK/ B_CANNON/ B_PAWN/
```

直接基于现有权重热微调（约 2~5 分钟），自动混合合成数据防遗忘并覆盖导出 `.xqocr`：

```bash
tools/board_ocr/.venv/bin/python tools/board_ocr/train.py \
  --resume tools/board_ocr/work/best_model.pt \
  --finetune-dir /path/to/my_real_cells \
  --train-samples 24000 \
  --epochs 8 \
  --lr 6e-4
```

## 4. 跨域评测（多皮肤合成 + 真实真机截图 + 非棋盘负样本）

```bash
tools/board_ocr/.venv/bin/python tools/board_ocr/eval.py
```

输出评测报告至 `tools/board_ocr/EVAL_REPORT.md`。
