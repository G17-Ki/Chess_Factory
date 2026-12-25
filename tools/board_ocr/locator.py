"""
Color-agnostic Thin-Ridge 9x10 Xiangqi Grid Locator with Dual Fingerprints:
  1. Thin-line ridge filter (erases UI card step-edges, WDL bars, status bars, and piece rims;
     illuminates both dark-on-light and light-on-dark 1-3px grid lines equally).
  2. Prefix-sum integral images + multi-band 9-tooth / 10-tooth periodic comb proposals.
  3. Exact Xiangqi Structural Verification:
     - Interior horizontal & vertical line continuity & absolute ridge strength
     - Outer border termination (eliminates ±1 col / ±1 row shifts!)
     - Dual Fingerprint 1: Chu River interior 7-col discontinuity + continuous outer cols 0 & 8
     - Dual Fingerprint 2: Both upper & lower Palace 45/135-deg thin-ridge X-diagonals vs wing cells
"""
from __future__ import annotations

from dataclasses import dataclass
from typing import List, Optional, Tuple

import numpy as np
from PIL import Image


@dataclass(frozen=True)
class GridBox:
    """Grid intersection bounding box in original image pixel coordinates:
    (x0, y0) = center of top-left intersection (col=0, row=0)
    (x1, y1) = center of bottom-right intersection (col=8, row=9)
    """
    x0: float
    y0: float
    x1: float
    y1: float
    confidence: float
    h_ratio: float
    v_ratio: float
    river_ratio: float
    palace_ratio: float

    @property
    def dx(self) -> float:
        return (self.x1 - self.x0) / 8.0

    @property
    def dy(self) -> float:
        return (self.y1 - self.y0) / 9.0


def _compute_thin_ridges(gray: np.ndarray) -> Tuple[np.ndarray, np.ndarray]:
    """
    Color-agnostic thin-line ridge detector:
      ridge(p) = max(0, |Y(p) - 0.5*(Y(p-d) + Y(p+d))| - 0.65*|Y(p-d) - Y(p+d)|)
    - Responds strongly to 1-3px straight grid lines (whether dark on light wood OR light on dark walnut/jade).
    - Strongly suppresses monotonic step edges (UI cards, WDL eval bars, status bars, piece outer rims).
    """
    h, w = gray.shape
    h_ridge = np.zeros((h, w), dtype=np.float32)
    v_ridge = np.zeros((h, w), dtype=np.float32)

    for d in (2, 3):
        # Horizontal thin ridge (varies along y)
        up = gray[:-2 * d, :]
        mid = gray[d:-d, :]
        dn = gray[2 * d:, :]
        resp_h = np.abs(mid - 0.5 * (up + dn)) - 0.65 * np.abs(up - dn)
        np.maximum(h_ridge[d:-d, :], resp_h, out=h_ridge[d:-d, :])

        # Vertical thin ridge (varies along x)
        lt = gray[:, :-2 * d]
        mc = gray[:, d:-d]
        rt = gray[:, 2 * d:]
        resp_v = np.abs(mc - 0.5 * (lt + rt)) - 0.65 * np.abs(lt - rt)
        np.maximum(v_ridge[:, d:-d], resp_v, out=v_ridge[:, d:-d])

    # Suppress isolated point/corner noise (glyph strokes have both high H & high V simultaneously)
    h_clean = np.maximum(0.0, h_ridge - 0.55 * v_ridge)
    v_clean = np.maximum(0.0, v_ridge - 0.55 * h_ridge)

    # Soft cap at 55.0 so subtle grid lines on dark themes aren't dwarfed by extreme highlights
    np.minimum(h_clean, 55.0, out=h_clean)
    np.minimum(v_clean, 55.0, out=v_clean)
    return h_clean, v_clean


def _sample_h_line(h_prefix: np.ndarray, y: int, x0: int, x1: int) -> float:
    h, w1 = h_prefix.shape
    if y < 0 or y >= h or x1 <= x0:
        return 0.0
    xa = max(0, min(w1 - 1, x0))
    xb = max(xa + 1, min(w1 - 1, x1))
    return float(h_prefix[y, xb] - h_prefix[y, xa]) / float(xb - xa)


