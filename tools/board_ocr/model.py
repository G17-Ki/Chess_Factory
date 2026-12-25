"""XiangqiMicroNet-15: lightweight Depthwise-Separable CNN + .xqocr INT8 exporter & reference runner."""
from __future__ import annotations

import struct
from pathlib import Path
from typing import Dict, List, Tuple

import numpy as np
import torch
import torch.nn as nn

INPUT_SIZE = 36
NUM_CLASSES = 15

# Strictly aligned with Kotlin BoardOcrClassMapping (0=EMPTY, 1..7=RED, 8..14=BLACK)
CLASS_NAMES: List[str] = [
    "EMPTY",
    "R_KING",
    "R_ADVISOR",
    "R_ELEPHANT",
    "R_HORSE",
    "R_ROOK",
    "R_CANNON",
    "R_PAWN",
    "B_KING",
    "B_ADVISOR",
    "B_ELEPHANT",
    "B_HORSE",
    "B_ROOK",
    "B_CANNON",
    "B_PAWN",
]

FEN_CHARS: List[str] = [
    ".",
    "K", "A", "B", "N", "R", "C", "P",
    "k", "a", "b", "n", "r", "c", "p",
]

OP_CONV3X3 = 1
OP_DWCONV3X3 = 2
OP_PWCONV1X1 = 3
OP_GAP = 4
OP_LINEAR = 5

ACT_NONE = 0
ACT_RELU6 = 1

XQOCR_MAGIC = b"XQOC"
XQOCR_VERSION = 1


class DepthwiseSeparableBlock(nn.Module):
    def __init__(self, in_ch: int, out_ch: int, stride: int = 1) -> None:
        super().__init__()
        self.stride = stride
        self.dw = nn.Conv2d(in_ch, in_ch, kernel_size=3, stride=stride, padding=1, groups=in_ch, bias=False)
        self.dw_bn = nn.BatchNorm2d(in_ch)
        self.dw_act = nn.ReLU6(inplace=True)
        self.pw = nn.Conv2d(in_ch, out_ch, kernel_size=1, stride=1, padding=0, bias=False)
        self.pw_bn = nn.BatchNorm2d(out_ch)
        self.pw_act = nn.ReLU6(inplace=True)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        x = self.dw_act(self.dw_bn(self.dw(x)))
        x = self.pw_act(self.pw_bn(self.pw(x)))
        return x


class XiangqiMicroNet15(nn.Module):
    """~101K params (~110 KB in per-channel INT8 .xqocr), 36x36 RGB -> 15 logits."""

    def __init__(self, dropout: float = 0.15) -> None:
        super().__init__()
        self.stem_conv = nn.Conv2d(3, 24, kernel_size=3, stride=2, padding=1, bias=False)
        self.stem_bn = nn.BatchNorm2d(24)
        self.stem_act = nn.ReLU6(inplace=True)

        self.blocks = nn.ModuleList([
            DepthwiseSeparableBlock(24, 48, stride=1),   # 18x18
            DepthwiseSeparableBlock(48, 96, stride=2),   # 9x9
            DepthwiseSeparableBlock(96, 128, stride=1),  # 9x9
            DepthwiseSeparableBlock(128, 192, stride=2), # 5x5
            DepthwiseSeparableBlock(192, 256, stride=1), # 5x5
        ])
        self.pool = nn.AdaptiveAvgPool2d(1)
        self.drop = nn.Dropout(p=dropout)
        self.head = nn.Linear(256, NUM_CLASSES, bias=True)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        x = self.stem_act(self.stem_bn(self.stem_conv(x)))
        for b in self.blocks:
            x = b(x)
        x = self.pool(x).flatten(1)
        x = self.drop(x)
        return self.head(x)


def fold_conv_bn(conv: nn.Conv2d, bn: nn.BatchNorm2d) -> Tuple[np.ndarray, np.ndarray]:
    """Fold BatchNorm2d into Conv2d weights & bias in float64 for clean numerical precision."""
    w = conv.weight.detach().cpu().numpy().astype(np.float64)
    b = conv.bias.detach().cpu().numpy().astype(np.float64) if conv.bias is not None else np.zeros(w.shape[0], dtype=np.float64)
    gamma = bn.weight.detach().cpu().numpy().astype(np.float64)
    beta = bn.bias.detach().cpu().numpy().astype(np.float64)
    mean = bn.running_mean.detach().cpu().numpy().astype(np.float64)
    var = bn.running_var.detach().cpu().numpy().astype(np.float64)
    eps = bn.eps

    inv_std = gamma / np.sqrt(var + eps)
    w_folded = w * inv_std.reshape((-1,) + (1,) * (w.ndim - 1))
    b_folded = (b - mean) * inv_std + beta
    return w_folded.astype(np.float32), b_folded.astype(np.float32)


