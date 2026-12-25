"""Procedural multi-skin Chinese Xiangqi board & piece cell synthesizer for Cycle 2C Board OCR."""
from __future__ import annotations

import io
import math
import random
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, List, Optional, Sequence, Tuple

import numpy as np
from PIL import Image, ImageDraw, ImageEnhance, ImageFilter, ImageFont

from model import INPUT_SIZE, exact_bilinear_crop

REPO_ROOT = Path(__file__).resolve().parents[2]

# Glyph tables per class index (1..14) covering simplified, traditional & alternate app glyphs
CLASS_GLYPHS: Dict[int, List[Tuple[str, float]]] = {
    1: [("帅", 0.55), ("帥", 0.45)],
    2: [("仕", 0.72), ("士", 0.28)],
    3: [("相", 0.78), ("象", 0.22)],
    4: [("马", 0.45), ("馬", 0.35), ("傌", 0.20)],
    5: [("车", 0.45), ("車", 0.35), ("俥", 0.20)],
    6: [("炮", 0.55), ("砲", 0.30), ("包", 0.15)],
    7: [("兵", 1.00)],
    8: [("将", 0.55), ("將", 0.45)],
    9: [("士", 0.78), ("仕", 0.22)],
    10: [("象", 0.80), ("相", 0.20)],
    11: [("马", 0.55), ("馬", 0.45)],
    12: [("车", 0.55), ("車", 0.45)],
    13: [("炮", 0.45), ("卒", 0.0), ("砲", 0.35), ("包", 0.20)],
    14: [("卒", 1.00)],
}
# Clean 0-weight entry
CLASS_GLYPHS[13] = [("炮", 0.45), ("砲", 0.30), ("包", 0.25)]


@dataclass(frozen=True)
class BoardSkin:
    name: str
    board_rgb: Tuple[int, int, int]
    board_rgb2: Tuple[int, int, int]
    line_rgb: Tuple[int, int, int]
    frame_rgb: Tuple[int, int, int]
    river_rgb: Tuple[int, int, int]
    red_disc: Tuple[int, int, int]
    red_rim: Tuple[int, int, int]
    red_ink: Tuple[int, int, int]
    black_disc: Tuple[int, int, int]
    black_rim: Tuple[int, int, int]
    black_ink: Tuple[int, int, int]
    grain_strength: float = 0.08
    inner_ring: bool = True
    shadow_alpha: int = 80