def _sample_v_line(v_prefix: np.ndarray, x: int, y0: int, y1: int) -> float:
    h1, w = v_prefix.shape
    if x < 0 or x >= w or y1 <= y0:
        return 0.0
    ya = max(0, min(h1 - 1, y0))
    yb = max(ya + 1, min(h1 - 1, y1))
    return float(v_prefix[yb, x] - v_prefix[ya, x]) / float(yb - ya)


def _sample_h_band(h_prefix: np.ndarray, yf: float, x0: int, x1: int) -> float:
    yi = int(round(yf))
    return max(
        _sample_h_line(h_prefix, yi - 1, x0, x1),
        _sample_h_line(h_prefix, yi, x0, x1),
        _sample_h_line(h_prefix, yi + 1, x0, x1),
    )


def _sample_v_band(v_prefix: np.ndarray, xf: float, y0: int, y1: int) -> float:
    xi = int(round(xf))
    return max(
        _sample_v_line(v_prefix, xi - 1, y0, y1),
        _sample_v_line(v_prefix, xi, y0, y1),
        _sample_v_line(v_prefix, xi + 1, y0, y1),
    )


def _diag_ridge_energy(gray: np.ndarray, x0: float, y0: float, x1: float, y1: float) -> float:
    """
    Symmetric thin-ridge energy perpendicular to a 45/135-deg palace diagonal segment.
    Samples mid-segments [0.24..0.44] & [0.56..0.76] to avoid pieces seated on intersections.
    """
    h, w = gray.shape
    dx = x1 - x0
    dy = y1 - y0
    length = float(np.hypot(dx, dy))
    if length < 10.0:
        return 0.0
    nx = -dy / length
    ny = dx / length
    ts = (0.24, 0.28, 0.32, 0.36, 0.40, 0.44, 0.56, 0.60, 0.64, 0.68, 0.72, 0.76)
    best = 0.0
    for shift in (-1.0, 0.0, 1.0):
        acc = 0.0
        cnt = 0
        for t in ts:
            px = x0 + dx * t + nx * shift
            py = y0 + dy * t + ny * shift
            ix, iy = int(round(px)), int(round(py))
            # Check d=2 and d=3 symmetric thin ridge across normal
            ixp2, iyp2 = int(round(px + nx * 2.5)), int(round(py + ny * 2.5))
            ixm2, iym2 = int(round(px - nx * 2.5)), int(round(py - ny * 2.5))
            if 0 <= ix < w and 0 <= iy < h and 0 <= ixp2 < w and 0 <= iyp2 < h and 0 <= ixm2 < w and 0 <= iym2 < h:
                c = gray[iy, ix]
                p = gray[iyp2, ixp2]
                m = gray[iym2, ixm2]
                val = abs(c - 0.5 * (p + m)) - 0.65 * abs(p - m)
                if val > 0.0:
                    acc += min(val, 55.0)
                cnt += 1
        if cnt > 0:
            best = max(best, acc / cnt)
    return best


@dataclass
class _EvalResult:
    score: float
    h_ratio: float
    v_ratio: float
    river_ratio: float
    palace_ratio: float
    h_strong_rows: int
    v_strong_cols: int
    outer_river_min: float
    v_top_med: float
    v_bot_med: float
    palace_min: float
    palace_energy: float
    h_seg_coverage: float
    v_seg_coverage: float