def quantize_per_channel_int8(w: np.ndarray) -> Tuple[np.ndarray, np.ndarray]:
    """Symmetric per-output-channel INT8 quantization: w_float ~= q_int8 * scale."""
    out_ch = w.shape[0]
    flat = w.reshape(out_ch, -1)
    max_abs = np.max(np.abs(flat), axis=1)
    scales = np.where(max_abs > 1e-8, max_abs / 127.0, 1.0).astype(np.float32)
    q = np.rint(flat / scales[:, None]).clip(-127, 127).astype(np.int8).reshape(w.shape)
    return q, scales


def export_xqocr(model: XiangqiMicroNet15, out_path: Path) -> Dict[str, int]:
    """Fold BN, quantize weights per-channel to INT8, and write compact .xqocr binary."""
    model.eval()
    layers = []

    # Stem Conv3x3
    w, b = fold_conv_bn(model.stem_conv, model.stem_bn)
    q, s = quantize_per_channel_int8(w)
    layers.append((OP_CONV3X3, 3, 24, 2, ACT_RELU6, s, b, q))

    # Depthwise-Separable blocks
    for blk in model.blocks:
        w_dw, b_dw = fold_conv_bn(blk.dw, blk.dw_bn)
        # w_dw shape [C, 1, 3, 3] -> [C, 3, 3]
        q_dw, s_dw = quantize_per_channel_int8(w_dw[:, 0, :, :])
        in_c = blk.dw.in_channels
        out_c = blk.pw.out_channels
        layers.append((OP_DWCONV3X3, in_c, in_c, blk.stride, ACT_RELU6, s_dw, b_dw, q_dw))

        w_pw, b_pw = fold_conv_bn(blk.pw, blk.pw_bn)
        # w_pw shape [Out, In, 1, 1] -> [Out, In]
        q_pw, s_pw = quantize_per_channel_int8(w_pw[:, :, 0, 0])
        layers.append((OP_PWCONV1X1, in_c, out_c, 1, ACT_RELU6, s_pw, b_pw, q_pw))

    # GAP
    layers.append((OP_GAP, 256, 256, 1, ACT_NONE, None, None, None))

    # Linear Head
    w_fc = model.head.weight.detach().cpu().numpy().astype(np.float32)
    b_fc = model.head.bias.detach().cpu().numpy().astype(np.float32)
    q_fc, s_fc = quantize_per_channel_int8(w_fc)
    layers.append((OP_LINEAR, 256, NUM_CLASSES, 1, ACT_NONE, s_fc, b_fc, q_fc))

    out_path.parent.mkdir(parents=True, exist_ok=True)
    buf = bytearray()
    buf += XQOCR_MAGIC
    buf += struct.pack("<III", XQOCR_VERSION, INPUT_SIZE, len(layers))
    total_weights = 0
    for op, in_ch, out_ch, stride, act, scales, bias, q in layers:
        buf += struct.pack("<IIIII", op, in_ch, out_ch, stride, act)
        if op != OP_GAP:
            assert scales is not None and bias is not None and q is not None
            buf += scales.astype("<f4").tobytes()
            buf += bias.astype("<f4").tobytes()
            buf += q.astype(np.int8).tobytes()
            total_weights += q.size

    out_path.write_bytes(bytes(buf))
    return {"bytes": len(buf), "layers": len(layers), "weights": total_weights}