SKINS: List[BoardSkin] = [
    # 1. 天天象棋经典浅木
    BoardSkin("tt_light_wood", (236, 203, 143), (222, 184, 118), (82, 52, 26), (62, 38, 18), (112, 74, 38),
              (248, 232, 198), (186, 134, 72), (196, 34, 24),
              (244, 228, 194), (178, 128, 70), (26, 26, 28), 0.10, True, 90),
    # 2. 天天象棋沉稳原木
    BoardSkin("tt_amber_wood", (212, 165, 98), (194, 144, 78), (68, 40, 18), (48, 28, 12), (90, 56, 28),
              (246, 224, 182), (168, 114, 56), (188, 28, 20),
              (240, 218, 176), (156, 108, 54), (20, 24, 26), 0.12, True, 95),
    # 3. 弈阶胡桃木（深色木纹）
    BoardSkin("yijie_walnut", (112, 76, 48), (86, 56, 34), (206, 168, 112), (222, 184, 126), (184, 148, 96),
              (246, 233, 208), (188, 136, 78), (192, 32, 24),
              (238, 226, 204), (156, 116, 74), (24, 24, 28), 0.12, True, 110),
    # 4. 弈阶宣纸古韵
    BoardSkin("yijie_paper", (244, 236, 218), (235, 224, 200), (74, 62, 48), (52, 42, 32), (118, 102, 82),
              (252, 247, 236), (196, 166, 122), (184, 30, 22),
              (248, 243, 232), (176, 152, 116), (28, 26, 24), 0.06, True, 70),
    # 5. 弈阶墨玉深色
    BoardSkin("yijie_jade", (30, 46, 40), (22, 36, 31), (130, 168, 150), (162, 198, 178), (112, 148, 132),
              (238, 234, 222), (164, 146, 108), (208, 48, 38),
              (42, 54, 49), (124, 158, 142), (226, 234, 224), 0.08, True, 105),
    # 6. 青花瓷/冷灰蓝
    BoardSkin("porcelain_blue", (206, 220, 232), (188, 206, 222), (48, 72, 98), (32, 52, 76), (72, 98, 124),
              (248, 250, 252), (144, 168, 194), (194, 36, 36),
              (242, 246, 250), (126, 148, 176), (24, 42, 72), 0.05, True, 75),
    # 7. 淡茶绿/翠竹
    BoardSkin("bamboo_green", (198, 216, 184), (182, 204, 168), (46, 76, 44), (32, 58, 32), (70, 102, 66),
              (250, 244, 226), (164, 142, 96), (198, 30, 24),
              (244, 240, 222), (138, 132, 94), (18, 56, 34), 0.07, True, 80),
    # 8. 暗金黑玉（棋子黑底亮字风格）
    BoardSkin("dark_gold", (40, 35, 30), (28, 24, 20), (186, 152, 88), (210, 176, 108), (154, 126, 74),
              (124, 32, 26), (218, 176, 98), (252, 236, 196),
              (38, 42, 46), (168, 148, 112), (236, 232, 220), 0.06, True, 115),
    # 9. 教学视频/象棋巫师高对比亮黄木
    BoardSkin("video_classic", (242, 214, 138), (234, 204, 126), (28, 22, 16), (18, 14, 10), (42, 34, 24),
              (252, 242, 208), (182, 130, 62), (212, 20, 18),
              (246, 236, 204), (164, 120, 60), (14, 14, 16), 0.04, False, 65),
    # 10. 天天象棋红白/黑绿双色子风格
    BoardSkin("tt_flat_green_black", (226, 196, 148), (216, 184, 136), (92, 66, 42), (70, 48, 28), (118, 88, 58),
              (250, 240, 220), (198, 72, 58), (204, 32, 24),
              (244, 238, 222), (48, 108, 74), (18, 86, 48), 0.05, True, 60),
    # 11. 印刷棋书/低饱和灰纸
    BoardSkin("print_book", (228, 224, 214), (218, 214, 204), (48, 48, 48), (32, 32, 32), (82, 82, 82),
              (250, 248, 244), (162, 54, 48), (176, 36, 32),
              (248, 246, 242), (62, 62, 64), (28, 28, 30), 0.03, True, 30),
    # 12. 暗红紫檀木（强低亮压缩考验红黑区分）
    BoardSkin("rosewood_dark", (94, 52, 42), (72, 38, 30), (192, 152, 108), (210, 172, 126), (166, 128, 90),
              (232, 210, 178), (156, 102, 62), (168, 28, 22),
              (224, 204, 176), (138, 94, 58), (26, 22, 20), 0.10, True, 95),
]


def discover_fonts() -> List[Path]:
    candidates = [
        REPO_ROOT / "app/src/main/res/font/yijie_kai.ttf",
        Path("/usr/share/fonts/opentype/noto/NotoSerifCJK-Bold.ttc"),
        Path("/usr/share/fonts/opentype/noto/NotoSerifCJK-Regular.ttc"),
        Path("/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc"),
        Path("/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"),
        Path("/usr/share/fonts/truetype/droid/DroidSansFallbackFull.ttf"),
    ]
    found = [p for p in candidates if p.exists()]
    if not found:
        raise RuntimeError("No Chinese fonts found on host for synthetic board generation!")
    return found


class FontPool:
    def __init__(self, paths: Sequence[Path]) -> None:
        self.paths = list(paths)
        self._cache: Dict[Tuple[int, int], ImageFont.FreeTypeFont] = {}

    def get(self, font_idx: int, px: int) -> ImageFont.FreeTypeFont:
        key = (font_idx, px)
        f = self._cache.get(key)
        if f is None:
            f = ImageFont.truetype(str(self.paths[font_idx]), px)
            self._cache[key] = f
        return f


def _jitter_color(rgb: Tuple[int, int, int], rng: random.Random, amp: int = 16) -> Tuple[int, int, int]:
    return (
        max(0, min(255, rgb[0] + rng.randint(-amp, amp))),
        max(0, min(255, rgb[1] + rng.randint(-amp, amp))),
        max(0, min(255, rgb[2] + rng.randint(-amp, amp))),
    )