def _eval_candidate(
    gray: np.ndarray,
    h_prefix: np.ndarray,
    v_prefix: np.ndarray,
    x0: float,
    y0: float,
    dx: float,
    dy: float,
) -> _EvalResult:
    h, w = gray.shape
    xi0 = int(round(x0))
    xi1 = int(round(x0 + 8.0 * dx))
    yi0 = int(round(y0))
    yi4 = int(round(y0 + 4.0 * dy))
    yi5 = int(round(y0 + 5.0 * dy))
    yi9 = int(round(y0 + 9.0 * dy))
    if xi0 < 0 or xi1 >= w or yi0 < 0 or yi9 >= h:
        return _EvalResult(-1e9, 0.0, 0.0, 1.0, 0.0, 0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)

    # 1. Horizontal lines (focus on interior rows 1..8 for piece-crowding robustness, plus all 0..9)
    h_lines = [_sample_h_band(h_prefix, y0 + r * dy, xi0, xi1) for r in range(10)]
    h_mids = [_sample_h_line(h_prefix, int(round(y0 + (r + 0.5) * dy)), xi0, xi1) for r in range(9)]
    h_mean = float(np.mean(h_lines))
    h_int_med = float(np.median(h_lines[1:9]))
    h_mid_mean = float(np.mean(h_mids)) + 0.8
    h_ratio = h_mean / h_mid_mean
    h_strong_rows = sum(1 for r in range(10) if h_lines[r] >= max(2.2, 0.30 * h_int_med))

    # Segment continuity along interior rows 1..8 (rejects sparse UI buttons/text!)
    seg_hits = 0
    seg_total = 0
    for r in (1, 2, 3, 4, 5, 6, 7, 8):
        yr = y0 + r * dy
        for c in range(8):
            xa = int(round(x0 + (c + 0.12) * dx))
            xb = int(round(x0 + (c + 0.88) * dx))
            seg_total += 1
            if _sample_h_band(h_prefix, yr, xa, xb) >= 2.0:
                seg_hits += 1
    h_seg_coverage = seg_hits / max(1, seg_total)

    # 2. Vertical lines (outer cols 0,8 continuous; interior cols 1..7 split by Chu River)
    v_lines: List[float] = []
    v_tops: List[float] = []
    v_bots: List[float] = []
    v_rivs: List[float] = []
    ry_a = int(round(y0 + 4.18 * dy))
    ry_b = int(round(y0 + 4.82 * dy))

    for c in range(9):
        xc = x0 + c * dx
        vt = _sample_v_band(v_prefix, xc, yi0, yi4)
        vb = _sample_v_band(v_prefix, xc, yi5, yi9)
        vr = _sample_v_band(v_prefix, xc, ry_a, ry_b)
        v_val = 0.5 * (vt + vb)
        v_lines.append(v_val)
        if 1 <= c <= 7:
            v_tops.append(vt)
            v_bots.append(vb)
            v_rivs.append(vr)

    v_riv_0 = _sample_v_band(v_prefix, x0, ry_a, ry_b)
    v_riv_8 = _sample_v_band(v_prefix, x0 + 8.0 * dx, ry_a, ry_b)
    outer_river_min = min(v_riv_0, v_riv_8)

    v_top_med = float(np.median(v_tops))
    v_bot_med = float(np.median(v_bots))
    v_half_min = min(v_top_med, v_bot_med)
    v_med = float(np.median(v_lines))
    v_strong_cols = sum(1 for c in range(9) if v_lines[c] >= max(2.2, 0.30 * v_med))

    v_mids = [
        0.5 * (
            _sample_v_line(v_prefix, int(round(x0 + (c + 0.5) * dx)), yi0, yi4)
            + _sample_v_line(v_prefix, int(round(x0 + (c + 0.5) * dx)), yi5, yi9)
        )
        for c in range(8)
    ]
    v_seg_hits = 0
    for c in range(9):
        xc = x0 + c * dx
        for r in (0, 1, 2, 3, 5, 6, 7, 8):
            ya = int(round(y0 + (r + 0.12) * dy))
            yb = int(round(y0 + (r + 0.88) * dy))
            if _sample_v_band(v_prefix, xc, ya, yb) >= 2.0:
                v_seg_hits += 1
    v_seg_coverage = v_seg_hits / 72.0

    v_mean = float(np.mean(v_lines))
    v_mid_mean = float(np.mean(v_mids)) + 0.8
    v_ratio = v_mean / v_mid_mean

    # Dual Fingerprint 1: Chu River discontinuity (median of interior cols 1..7 + outer border continuity!)
    # Also penalize if col 1 or col 7 is unbroken across river (which happens on ±1 col shift!)
    river_ratio = float(np.median(v_rivs)) / (v_half_min + 0.8)
    col1_riv_ratio = v_rivs[0] / (v_lines[1] + 0.8)
    col7_riv_ratio = v_rivs[6] / (v_lines[7] + 0.8)
    outer0_cont = min(1.0, v_riv_0 / (v_lines[0] + 0.8))
    outer8_cont = min(1.0, v_riv_8 / (v_lines[8] + 0.8))

    # Outer horizontal termination lock (eliminates ±1 col shift cleanly!)
    # Horizontal lines r=1..8 MUST be strong on [col 0..1] and [col 7..8], and weak outside [-0.85..-0.25] and [8.25..8.85]
    h_in_left = float(np.mean([_sample_h_band(h_prefix, y0 + r * dy, int(round(x0 + 0.15 * dx)), int(round(x0 + 0.85 * dx))) for r in range(1, 9)]))
    h_in_right = float(np.mean([_sample_h_band(h_prefix, y0 + r * dy, int(round(x0 + 7.15 * dx)), int(round(x0 + 7.85 * dx))) for r in range(1, 9)]))
    h_out_left = float(np.mean([_sample_h_band(h_prefix, y0 + r * dy, int(round(x0 - 0.80 * dx)), int(round(x0 - 0.25 * dx))) for r in range(1, 9)])) if x0 - 0.80 * dx >= 0 else 0.0
    h_out_right = float(np.mean([_sample_h_band(h_prefix, y0 + r * dy, int(round(x0 + 8.25 * dx)), int(round(x0 + 8.80 * dx))) for r in range(1, 9)])) if x0 + 8.80 * dx < w else 0.0
    edge_lock = (min(h_in_left, h_in_right) - 0.85 * max(h_out_left, h_out_right))

    # Dual Fingerprint 2: Upper & Lower Palace thin-ridge X-diagonals vs Wing cells
    top_pal = sorted([
        _diag_ridge_energy(gray, x0 + 3 * dx, y0 + 0 * dy, x0 + 4 * dx, y0 + 1 * dy),
        _diag_ridge_energy(gray, x0 + 4 * dx, y0 + 1 * dy, x0 + 5 * dx, y0 + 2 * dy),
        _diag_ridge_energy(gray, x0 + 5 * dx, y0 + 0 * dy, x0 + 4 * dx, y0 + 1 * dy),
        _diag_ridge_energy(gray, x0 + 4 * dx, y0 + 1 * dy, x0 + 3 * dx, y0 + 2 * dy),
    ])
    bot_pal = sorted([
        _diag_ridge_energy(gray, x0 + 3 * dx, y0 + 7 * dy, x0 + 4 * dx, y0 + 8 * dy),
        _diag_ridge_energy(gray, x0 + 4 * dx, y0 + 8 * dy, x0 + 5 * dx, y0 + 9 * dy),
        _diag_ridge_energy(gray, x0 + 5 * dx, y0 + 7 * dy, x0 + 4 * dx, y0 + 8 * dy),
        _diag_ridge_energy(gray, x0 + 4 * dx, y0 + 8 * dy, x0 + 3 * dx, y0 + 9 * dy),
    ])
    top_pal_e = float(np.mean(top_pal[1:]))  # top 3 of 4 segments
    bot_pal_e = float(np.mean(bot_pal[1:]))
    palace_energy = 0.5 * (top_pal_e + bot_pal_e)
    palace_min = min(top_pal_e, bot_pal_e)

    wing_vals = [
        _diag_ridge_energy(gray, x0 + 1 * dx, y0 + 0 * dy, x0 + 2 * dx, y0 + 1 * dy),
        _diag_ridge_energy(gray, x0 + 2 * dx, y0 + 1 * dy, x0 + 1 * dx, y0 + 2 * dy),
        _diag_ridge_energy(gray, x0 + 6 * dx, y0 + 0 * dy, x0 + 7 * dx, y0 + 1 * dy),
        _diag_ridge_energy(gray, x0 + 7 * dx, y0 + 1 * dy, x0 + 6 * dx, y0 + 2 * dy),
        _diag_ridge_energy(gray, x0 + 1 * dx, y0 + 7 * dy, x0 + 2 * dx, y0 + 8 * dy),
        _diag_ridge_energy(gray, x0 + 2 * dx, y0 + 8 * dy, x0 + 1 * dx, y0 + 9 * dy),
        _diag_ridge_energy(gray, x0 + 6 * dx, y0 + 7 * dy, x0 + 7 * dx, y0 + 8 * dy),
        _diag_ridge_energy(gray, x0 + 7 * dx, y0 + 8 * dy, x0 + 6 * dx, y0 + 9 * dy),
    ]
    wing_energy = float(np.median(wing_vals)) + 0.8
    palace_ratio = palace_energy / wing_energy

    # Balanced composite objective (every term bounded and physically meaningful!)
    grid_term = (h_mean - 0.80 * h_mid_mean) + (v_mean - 0.80 * v_mid_mean)
    river_term = (
        max(-0.5, 0.65 - river_ratio) * 14.0
        + (outer0_cont + outer8_cont) * 7.5
        - max(0.0, col1_riv_ratio - 0.55) * 12.0
        - max(0.0, col7_riv_ratio - 0.55) * 12.0
    )
    palace_term = min(18.0, max(0.0, palace_energy - wing_energy) * 1.6) + min(8.0, palace_min * 0.8)
    edge_term = max(-10.0, min(12.0, edge_lock * 1.1))
    cov_term = (h_seg_coverage + v_seg_coverage) * 6.0 + (h_strong_rows + v_strong_cols) * 0.8
    # Mild preference for larger boards when two scales tie (prevents locking onto 1/2 sub-grid)
    scale_term = (8.0 * dx / float(w)) * 4.0

    total = grid_term + river_term + palace_term + edge_term + cov_term + scale_term
    return _EvalResult(
        score=total,
        h_ratio=h_ratio,
        v_ratio=v_ratio,
        river_ratio=river_ratio,
        palace_ratio=palace_ratio,
        h_strong_rows=h_strong_rows,
        v_strong_cols=v_strong_cols,
        outer_river_min=outer_river_min,
        v_top_med=v_top_med,
        v_bot_med=v_bot_med,
        palace_min=palace_min,
        palace_energy=palace_energy,
        h_seg_coverage=h_seg_coverage,
        v_seg_coverage=v_seg_coverage,
    )


