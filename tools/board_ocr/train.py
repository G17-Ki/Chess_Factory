"""
Train XiangqiMicroNet-15 on RTX 5060 CUDA using procedural multi-skin synthetic samples
(+ optional real-screenshot fine-tuning directory for 5-min hot adaptation),
export per-channel INT8 .xqocr weights, and emit deterministic golden-sample fixture.
"""
from __future__ import annotations

import argparse
import json
import random
import time
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path
from typing import Dict, List, Optional, Tuple

import numpy as np
import torch
import torch.nn as nn
from PIL import Image
from torch.utils.data import DataLoader, Dataset

from model import (
    CLASS_NAMES,
    INPUT_SIZE,
    NUM_CLASSES,
    XiangqiMicroNet15,
    exact_bilinear_crop,
    export_xqocr,
    run_xqocr_numpy,
)
from synth import FontPool, discover_fonts, generate_cell_sample

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_ASSET_OUT = REPO_ROOT / "app/src/main/assets/board_ocr.xqocr"
DEFAULT_GOLDEN_OUT = REPO_ROOT / "app/src/test/resources/board_ocr_golden.json"
DEFAULT_WORK_DIR = Path(__file__).resolve().parent / "work"


def _gen_chunk(args: Tuple[int, int, List[int], bool]) -> Tuple[np.ndarray, np.ndarray]:
    seed, n_samples, class_list, hard_mode = args
    rng = random.Random(seed)
    fonts = FontPool(discover_fonts())
    xs = np.empty((n_samples, INPUT_SIZE, INPUT_SIZE, 3), dtype=np.uint8)
    ys = np.empty((n_samples,), dtype=np.int64)
    for i in range(n_samples):
        cls = class_list[i]
        xs[i] = generate_cell_sample(cls, fonts, rng, hard_mode=hard_mode)
        ys[i] = cls
    return xs, ys