def _pick_glyph(cls: int, rng: random.Random) -> str:
    opts = CLASS_GLYPHS[cls]
    r = rng.random()
    acc = 0.0
    for ch, w in opts:
        acc += w
        if r <= acc:
            return ch
    return opts[0][0]


def _draw_star_point(draw: ImageDraw.ImageDraw, cx: float, cy: float, cell: float, col: int, color: Tuple[int, int, int], lw: int) -> None:
    gap = cell * 0.085
    arm = cell * 0.20
    for sx in (-1, 1):
        if (col == 0 and sx < 0) or (col == 8 and sx > 0):
            continue
        for sy in (-1, 1):
            x0 = cx + sx * gap
            y0 = cy + sy * gap
            draw.line([(x0 + sx * arm, y0), (x0, y0), (x0, y0 + sy * arm)], fill=color, width=lw)


def _draw_piece(
    img: Image.Image,
    draw: ImageDraw.ImageDraw,
    cx: float,
    cy: float,
    radius: float,
    cls: int,
    skin: BoardSkin,
    font_pool: FontPool,
    font_idx: int,
    rng: random.Random,
    is_check_glow: bool = False,
) -> None:
    is_red = 1 <= cls <= 7
    disc = _jitter_color(skin.red_disc if is_red else skin.black_disc, rng, 14)
    rim = _jitter_color(skin.red_rim if is_red else skin.black_rim, rng, 14)
    ink = _jitter_color(skin.red_ink if is_red else skin.black_ink, rng, 16)

    # Check red halo
    if is_check_glow:
        halo_r = radius * 1.18
        draw.ellipse([cx - halo_r, cy - halo_r, cx + halo_r, cy + halo_r], outline=(235, 36, 24), width=max(2, int(radius * 0.16)))

    # Drop shadow
    if skin.shadow_alpha > 0:
        sh = radius * 0.08
        sh_col = (
            max(0, skin.board_rgb[0] - 75),
            max(0, skin.board_rgb[1] - 75),
            max(0, skin.board_rgb[2] - 75),
        )
        draw.ellipse([cx - radius + sh, cy - radius + sh * 1.6, cx + radius + sh, cy + radius + sh * 1.6], fill=sh_col)

    # Outer 3D bezel + disc body
    draw.ellipse([cx - radius, cy - radius, cx + radius, cy + radius], fill=rim)
    inner_r = radius * rng.uniform(0.88, 0.94)
    draw.ellipse([cx - inner_r, cy - inner_r, cx + inner_r, cy + inner_r], fill=disc)

    # Subtle top-left highlight arc
    hi_col = (min(255, disc[0] + 18), min(255, disc[1] + 18), min(255, disc[2] + 18))
    draw.arc([cx - inner_r * 0.92, cy - inner_r * 0.92, cx + inner_r * 0.92, cy + inner_r * 0.92], 200, 340, fill=hi_col, width=max(1, int(radius * 0.06)))

    # Engraved inner ring (classic Xiangqi piece feature)
    if skin.inner_ring and rng.random() < 0.88:
        ring_r = radius * rng.uniform(0.75, 0.82)
        ring_col = ink if rng.random() < 0.65 else rim
        draw.ellipse([cx - ring_r, cy - ring_r, cx + ring_r, cy + ring_r], outline=ring_col, width=max(1, int(radius * 0.055)))

    # Glyph text
    ch = _pick_glyph(cls, rng)
    font_px = max(12, int(radius * rng.uniform(1.12, 1.38)))
    font = font_pool.get(font_idx, font_px)
    bbox = draw.textbbox((0, 0), ch, font=font)
    tw = bbox[2] - bbox[0]
    th = bbox[3] - bbox[1]
    tx = cx - tw / 2.0 - bbox[0] + rng.uniform(-radius * 0.04, radius * 0.04)
    ty = cy - th / 2.0 - bbox[1] + rng.uniform(-radius * 0.04, radius * 0.04)
    # Slight stroke weight variation
    sw = 1 if (rng.random() < 0.30 and radius >= 22) else 0
    draw.text((tx, ty), ch, fill=ink, font=font, stroke_width=sw, stroke_fill=ink)