def locate_board(img: Image.Image) -> Optional[GridBox]:
    orig_w, orig_h = img.size
    if orig_w < 120 or orig_h < 120:
        return None

    # Keep shortest dimension <= 380 (so portrait 1216x2688 -> 380x840, preserving razor-sharp 1px grid lines!)
    # Also cap longest dimension <= 900 for speed.
    scale = min(1.0, 380.0 / float(min(orig_w, orig_h)), 900.0 / float(max(orig_w, orig_h)))
    w = max(96, int(round(orig_w * scale)))
    h = max(96, int(round(orig_h * scale)))
    work = img.convert("RGB").resize((w, h), Image.BILINEAR) if scale < 1.0 else img.convert("RGB")
    arr = np.asarray(work, dtype=np.float32)
    gray = 0.299 * arr[:, :, 0] + 0.587 * arr[:, :, 1] + 0.114 * arr[:, :, 2]

    h_edge, v_edge = _compute_thin_ridges(gray)

    h_prefix = np.zeros((h, w + 1), dtype=np.float32)
    np.cumsum(h_edge, axis=1, out=h_prefix[:, 1:])
    v_prefix = np.zeros((h + 1, w), dtype=np.float32)
    np.cumsum(v_edge, axis=0, out=v_prefix[1:, :])

    # Step A: Multi-band X-comb proposals (covers top-mounted, middle, bottom, and full-frame boards)
    bands = [
        (int(h * 0.02), int(h * 0.98)),
        (int(h * 0.06), int(h * 0.56)),
        (int(h * 0.12), int(h * 0.68)),
        (int(h * 0.22), int(h * 0.78)),
        (int(h * 0.34), int(h * 0.92)),
    ]
    dx_min = max(14.0, min(w * 0.055, h * 0.036))
    dx_max = min((w - 4) / 8.0, (h - 4) / 8.2)
    if dx_max <= dx_min + 1.0:
        return None

    dx_vals = np.linspace(dx_min, dx_max, 64)
    x_proposals: List[Tuple[float, float, float]] = []

    for ya, yb in bands:
        if yb - ya < 60:
            continue
        pv = (v_prefix[yb, :] - v_prefix[ya, :]) / float(yb - ya)
        pv_dil = np.maximum(pv, np.maximum(np.roll(pv, 1), np.roll(pv, -1)))
        pv_dil[0] = pv[0]
        pv_dil[-1] = pv[-1]

        band_best: List[Tuple[float, float, float]] = []
        for dx in dx_vals:
            max_x0 = int(w - 8.0 * dx) - 1
            if max_x0 <= 1:
                continue
            step_x = 1 if max_x0 < 140 else 2
            x0s = np.arange(1, max_x0, step_x, dtype=np.int32)
            cols = np.rint(x0s[:, None] + np.arange(9, dtype=np.float32)[None, :] * dx).astype(np.int32)
            mids = np.rint(x0s[:, None] + (np.arange(8, dtype=np.float32)[None, :] + 0.5) * dx).astype(np.int32)
            scores = pv_dil[cols].sum(axis=1) - 0.85 * pv[mids].sum(axis=1)
            top_idx = int(np.argmax(scores))
            band_best.append((float(scores[top_idx]), float(x0s[top_idx]), float(dx)))

        band_best.sort(key=lambda t: t[0], reverse=True)
        kept = 0
        for sc, x0, dx in band_best:
            if sc <= 1.0:
                break
            if all(abs(x0 - ox) > 6.0 or abs(dx - odx) > 2.2 for _, ox, odx in x_proposals):
                x_proposals.append((sc, x0, dx))
                kept += 1
                if kept >= 5:
                    break

    if not x_proposals:
        return None
    x_proposals.sort(key=lambda t: t[0], reverse=True)
    x_proposals = x_proposals[:16]

    # Step B: For each (x0, dx), sweep (y0, dy) using horizontal comb + O(H) Chu River vertical discontinuity lock
    full_cands: List[Tuple[float, float, float, float]] = []
    row_w = np.array([0.7, 1.1, 1.1, 1.1, 1.2, 1.2, 1.1, 1.1, 1.1, 0.7], dtype=np.float32)
    for _, x0, dx in x_proposals:
        xi0 = max(0, int(round(x0)))
        xi1 = min(w, int(round(x0 + 8.0 * dx)))
        if xi1 - xi0 < 60:
            continue
        ph = (h_prefix[:, xi1] - h_prefix[:, xi0]) / float(xi1 - xi0)
        ph_dil = np.maximum(ph, np.maximum(np.roll(ph, 1), np.roll(ph, -1)))
        ph_dil[0] = ph[0]
        ph_dil[-1] = ph[-1]

        # Precompute 1D mean vertical ridge along the 7 interior columns (c=1..7) -> drops to ~0 inside Chu River!
        int_v_prof = np.zeros(h, dtype=np.float32)
        for c in range(1, 8):
            xc = int(round(x0 + c * dx))
            c0 = max(0, xc - 1)
            c1 = min(w - 1, xc + 1)
            int_v_prof += v_edge[:, c0:c1 + 1].max(axis=1)
        int_v_prof /= 7.0
        int_v_pref = np.zeros(h + 1, dtype=np.float32)
        np.cumsum(int_v_prof, out=int_v_pref[1:])

        dy_lo = max(12.0, dx * 0.88)
        dy_hi = min(dx * 1.15, (h - 4) / 9.0)
        if dy_hi < dy_lo:
            continue
        dy_vals = np.linspace(dy_lo, dy_hi, 11)
        raw_for_x: List[Tuple[float, float, float]] = []
        for dy in dy_vals:
            max_y0 = int(h - 9.0 * dy) - 1
            if max_y0 <= 1:
                continue
            step_y = 1 if max_y0 < 200 else 2
            y0s = np.arange(1, max_y0, step_y, dtype=np.int32)
            rows = np.rint(y0s[:, None] + np.arange(10, dtype=np.float32)[None, :] * dy).astype(np.int32)
            mids = np.rint(y0s[:, None] + (np.arange(9, dtype=np.float32)[None, :] + 0.5) * dy).astype(np.int32)
            h_sc = (ph_dil[rows] * row_w[None, :]).sum(axis=1) - 0.85 * ph[mids].sum(axis=1)

            # Vectorized Chu River lock: strong interior verticals above & below, near-zero across rows 4..5
            y_r0 = y0s
            y_r4 = np.clip(np.rint(y0s + 4.0 * dy).astype(np.int32), 0, h)
            y_ra = np.clip(np.rint(y0s + 4.18 * dy).astype(np.int32), 0, h)
            y_rb = np.clip(np.rint(y0s + 4.82 * dy).astype(np.int32), 0, h)
            y_r5 = np.clip(np.rint(y0s + 5.0 * dy).astype(np.int32), 0, h)
            y_r9 = np.clip(np.rint(y0s + 9.0 * dy).astype(np.int32), 0, h)
            v_top = (int_v_pref[y_r4] - int_v_pref[y_r0]) / np.maximum(1.0, (y_r4 - y_r0).astype(np.float32))
            v_bot = (int_v_pref[y_r9] - int_v_pref[y_r5]) / np.maximum(1.0, (y_r9 - y_r5).astype(np.float32))
            v_riv = (int_v_pref[y_rb] - int_v_pref[y_ra]) / np.maximum(1.0, (y_rb - y_ra).astype(np.float32))
            riv_sc = 2.2 * (np.minimum(v_top, v_bot) - 1.8 * v_riv)

            scores = h_sc + riv_sc
            # Pick top 2 separated y0 peaks for THIS dy (never blocking other dy values!)
            order = np.argsort(scores)[::-1]
            local_kept: List[float] = []
            for idx in order:
                if scores[idx] <= 1.0:
                    break
                y0_c = float(y0s[idx])
                if all(abs(y0_c - py) > dy * 0.65 for py in local_kept):
                    local_kept.append(y0_c)
                    raw_for_x.append((float(scores[idx]), y0_c, float(dy)))
                    if len(local_kept) >= 2:
                        break

        # Sort across ALL dy by score DESCENDING first, then deduplicate!
        raw_for_x.sort(key=lambda t: t[0], reverse=True)
        kept_for_x: List[Tuple[float, float, float]] = []
        for sc, y0, dy in raw_for_x:
            if all(abs(y0 - py) > dy * 0.60 or abs(dy - pdy) > 2.5 for _, py, pdy in kept_for_x):
                kept_for_x.append((sc, y0, dy))
                full_cands.append((x0, y0, dx, dy))
                if len(kept_for_x) >= 3:
                    break

    if not full_cands:
        return None

    # Step C: Full Dual-Fingerprint scoring + ±1 col/row shift check + sub-pixel refinement
    scored = []
    for x0, y0, dx, dy in full_cands:
        res = _eval_candidate(gray, h_prefix, v_prefix, x0, y0, dx, dy)
        scored.append((res.score, x0, y0, dx, dy, res))
    scored.sort(key=lambda t: t[0], reverse=True)

    best_tuple = None
    for _, bx0, by0, bdx, bdy, bres in scored[:8]:
        x0, y0, dx, dy, cur_res = bx0, by0, bdx, bdy, bres
        # Check ±1 column AND ±1 row shifts to eliminate any off-by-one border/WDL-bar lock!
        for cshift in (-1, 0, 1):
            for rshift in (-1, 0, 1):
                if cshift == 0 and rshift == 0:
                    continue
                nx0 = x0 + cshift * dx
                ny0 = y0 + rshift * dy
                if 0 <= nx0 and nx0 + 8.0 * dx < w - 1 and 0 <= ny0 and ny0 + 9.0 * dy < h - 1:
                    r = _eval_candidate(gray, h_prefix, v_prefix, nx0, ny0, dx, dy)
                    if r.score > cur_res.score + 0.2:
                        x0, y0, cur_res = nx0, ny0, r

        for step in (2.0, 1.0, 0.5):
            improved = True
            iters = 0
            while improved and iters < 6:
                improved = False
                iters += 1
                for d_x0, d_y0, d_dx, d_dy in (
                    (step, 0, 0, 0), (-step, 0, 0, 0),
                    (0, step, 0, 0), (0, -step, 0, 0),
                    (0, 0, step * 0.25, 0), (0, 0, -step * 0.25, 0),
                    (0, 0, 0, step * 0.25), (0, 0, 0, -step * 0.25),
                    (-step * 0.5, 0, step * 0.125, 0), (step * 0.5, 0, -step * 0.125, 0),
                    (0, -step * 0.5, 0, step * 0.125), (0, step * 0.5, 0, -step * 0.125),
                ):
                    nx0, ny0, ndx, ndy = x0 + d_x0, y0 + d_y0, dx + d_dx, dy + d_dy
                    if ndx < 10.0 or ndy < 10.0 or not (0.85 <= ndy / ndx <= 1.18):
                        continue
                    r = _eval_candidate(gray, h_prefix, v_prefix, nx0, ny0, ndx, ndy)
                    if r.score > cur_res.score + 1e-4:
                        x0, y0, dx, dy, cur_res = nx0, ny0, ndx, ndy, r
                        improved = True

        if best_tuple is None or cur_res.score > best_tuple[0]:
            best_tuple = (cur_res.score, x0, y0, dx, dy, cur_res)

    assert best_tuple is not None
    score, x0, y0, dx, dy, r = best_tuple

    # Strict Physical Xiangqi Gate (0% false positives on UI cards, settings, chats, uniform tables!)
    # 1. Real periodic thin grid lines with continuity across cells (real/synth boards: hR>=3.8, vR>=7.0, cov>=0.85)
    if r.h_ratio < 2.10 or r.v_ratio < 2.50:
        return None
    if r.h_strong_rows < 8 or r.v_strong_cols < 8:
        return None
    if r.h_seg_coverage < 0.65 or r.v_seg_coverage < 0.65:
        return None
    # 2. Dual Fingerprint 1: Strong top & bottom interior verticals + unbroken outer borders + sharp Chu River drop
    if r.v_top_med < 2.8 or r.v_bot_med < 2.8:
        return None
    if r.outer_river_min < 2.2:
        return None
    if r.river_ratio > 0.55:
        return None
    # 3. Dual Fingerprint 2: Both upper & lower palace X-diagonals present & clearly above wing cells
    if r.palace_energy < 2.4 or r.palace_min < 1.4 or r.palace_ratio < 1.45:
        return None
    if score < 32.0:
        return None

    inv_sx = orig_w / float(w)
    inv_sy = orig_h / float(h)
    conf = min(
        0.99,
        max(
            0.60,
            0.40
            + 0.14 * min(2.0, r.h_ratio - 1.2)
            + 0.14 * min(2.0, r.v_ratio - 1.2)
            + 0.22 * max(0.0, 0.70 - r.river_ratio)
            + 0.12 * min(1.5, r.palace_ratio - 1.2),
        ),
    )
    return GridBox(
        x0=x0 * inv_sx,
        y0=y0 * inv_sy,
        x1=(x0 + 8.0 * dx) * inv_sx,
        y1=(y0 + 9.0 * dy) * inv_sy,
        confidence=conf,
        h_ratio=r.h_ratio,
        v_ratio=r.v_ratio,
        river_ratio=r.river_ratio,
        palace_ratio=r.palace_ratio,
    )