def build_synthetic_dataset(
    total_samples: int,
    seed: int,
    workers: int = 8,
    hard_mode: bool = False,
) -> Tuple[np.ndarray, np.ndarray]:
    """
    Generate balanced multi-skin synthetic cell dataset in parallel.
    Class proportions give extra capacity to EMPTY (hard negatives with UI frames/borders)
    and confusable pairs (B_ROOK/B_PAWN, R_ROOK/R_HORSE/R_CANNON, etc.).
    """
    rng = random.Random(seed)
    # 22% EMPTY, remaining 78% balanced across 14 pieces with slight boost on B_ROOK(12), B_PAWN(14), R_ROOK(5), R_HORSE(4), B_HORSE(11)
    weights = [
        3.2,  # 0 EMPTY
        1.0, 1.0, 1.0, 1.15, 1.25, 1.15, 1.10,  # 1..7 RED
        1.0, 1.0, 1.0, 1.15, 1.35, 1.15, 1.35,  # 8..14 BLACK (extra B_ROOK & B_PAWN)
    ]
    labels = rng.choices(range(NUM_CLASSES), weights=weights, k=total_samples)

    chunk_sz = max(256, (total_samples + workers - 1) // workers)
    tasks = []
    for i in range(0, total_samples, chunk_sz):
        sub = labels[i:i + chunk_sz]
        tasks.append((seed + i * 31 + 7, len(sub), sub, hard_mode))

    if workers <= 1:
        parts = [_gen_chunk(t) for t in tasks]
    else:
        with ProcessPoolExecutor(max_workers=workers) as ex:
            parts = list(ex.map(_gen_chunk, tasks))

    xs = np.concatenate([p[0] for p in parts], axis=0)
    ys = np.concatenate([p[1] for p in parts], axis=0)
    return xs, ys


def load_real_finetune_dir(finetune_dir: Path) -> Tuple[np.ndarray, np.ndarray]:
    """
    Load labeled 36x36 (or arbitrary cropped) cell patches from subdirectories named after CLASS_NAMES
    (e.g., finetune_dir/EMPTY/*.png, finetune_dir/R_ROOK/*.png, ..., finetune_dir/B_PAWN/*.jpg).
    """
    xs_list: List[np.ndarray] = []
    ys_list: List[int] = []
    for cls_idx, cls_name in enumerate(CLASS_NAMES):
        sub = finetune_dir / cls_name
        if not sub.is_dir():
            continue
        for p in sorted(sub.iterdir()):
            if p.suffix.lower() not in (".png", ".jpg", ".jpeg", ".webp"):
                continue
            im = Image.open(p).convert("RGB")
            arr = np.asarray(im, dtype=np.uint8)
            h, w, _ = arr.shape
            if h != INPUT_SIZE or w != INPUT_SIZE:
                arr = exact_bilinear_crop(arr, 0.0, 0.0, float(w), float(h), INPUT_SIZE)
            xs_list.append(arr)
            ys_list.append(cls_idx)
    if not xs_list:
        raise ValueError(f"No labeled cell images found under {finetune_dir} (expected subdirs {CLASS_NAMES})")
    return np.stack(xs_list, axis=0), np.array(ys_list, dtype=np.int64)


class PatchDataset(Dataset):
    def __init__(self, xs_u8: np.ndarray, ys: np.ndarray, augment: bool = False) -> None:
        self.xs = xs_u8
        self.ys = ys
        self.augment = augment

    def __len__(self) -> int:
        return len(self.ys)

    def __getitem__(self, idx: int) -> Tuple[torch.Tensor, int]:
        arr = self.xs[idx].astype(np.float32)
        if self.augment:
            # Lightweight on-the-fly tensor jitter (zero extra CPU bottleneck)
            # Brightness/contrast/channel tint + mild sensor noise
            alpha = np.random.uniform(0.86, 1.14)
            beta = np.random.uniform(-14.0, 14.0)
            arr = arr * alpha + beta
            if np.random.rand() < 0.35:
                tint = np.random.uniform(0.93, 1.07, size=(1, 1, 3)).astype(np.float32)
                arr = arr * tint
            if np.random.rand() < 0.25:
                arr = arr + np.random.normal(0.0, 3.5, size=arr.shape).astype(np.float32)
            # Small random translation (±2px)
            if np.random.rand() < 0.45:
                dx = int(np.random.randint(-2, 3))
                dy = int(np.random.randint(-2, 3))
                if dx != 0 or dy != 0:
                    arr = np.roll(arr, shift=(dy, dx), axis=(0, 1))
            arr = np.clip(arr, 0.0, 255.0)
        x = (arr / 127.5) - 1.0
        x = np.transpose(x, (2, 0, 1))
        return torch.from_numpy(x.copy()), int(self.ys[idx])


def evaluate_model(model: nn.Module, loader: DataLoader, device: torch.device) -> Tuple[float, Dict[str, float]]:
    model.eval()
    correct = 0
    total = 0
    per_cls_ok = np.zeros(NUM_CLASSES, dtype=np.int64)
    per_cls_n = np.zeros(NUM_CLASSES, dtype=np.int64)
    with torch.no_grad():
        for bx, by in loader:
            bx = bx.to(device, non_blocking=True)
            by = by.to(device, non_blocking=True)
            logits = model(bx)
            pred = logits.argmax(dim=1)
            correct += int((pred == by).sum().item())
            total += int(by.numel())
            for c in range(NUM_CLASSES):
                mask = by == c
                if mask.any():
                    per_cls_n[c] += int(mask.sum().item())
                    per_cls_ok[c] += int((pred[mask] == c).sum().item())
    acc = correct / max(1, total)
    per_cls = {CLASS_NAMES[c]: float(per_cls_ok[c] / max(1, per_cls_n[c])) for c in range(NUM_CLASSES)}
    return acc, per_cls


def write_golden_fixture(xqocr_path: Path, golden_out: Path, val_xs: np.ndarray, val_ys: np.ndarray) -> float:
    """
    Emit deterministic golden-sample fixture (15 samples: 1 per class) with exact uint8 RGB patches
    and exact .xqocr quantized float32 logits so Android/C++ unit tests verify max abs diff < 1e-2.
    """
    xq_bytes = xqocr_path.read_bytes()
    chosen_patches = []
    chosen_labels = []
    for c in range(NUM_CLASSES):
        idxs = np.where(val_ys == c)[0]
        assert len(idxs) > 0, f"Missing class {c} in validation set"
        chosen_patches.append(val_xs[idxs[0]])
        chosen_labels.append(c)
    patches = np.stack(chosen_patches, axis=0)  # [15, 36, 36, 3]
    logits = run_xqocr_numpy(xq_bytes, patches)  # [15, 15]

    import base64
    samples = []
    for i in range(NUM_CLASSES):
        samples.append({
            "classIndex": int(chosen_labels[i]),
            "className": CLASS_NAMES[chosen_labels[i]],
            "rgbBase64": base64.b64encode(patches[i].tobytes()).decode("ascii"),
            "logits": [round(float(v), 6) for v in logits[i].tolist()],
            "pred": int(np.argmax(logits[i])),
        })
    golden_out.parent.mkdir(parents=True, exist_ok=True)
    golden_out.write_text(json.dumps({
        "inputSize": INPUT_SIZE,
        "numClasses": NUM_CLASSES,
        "xqocrBytes": len(xq_bytes),
        "samples": samples,
    }, indent=2), encoding="utf-8")

    # Verify accuracy on quantized .xqocr across 1,500 val samples
    n_check = min(1500, len(val_ys))
    q_logits = run_xqocr_numpy(xq_bytes, val_xs[:n_check])
    q_acc = float((np.argmax(q_logits, axis=1) == val_ys[:n_check]).mean())
    return q_acc


def main() -> None:
    parser = argparse.ArgumentParser(description="Train & export XiangqiMicroNet-15 (.xqocr)")
    parser.add_argument("--train-samples", type=int, default=64000)
    parser.add_argument("--val-samples", type=int, default=6000)
    parser.add_argument("--epochs", type=int, default=22)
    parser.add_argument("--batch-size", type=int, default=256)
    parser.add_argument("--lr", type=float, default=2.4e-3)
    parser.add_argument("--workers", type=int, default=8)
    parser.add_argument("--seed", type=int, default=20261225)
    parser.add_argument("--out-xqocr", type=Path, default=DEFAULT_ASSET_OUT)
    parser.add_argument("--out-golden", type=Path, default=DEFAULT_GOLDEN_OUT)
    parser.add_argument("--work-dir", type=Path, default=DEFAULT_WORK_DIR)
    parser.add_argument("--finetune-dir", type=Path, default=None, help="Optional dir of real labeled cell patches for 5-min fine-tune")
    parser.add_argument("--resume", type=Path, default=None, help="Optional .pt checkpoint to resume or fine-tune from")
    args = parser.parse_args()

    torch.manual_seed(args.seed)
    np.random.seed(args.seed)
    random.seed(args.seed)

    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    print(f"[train] Device: {device} ({torch.cuda.get_device_name(0) if device.type == 'cuda' else 'CPU'})")

    args.work_dir.mkdir(parents=True, exist_ok=True)

    t0 = time.time()
    print(f"[train] Generating {args.train_samples} train + {args.val_samples} val synthetic multi-skin patches...")
    train_xs, train_ys = build_synthetic_dataset(args.train_samples, args.seed, workers=args.workers, hard_mode=True)
    val_xs, val_ys = build_synthetic_dataset(args.val_samples, args.seed + 99991, workers=args.workers, hard_mode=True)
    print(f"[train] Synthetic generation done in {time.time() - t0:.1f}s")

    if args.finetune_dir is not None:
        r_xs, r_ys = load_real_finetune_dir(args.finetune_dir)
        print(f"[train] Loaded {len(r_ys)} real fine-tune patches from {args.finetune_dir}; oversampling 8x alongside synthetic replay")
        rep = max(1, min(16, (len(train_ys) // 3) // max(1, len(r_ys))))
        train_xs = np.concatenate([train_xs, np.repeat(r_xs, rep, axis=0)], axis=0)
        train_ys = np.concatenate([train_ys, np.repeat(r_ys, rep, axis=0)], axis=0)

    train_loader = DataLoader(
        PatchDataset(train_xs, train_ys, augment=True),
        batch_size=args.batch_size,
        shuffle=True,
        num_workers=4,
        pin_memory=(device.type == "cuda"),
        drop_last=True,
    )
    val_loader = DataLoader(
        PatchDataset(val_xs, val_ys, augment=False),
        batch_size=512,
        shuffle=False,
        num_workers=2,
        pin_memory=(device.type == "cuda"),
    )

    model = XiangqiMicroNet15(dropout=0.12).to(device)
    if args.resume is not None and args.resume.exists():
        ckpt = torch.load(args.resume, map_location=device, weights_only=True)
        model.load_state_dict(ckpt)
        print(f"[train] Resumed weights from {args.resume}")

    n_params = sum(p.numel() for p in model.parameters())
    print(f"[train] XiangqiMicroNet-15 params: {n_params:,}")

    opt = torch.optim.AdamW(model.parameters(), lr=args.lr, weight_decay=2e-4)
    sched = torch.optim.lr_scheduler.CosineAnnealingLR(opt, T_max=args.epochs, eta_min=args.lr * 0.02)
    criterion = nn.CrossEntropyLoss(label_smoothing=0.04)
    scaler = torch.amp.GradScaler("cuda", enabled=(device.type == "cuda"))

    best_acc = 0.0
    best_ckpt = args.work_dir / "best_model.pt"

    t_train = time.time()
    for epoch in range(1, args.epochs + 1):
        model.train()
        loss_sum = 0.0
        steps = 0
        for bx, by in train_loader:
            bx = bx.to(device, non_blocking=True)
            by = by.to(device, non_blocking=True)
            opt.zero_grad(set_to_none=True)
            with torch.amp.autocast("cuda", enabled=(device.type == "cuda")):
                logits = model(bx)
                loss = criterion(logits, by)
            scaler.scale(loss).backward()
            scaler.step(opt)
            scaler.update()
            loss_sum += float(loss.item())
            steps += 1
        sched.step()
        val_acc, per_cls = evaluate_model(model, val_loader, device)
        worst_cls = min(per_cls.items(), key=lambda kv: kv[1])
        print(
            f"[epoch {epoch:02d}/{args.epochs}] loss={loss_sum/max(1,steps):.4f} "
            f"val_acc={val_acc*100:.2f}% worst={worst_cls[0]}:{worst_cls[1]*100:.2f}% "
            f"lr={sched.get_last_lr()[0]:.5f}"
        )
        if val_acc >= best_acc:
            best_acc = val_acc
            torch.save(model.state_dict(), best_ckpt)

    print(f"[train] Finished {args.epochs} epochs in {time.time() - t_train:.1f}s (best FP32 val_acc={best_acc*100:.2f}%)")

    # Reload best checkpoint, export INT8 .xqocr, and generate golden-sample fixture
    model.load_state_dict(torch.load(best_ckpt, map_location="cpu", weights_only=True))
    model.cpu().eval()
    meta = export_xqocr(model, args.out_xqocr)
    print(f"[export] Wrote {args.out_xqocr} ({meta['bytes']:,} bytes = {meta['bytes']/1024:.1f} KB, {meta['weights']:,} INT8 weights)")

    q_acc = write_golden_fixture(args.out_xqocr, args.out_golden, val_xs, val_ys)
    print(f"[export] Quantized INT8 val_acc (1500 held-out) = {q_acc*100:.2f}%, golden fixture -> {args.out_golden}")


if __name__ == "__main__":
    main()