def _draw_ui_marker(
    draw: ImageDraw.ImageDraw,
    cx: float,
    cy: float,
    cell: float,
    rng: random.Random,
    is_empty: bool,
) -> None:
    """Draw realistic app UI artifacts: move brackets, selection circles, legal-move dots, arrows."""
    palette = [
        (36, 176, 232),   # cyan-blue (天天象棋)
        (42, 186, 88),    # emerald green
        (238, 178, 36),   # golden yellow
        (226, 56, 42),    # crimson red
        (250, 250, 250),  # white
    ]
    col = rng.choice(palette)
    kind = rng.random()
    lw = max(1, int(cell * rng.uniform(0.045, 0.075)))

    if kind < 0.45:
        # L-shaped corner brackets around square (both occupied and empty origin squares!)
        half = cell * rng.uniform(0.41, 0.48)
        arm = cell * rng.uniform(0.14, 0.22)
        for sx in (-1, 1):
            for sy in (-1, 1):
                x = cx + sx * half
                y = cy + sy * half
                draw.line([(x - sx * arm, y), (x, y), (x, y - sy * arm)], fill=col, width=lw)
    elif kind < 0.72:
        # Circular selection ring
        r = cell * rng.uniform(0.42, 0.49)
        draw.ellipse([cx - r, cy - r, cx + r, cy + r], outline=col, width=lw)
    elif is_empty and kind < 0.90:
        # Legal destination dot / small hollow circle on empty square
        r = cell * rng.uniform(0.11, 0.21)
        if rng.random() < 0.65:
            draw.ellipse([cx - r, cy - r, cx + r, cy + r], fill=col)
        else:
            draw.ellipse([cx - r, cy - r, cx + r, cy + r], outline=col, width=lw)
    else:
        # Partial hint arrow crossing through the cell
        ang = rng.uniform(0, 2 * math.pi)
        dx = math.cos(ang) * cell * 0.65
        dy = math.sin(ang) * cell * 0.65
        draw.line([(cx - dx, cy - dy), (cx + dx, cy + dy)], fill=col, width=max(2, int(cell * 0.11)))


def _apply_photometric_noise(img: Image.Image, rng: random.Random) -> Image.Image:
    # Brightness / contrast / saturation jitter
    if rng.random() < 0.75:
        img = ImageEnhance.Brightness(img).enhance(rng.uniform(0.76, 1.22))
    if rng.random() < 0.75:
        img = ImageEnhance.Contrast(img).enhance(rng.uniform(0.78, 1.28))
    if rng.random() < 0.65:
        img = ImageEnhance.Color(img).enhance(rng.uniform(0.68, 1.30))

    # Downscale-upscale (low-res phone / video capture)
    if rng.random() < 0.35:
        w, h = img.size
        sc = rng.uniform(0.55, 0.85)
        img = img.resize((max(16, int(w * sc)), max(16, int(h * sc))), Image.BILINEAR).resize((w, h), Image.BILINEAR)

    # Mild Gaussian blur (WeChat screenshot blur)
    if rng.random() < 0.35:
        img = img.filter(ImageFilter.GaussianBlur(radius=rng.uniform(0.3, 1.0)))

    # JPEG compression artifacts (Q38..92)
    if rng.random() < 0.70:
        buf = io.BytesIO()
        img.save(buf, format="JPEG", quality=rng.randint(38, 92))
        buf.seek(0)
        img = Image.open(buf).convert("RGB")

    return img