def run_xqocr_numpy(xqocr_bytes: bytes, patches_u8: np.ndarray) -> np.ndarray:
    """
    Bit-faithful reference interpreter for .xqocr binary matching the C++17 micro-kernel.
    patches_u8: uint8 array of shape [N, 36, 36, 3] (RGB).
    Returns float32 logits [N, 15].
    """
    assert patches_u8.ndim == 4 and patches_u8.shape[1:] == (INPUT_SIZE, INPUT_SIZE, 3)
    magic = xqocr_bytes[:4]
    assert magic == XQOCR_MAGIC, f"Bad magic: {magic!r}"
    version, in_size, num_layers = struct.unpack_from("<III", xqocr_bytes, 4)
    assert version == XQOCR_VERSION and in_size == INPUT_SIZE

    offset = 16
    # Convert [N, H, W, C] uint8 -> [N, C, H, W] float32 in [-1, 1]
    x = (patches_u8.astype(np.float32) / 127.5) - 1.0
    x = np.transpose(x, (0, 3, 1, 2)).copy()

    for _ in range(num_layers):
        op, in_ch, out_ch, stride, act = struct.unpack_from("<IIIII", xqocr_bytes, offset)
        offset += 20
        if op == OP_GAP:
            x = np.mean(x, axis=(2, 3), dtype=np.float32)
            continue

        scales = np.frombuffer(xqocr_bytes, dtype="<f4", count=out_ch, offset=offset).copy()
        offset += out_ch * 4
        bias = np.frombuffer(xqocr_bytes, dtype="<f4", count=out_ch, offset=offset).copy()
        offset += out_ch * 4

        if op == OP_CONV3X3:
            w_cnt = out_ch * in_ch * 9
            q = np.frombuffer(xqocr_bytes, dtype=np.int8, count=w_cnt, offset=offset).reshape(out_ch, in_ch, 3, 3)
            offset += w_cnt
            w = q.astype(np.float32) * scales[:, None, None, None]
            n, _, h, wi = x.shape
            oh = (h + 2 - 3) // stride + 1
            ow = (wi + 2 - 3) // stride + 1
            xp = np.pad(x, ((0, 0), (0, 0), (1, 1), (1, 1)), mode="constant")
            out = np.zeros((n, out_ch, oh, ow), dtype=np.float32)
            for ky in range(3):
                for kx in range(3):
                    patch = xp[:, :, ky:ky + oh * stride:stride, kx:kx + ow * stride:stride]
                    out += np.einsum("nihw,oi->nohw", patch, w[:, :, ky, kx], optimize=True)
            out += bias[None, :, None, None]
            x = np.clip(out, 0.0, 6.0) if act == ACT_RELU6 else out

        elif op == OP_DWCONV3X3:
            w_cnt = out_ch * 9
            q = np.frombuffer(xqocr_bytes, dtype=np.int8, count=w_cnt, offset=offset).reshape(out_ch, 3, 3)
            offset += w_cnt
            w = q.astype(np.float32) * scales[:, None, None]
            n, _, h, wi = x.shape
            oh = (h + 2 - 3) // stride + 1
            ow = (wi + 2 - 3) // stride + 1
            xp = np.pad(x, ((0, 0), (0, 0), (1, 1), (1, 1)), mode="constant")
            out = np.zeros((n, out_ch, oh, ow), dtype=np.float32)
            for ky in range(3):
                for kx in range(3):
                    patch = xp[:, :, ky:ky + oh * stride:stride, kx:kx + ow * stride:stride]
                    out += patch * w[None, :, ky, kx, None, None]
            out += bias[None, :, None, None]
            x = np.clip(out, 0.0, 6.0) if act == ACT_RELU6 else out

        elif op == OP_PWCONV1X1:
            w_cnt = out_ch * in_ch
            q = np.frombuffer(xqocr_bytes, dtype=np.int8, count=w_cnt, offset=offset).reshape(out_ch, in_ch)
            offset += w_cnt
            w = q.astype(np.float32) * scales[:, None]
            out = np.einsum("nihw,oi->nohw", x, w, optimize=True) + bias[None, :, None, None]
            x = np.clip(out, 0.0, 6.0) if act == ACT_RELU6 else out

        elif op == OP_LINEAR:
            w_cnt = out_ch * in_ch
            q = np.frombuffer(xqocr_bytes, dtype=np.int8, count=w_cnt, offset=offset).reshape(out_ch, in_ch)
            offset += w_cnt
            w = q.astype(np.float32) * scales[:, None]
            x = x @ w.T + bias[None, :]
            if act == ACT_RELU6:
                x = np.clip(x, 0.0, 6.0)
        else:
            raise ValueError(f"Unknown op {op}")

    assert offset == len(xqocr_bytes), f"Trailing bytes: {len(xqocr_bytes) - offset}"
    return x.astype(np.float32)


def exact_bilinear_crop(img_rgb: np.ndarray, x0: float, y0: float, x1: float, y1: float, out_size: int = INPUT_SIZE) -> np.ndarray:
    """
    Deterministic bilinear RGB crop matching C++17 board_ocr_cnn.cpp bit-for-bit.
    img_rgb: uint8 [H, W, 3]. Returns uint8 [out_size, out_size, 3].
    """
    h, w, _ = img_rgb.shape
    ys = y0 + (np.arange(out_size, dtype=np.float32) + 0.5) * (y1 - y0) / out_size - 0.5
    xs = x0 + (np.arange(out_size, dtype=np.float32) + 0.5) * (x1 - x0) / out_size - 0.5
    ys = np.clip(ys, 0.0, float(h - 1))
    xs = np.clip(xs, 0.0, float(w - 1))

    y_low = np.floor(ys).astype(np.int32)
    x_low = np.floor(xs).astype(np.int32)
    y_high = np.minimum(y_low + 1, h - 1)
    x_high = np.minimum(x_low + 1, w - 1)
    wy = (ys - y_low)[:, None, None]
    wx = (xs - x_low)[None, :, None]

    tl = img_rgb[y_low[:, None], x_low[None, :]].astype(np.float32)
    tr = img_rgb[y_low[:, None], x_high[None, :]].astype(np.float32)
    bl = img_rgb[y_high[:, None], x_low[None, :]].astype(np.float32)
    br = img_rgb[y_high[:, None], x_high[None, :]].astype(np.float32)

    top = tl * (1.0 - wx) + tr * wx
    bot = bl * (1.0 - wx) + br * wx
    val = top * (1.0 - wy) + bot * wy
    return np.clip(np.floor(val + 0.5), 0, 255).astype(np.uint8)