def generate_cell_sample(
    cls: int,
    font_pool: FontPool,
    rng: random.Random,
    hard_mode: bool = False,
) -> np.ndarray:
    """
    Synthesize a realistic 36x36 RGB cell patch for class `cls` (0..14).
    Draws at 96x96 high-res canvas with realistic board lines, river edge, palace diagonals,
    star ticks, pieces, UI rings/brackets, geometric jitter, and photometric/JPEG distortion,
    then crops with exact_bilinear_crop matching C++!
    """
    skin = rng.choice(SKINS)
    cell = rng.uniform(52.0, 66.0)
    canvas_sz = 112
    cx = canvas_sz / 2.0
    cy = canvas_sz / 2.0

    # Background with subtle wood/paper gradient + grain
    c0 = np.array(_jitter_color(skin.board_rgb, rng, 18), dtype=np.float32)
    c1 = np.array(_jitter_color(skin.board_rgb2, rng, 18), dtype=np.float32)
    t = np.linspace(0.0, 1.0, canvas_sz, dtype=np.float32)
    if rng.random() < 0.5:
        grad = c0[None, None, :] * (1.0 - t[:, None, None]) + c1[None, None, :] * t[:, None, None]
        bg = np.broadcast_to(grad, (canvas_sz, canvas_sz, 3)).copy()
    else:
        grad = c0[None, None, :] * (1.0 - t[None, :, None]) + c1[None, None, :] * t[None, :, None]
        bg = np.broadcast_to(grad, (canvas_sz, canvas_sz, 3)).copy()

    if skin.grain_strength > 0:
        noise = np.random.default_rng(rng.randint(0, 1 << 30)).normal(0.0, 255.0 * skin.grain_strength * 0.45, size=(canvas_sz, 1 if rng.random() < 0.6 else canvas_sz, 1))
        bg = np.clip(bg + noise, 0, 255)

    img = Image.fromarray(bg.astype(np.uint8), mode="RGB")
    draw = ImageDraw.Draw(img)

    # Simulate realistic intersection location (interior, edge, corner, river bank, palace, star point)
    col = rng.randint(0, 8)
    row = rng.randint(0, 9)
    line_col = _jitter_color(skin.line_rgb, rng, 14)
    frame_col = _jitter_color(skin.frame_rgb, rng, 14)
    lw = max(1, int(round(cell * rng.uniform(0.024, 0.042))))

    # Horizontal grid line
    x_left = cx if col == 0 else 0
    x_right = cx if col == 8 else canvas_sz
    draw.line([(x_left, cy), (x_right, cy)], fill=line_col, width=lw)

    # Vertical grid line (respecting Chu River between row 4 and 5 for interior cols 1..7)
    y_top = cy if row == 0 or (row == 5 and 1 <= col <= 7) else 0
    y_bot = cy if row == 9 or (row == 4 and 1 <= col <= 7) else canvas_sz
    draw.line([(cx, y_top), (cx, y_bot)], fill=line_col, width=lw)

    # Outer double frame near edges
    fgap = cell * rng.uniform(0.11, 0.16)
    flw = max(2, int(lw * 1.9))
    if col == 0:
        draw.line([(cx - fgap, max(0, cy - fgap) if row == 0 else 0), (cx - fgap, min(canvas_sz, cy + fgap) if row == 9 else canvas_sz)], fill=frame_col, width=flw)
    if col == 8:
        draw.line([(cx + fgap, max(0, cy - fgap) if row == 0 else 0), (cx + fgap, min(canvas_sz, cy + fgap) if row == 9 else canvas_sz)], fill=frame_col, width=flw)
    if row == 0:
        draw.line([(max(0, cx - fgap) if col == 0 else 0, cy - fgap), (min(canvas_sz, cx + fgap) if col == 8 else canvas_sz, cy - fgap)], fill=frame_col, width=flw)
    if row == 9:
        draw.line([(max(0, cx - fgap) if col == 0 else 0, cy + fgap), (min(canvas_sz, cx + fgap) if col == 8 else canvas_sz, cy + fgap)], fill=frame_col, width=flw)

    # Palace diagonals
    if col in (3, 4, 5) and row in (0, 1, 2, 7, 8, 9):
        in_top = row <= 2
        pr = row if in_top else row - 7
        pc = col - 3
        if pc == pr or (pc == 1 and pr == 1):
            # down-right / up-left diagonal
            dx0 = -cell if (pc > 0 and pr > 0) else 0
            dy0 = -cell if (pc > 0 and pr > 0) else 0
            dx1 = cell if (pc < 2 and pr < 2) else 0
            dy1 = cell if (pc < 2 and pr < 2) else 0
            draw.line([(cx + dx0, cy + dy0), (cx + dx1, cy + dy1)], fill=line_col, width=lw)
        if pc + pr == 2 or (pc == 1 and pr == 1):
            dx0 = cell if (pc < 2 and pr > 0) else 0
            dy0 = -cell if (pc < 2 and pr > 0) else 0
            dx1 = -cell if (pc > 0 and pr < 2) else 0
            dy1 = cell if (pc > 0 and pr < 2) else 0
            draw.line([(cx + dx0, cy + dy0), (cx + dx1, cy + dy1)], fill=line_col, width=lw)

    # Star-point ticks at cannon/pawn points
    is_star = (row in (2, 7) and col in (1, 7)) or (row in (3, 6) and col in (0, 2, 4, 6, 8))
    if is_star:
        _draw_star_point(draw, cx, cy, cell, col, line_col, lw)

    # Partial river text bleeding into river bank squares (row 4 or 5)
    if row in (4, 5) and rng.random() < 0.50:
        r_font = font_pool.get(rng.randrange(len(font_pool.paths)), max(14, int(cell * 0.56)))
        ry = cy + cell * 0.50 if row == 4 else cy - cell * 0.50
        rch = rng.choice(["楚", "河", "漢", "界", "汉"])
        bbox = draw.textbbox((0, 0), rch, font=r_font)
        draw.text((cx - (bbox[2] - bbox[0]) / 2 + rng.uniform(-cell * 0.3, cell * 0.3), ry - (bbox[3] - bbox[1]) / 2), rch, fill=skin.river_rgb, font=r_font)

    # Neighboring piece edge bleeding into cell boundary (~25% of samples)
    if rng.random() < 0.32:
        n_dir = rng.choice([(-1, 0), (1, 0), (0, -1), (0, 1)])
        n_cls = rng.randint(1, 14)
        n_rad = cell * rng.uniform(0.41, 0.47)
        _draw_piece(img, draw, cx + n_dir[0] * cell, cy + n_dir[1] * cell, n_rad, n_cls, skin, font_pool, rng.randrange(len(font_pool.paths)), rng)

    # Main piece (cls 1..14)
    if cls > 0:
        radius = cell * rng.uniform(0.39, 0.475)
        font_idx = rng.randrange(len(font_pool.paths))
        check_glow = (cls in (1, 8)) and (rng.random() < 0.22)
        _draw_piece(img, draw, cx, cy, radius, cls, skin, font_pool, font_idx, rng, is_check_glow=check_glow)

    # UI overlays (higher frequency for EMPTY hard negatives!)
    marker_prob = 0.42 if (cls == 0 and hard_mode) else (0.30 if cls == 0 else 0.22)
    if rng.random() < marker_prob:
        _draw_ui_marker(draw, cx, cy, cell, rng, is_empty=(cls == 0))

    # Mild rotation (±3.5 deg)
    if rng.random() < 0.55:
        ang = rng.uniform(-3.5, 3.5)
        img = img.rotate(ang, resample=Image.BILINEAR, center=(cx, cy), fillcolor=skin.board_rgb)

    # Photometric + JPEG degradation
    img = _apply_photometric_noise(img, rng)

    # Exact crop around (cx, cy) with 1.08*cell + realistic locator jitter (±9% shift, 0.88..1.14x scale)
    scale_j = rng.uniform(0.88, 1.14)
    aspect_j = rng.uniform(0.94, 1.06)
    win_w = cell * 1.08 * scale_j * aspect_j
    win_h = cell * 1.08 * scale_j / aspect_j
    jx = rng.uniform(-0.09, 0.09) * cell
    jy = rng.uniform(-0.09, 0.09) * cell

    arr = np.asarray(img, dtype=np.uint8)
    x0 = cx + jx - win_w / 2.0
    y0 = cy + jy - win_h / 2.0
    return exact_bilinear_crop(arr, x0, y0, x0 + win_w, y0 + win_h, INPUT_SIZE)


def render_full_board(
    board_classes: Sequence[int],
    font_pool: FontPool,
    rng: random.Random,
    skin: Optional[BoardSkin] = None,
    phone_frame: bool = False,
    wechat_bubbles: bool = False,
    black_bottom: bool = False,
) -> Tuple[Image.Image, Tuple[float, float, float, float]]:
    """
    Render a full 9x10 board screenshot (optionally inside a dirty 1080x2340 phone/WeChat screenshot!).
    `board_classes` is length 90 in row-major visual order (row 0 = top, row 9 = bottom, col 0..8 left->right).
    Returns (PIL RGB Image, (gx0, gy0, gx1, gy1)) where (gx0, gy0) is center of (col=0, row=0)
    and (gx1, gy1) is center of (col=8, row=9).
    """
    assert len(board_classes) == 90
    skin = skin or rng.choice(SKINS)
    font_idx = rng.randrange(len(font_pool.paths))

    cell = rng.uniform(82.0, 108.0)
    pad_x = cell * rng.uniform(0.70, 0.92)
    pad_y = cell * rng.uniform(0.72, 1.05)
    bw = int(round(cell * 8 + pad_x * 2))
    bh = int(round(cell * 9 + pad_y * 2))

    # Build board image
    c0 = np.array(skin.board_rgb, dtype=np.float32)
    c1 = np.array(skin.board_rgb2, dtype=np.float32)
    t = np.linspace(0.0, 1.0, bh, dtype=np.float32)
    bg = np.broadcast_to(c0[None, None, :] * (1.0 - t[:, None, None]) + c1[None, None, :] * t[:, None, None], (bh, bw, 3)).copy()
    if skin.grain_strength > 0:
        g_rng = np.random.default_rng(rng.randint(0, 1 << 30))
        bg = np.clip(bg + g_rng.normal(0.0, 255.0 * skin.grain_strength * 0.35, size=(bh, 1, 1)), 0, 255)
    bimg = Image.fromarray(bg.astype(np.uint8), mode="RGB")
    draw = ImageDraw.Draw(bimg)

    gx0, gy0 = pad_x, pad_y
    gx1, gy1 = gx0 + 8 * cell, gy0 + 9 * cell
    lw = max(2, int(round(cell * 0.028)))
    fgap = cell * 0.13

    # Outer double frame
    draw.rectangle([gx0 - fgap, gy0 - fgap, gx1 + fgap, gy1 + fgap], outline=skin.frame_rgb, width=max(3, lw * 2))
    # Horizontal lines
    for r in range(10):
        y = gy0 + r * cell
        draw.line([(gx0, y), (gx1, y)], fill=skin.line_rgb, width=lw)
    # Vertical lines (Chu River gap on cols 1..7)
    for c in range(9):
        x = gx0 + c * cell
        if c in (0, 8):
            draw.line([(x, gy0), (x, gy1)], fill=skin.line_rgb, width=lw)
        else:
            draw.line([(x, gy0), (x, gy0 + 4 * cell)], fill=skin.line_rgb, width=lw)
            draw.line([(x, gy0 + 5 * cell), (x, gy1)], fill=skin.line_rgb, width=lw)
    # Palace diagonals
    for r0, r1 in ((0, 2), (7, 9)):
        draw.line([(gx0 + 3 * cell, gy0 + r0 * cell), (gx0 + 5 * cell, gy0 + r1 * cell)], fill=skin.line_rgb, width=lw)
        draw.line([(gx0 + 5 * cell, gy0 + r0 * cell), (gx0 + 3 * cell, gy0 + r1 * cell)], fill=skin.line_rgb, width=lw)
    # Star points
    for r, c in [(2, 1), (2, 7), (7, 1), (7, 7), (3, 0), (3, 2), (3, 4), (3, 6), (3, 8), (6, 0), (6, 2), (6, 4), (6, 6), (6, 8)]:
        _draw_star_point(draw, gx0 + c * cell, gy0 + r * cell, cell, c, skin.line_rgb, lw)
    # Chu River text
    rfont = font_pool.get(font_idx, int(cell * 0.54))
    ry = gy0 + 4.5 * cell
    for ch, col_f in [("楚", 1.3), ("河", 2.7), ("漢", 5.3), ("界", 6.7)]:
        bb = draw.textbbox((0, 0), ch, font=rfont)
        draw.text((gx0 + col_f * cell - (bb[2] - bb[0]) / 2, ry - (bb[3] - bb[1]) / 2 - bb[1]), ch, fill=skin.river_rgb, font=rfont)

    # Pieces + occasional last-move UI markers
    last_from = rng.randrange(90)
    last_to = rng.randrange(90)
    for idx, cls in enumerate(board_classes):
        r, c = divmod(idx, 9)
        cx = gx0 + c * cell
        cy = gy0 + r * cell
        if cls > 0:
            _draw_piece(bimg, draw, cx, cy, cell * rng.uniform(0.42, 0.46), cls, skin, font_pool, font_idx, rng)
        if idx in (last_from, last_to) and rng.random() < 0.7:
            _draw_ui_marker(draw, cx, cy, cell, rng, is_empty=(cls == 0))

    if not phone_frame:
        return bimg, (gx0, gy0, gx1, gy1)

    # Wrap in realistic dirty mobile screenshot (status bar, player avatars, timers, WeChat bubbles, bottom buttons)
    screen_w = max(bw + rng.randint(24, 140), 1080)
    top_margin = rng.randint(280, 560)
    bot_margin = rng.randint(300, 620)
    screen_h = top_margin + bh + bot_margin
    bg_dark = rng.random() < 0.65
    screen_bg = (26, 28, 34) if bg_dark else (238, 236, 232)
    screen = Image.new("RGB", (screen_w, screen_h), screen_bg)
    sd = ImageDraw.Draw(screen)

    # Top status bar + opponent card + avatars + timer boxes
    sd.rectangle([0, 0, screen_w, 86], fill=(18, 20, 24) if bg_dark else (246, 246, 246))
    sd.rounded_rectangle([32, 110, screen_w - 32, top_margin - 24], radius=24, fill=(42, 46, 56) if bg_dark else (255, 255, 255))
    sd.ellipse([56, 130, 152, 226], fill=(210, 128, 76), outline=(245, 224, 180), width=4)
    sd.rectangle([180, 142, 460, 178], fill=(180, 184, 192) if bg_dark else (70, 74, 82))
    sd.rectangle([180, 192, 340, 218], fill=(120, 124, 134))
    sd.rounded_rectangle([screen_w - 220, 146, screen_w - 56, 212], radius=12, fill=(192, 46, 38))

    # Optional WeChat chat bubble header/footer
    if wechat_bubbles:
        sd.rounded_rectangle([96, 124, screen_w - 140, 218], radius=18, fill=(149, 236, 105))
        sd.rounded_rectangle([160, top_margin + bh + 34, screen_w - 86, top_margin + bh + 136], radius=18, fill=(255, 255, 255))

    # Bottom player bar + action buttons (grid-like rectangles that must NOT fool locator!)
    by = top_margin + bh + 160
    if by + 110 < screen_h:
        for i in range(5):
            bx0 = 40 + i * ((screen_w - 80) // 5)
            sd.rounded_rectangle([bx0 + 8, by, bx0 + (screen_w - 80) // 5 - 8, by + 94], radius=16, fill=(52, 56, 66) if bg_dark else (220, 218, 212))

    ox = (screen_w - bw) // 2 + rng.randint(-12, 12)
    oy = top_margin
    screen.paste(bimg, (ox, oy))

    # Mild realistic screenshot JPEG compression
    buf = io.BytesIO()
    screen.save(buf, format="JPEG", quality=rng.randint(62, 92))
    buf.seek(0)
    screen = Image.open(buf).convert("RGB")
    return screen, (ox + gx0, oy + gy0, ox + gx1, oy + gy1)


def fen_to_visual_classes(fen: str, black_bottom: bool = False) -> List[int]:
    """Convert Xiangqi FEN board part to 90-length visual row-major class list (row 0 = top, row 9 = bottom)."""
    char_to_cls = {
        "K": 1, "A": 2, "B": 3, "N": 4, "R": 5, "C": 6, "P": 7,
        "k": 8, "a": 9, "b": 10, "n": 11, "r": 12, "c": 13, "p": 14,
    }
    rows = fen.split()[0].split("/")
    assert len(rows) == 10
    grid: List[int] = []
    for row in rows:
        r_cells: List[int] = []
        for ch in row:
            if ch.isdigit():
                r_cells.extend([0] * int(ch))
            else:
                r_cells.append(char_to_cls[ch])
        assert len(r_cells) == 9
        grid.extend(r_cells)
    if black_bottom:
        grid = list(reversed(grid))
    return grid
