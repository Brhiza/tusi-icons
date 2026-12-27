"""Deterministic 4x-supersampled compact status-bar icon renderer (10dp = 30px height).

Pure Python stdlib (zero Pillow dependency) using analytical signed-distance-field (SDF)
rasterization and exact 4x4 premultiplied-alpha box downsampling. Matches
``framework/src/iconkit/ThemeStatusBar.java`` 1:1 at the pixel level.

All tintable status-bar icons (Wi-Fi, cellular signal, companion glyphs) emit pure white
``#FFFFFF`` RGBA silhouettes so Android SystemUI ``SRC_IN`` tinting automatically handles
light and dark bars. Only ``*_dark`` variants emit ``#1E1E1E``.
"""
from __future__ import annotations

import math
import struct
import zlib

SCALE = 4
BAR_H = 30

SLEEK_STYLES = frozenset({"toast", "light", "fangwu", "minimal", "spatial", "glass", "liuli", "ios6"})
SOFT_STYLES = frozenset({"sugar", "kcute", "plush", "sticker"})
PIXEL_STYLES = frozenset({"voxel", "clearvoxel", "dotmatrix", "win95", "mac84"})
BRAUN_STYLES = frozenset({"braun"})
DECO_STYLES = frozenset({"line", "origami", "sketch", "blackgold"})


def style_family(style: str | None) -> str:
    s = (style or "").strip().lower()
    if s in SOFT_STYLES:
        return "soft"
    if s in PIXEL_STYLES:
        return "pixel"
    if s in BRAUN_STYLES:
        return "braun"
    if s in DECO_STYLES:
        return "deco"
    return "sleek"


def _sub_style(style: str | None) -> str:
    return (style or "toast").strip().lower()


def _clamp01(v: float) -> float:
    if v <= 0.0:
        return 0.0
    return 1.0 if v >= 1.0 else v


def _parse_hex(hex_color: str | None, fallback: tuple[int, int, int, int] = (38, 30, 24, 255)) -> tuple[int, int, int, int]:
    if not hex_color or not isinstance(hex_color, str):
        return fallback
    s = hex_color.strip().lstrip("#")
    if len(s) == 6:
        try:
            return (int(s[0:2], 16), int(s[2:4], 16), int(s[4:6], 16), 255)
        except ValueError:
            return fallback
    if len(s) == 8:
        try:
            return (int(s[2:4], 16), int(s[4:6], 16), int(s[6:8], 16), int(s[0:2], 16))
        except ValueError:
            return fallback
    return fallback


def _encode_rgba_png(w: int, h: int, raw: bytes) -> bytes:
    comp = zlib.compress(raw, 6)

    def chunk(ctype: bytes, data: bytes) -> bytes:
        crc = zlib.crc32(ctype)
        crc = zlib.crc32(data, crc) & 0xFFFFFFFF
        return struct.pack(">I", len(data)) + ctype + data + struct.pack(">I", crc)

    ihdr = struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", comp) + chunk(b"IEND", b"")


# ---------------------------------------------------------------------------
# Analytical SDF primitives (IEEE-754 double math, mirrored 1:1 in Java)
# ---------------------------------------------------------------------------

def _sd_round_box(px: float, py: float, x0: float, y0: float, x1: float, y1: float, r: float) -> float:
    cx = (x0 + x1) * 0.5
    cy = (y0 + y1) * 0.5
    hw = (x1 - x0) * 0.5 - r
    hh = (y1 - y0) * 0.5 - r
    dx = abs(px - cx) - hw
    dy = abs(py - cy) - hh
    ox = dx if dx > 0.0 else 0.0
    oy = dy if dy > 0.0 else 0.0
    inside = min(max(dx, dy), 0.0)
    return math.hypot(ox, oy) + inside - r


def _sd_chamfer_box(px: float, py: float, x0: float, y0: float, x1: float, y1: float, c: float) -> float:
    cx = (x0 + x1) * 0.5
    cy = (y0 + y1) * 0.5
    hw = (x1 - x0) * 0.5
    hh = (y1 - y0) * 0.5
    dx = abs(px - cx) - hw
    dy = abs(py - cy) - hh
    diag = (abs(px - cx) + abs(py - cy) - (hw + hh - c)) * 0.7071067811865476
    return max(dx, dy, diag)


def _sd_circle(px: float, py: float, cx: float, cy: float, r: float) -> float:
    return math.hypot(px - cx, py - cy) - r


def _sd_segment(px: float, py: float, ax: float, ay: float, bx: float, by: float) -> float:
    vx = bx - ax
    vy = by - ay
    wx = px - ax
    wy = py - ay
    ll = vx * vx + vy * vy
    t = 0.0 if ll <= 1e-12 else _clamp01((wx * vx + wy * vy) / ll)
    return math.hypot(wx - vx * t, wy - vy * t)


def _sd_segment_butt(px: float, py: float, ax: float, ay: float, bx: float, by: float, half_w: float) -> float:
    vx = bx - ax
    vy = by - ay
    ln = math.hypot(vx, vy)
    if ln <= 1e-12:
        return math.hypot(px - ax, py - ay) - half_w
    ux = vx / ln
    uy = vy / ln
    wx = px - ax
    wy = py - ay
    proj = wx * ux + wy * uy
    perp = abs(wx * (-uy) + wy * ux)
    d_along = max(-proj, proj - ln)
    return max(perp - half_w, d_along)


def _sd_ring_arc(px: float, py: float, cx: float, cy: float, r: float, half_t: float,
                 half_ang: float, butt: bool = False) -> float:
    dx = px - cx
    dy = py - cy
    ang = math.atan2(dx, -dy)  # 0 at 12 o'clock (straight up)
    a_abs = abs(ang)
    if a_abs <= half_ang:
        return abs(math.hypot(dx, dy) - r) - half_t
    if butt:
        d_rad = abs(math.hypot(dx, dy) - r) - half_t
        tx = cx + math.sin(half_ang) * r
        ty = cy - math.cos(half_ang) * r
        # Distance beyond angular cap plane
        nx = math.cos(half_ang)
        ny = math.sin(half_ang)
        ex = abs(dx) - (tx - cx)
        ey = dy - (ty - cy)
        d_end = ex * nx + ey * ny
        return max(d_rad, d_end)
    tx = math.sin(half_ang) * r
    ty = -math.cos(half_ang) * r
    return math.hypot(abs(dx) - tx, dy - ty) - half_t


def _sd_poly(px: float, py: float, pts: tuple[tuple[float, float], ...]) -> float:
    n = len(pts)
    min_d2 = 1e18
    inside = False
    j = n - 1
    for i in range(n):
        xi, yi = pts[i]
        xj, yj = pts[j]
        vx = xi - xj
        vy = yi - yj
        wx = px - xj
        wy = py - yj
        ll = vx * vx + vy * vy
        t = 0.0 if ll <= 1e-12 else _clamp01((wx * vx + wy * vy) / ll)
        dx = wx - vx * t
        dy = wy - vy * t
        d2 = dx * dx + dy * dy
        if d2 < min_d2:
            min_d2 = d2
        if ((yi > py) != (yj > py)) and (px < (xj - xi) * (py - yi) / (yj - yi) + xi):
            inside = not inside
        j = i
    d = math.sqrt(min_d2)
    return -d if inside else d


def _cov_aa(d: float, aa_w: float = 0.35) -> float:
    # Smooth analytical edge ramp ~0.7px total in target space
    return _clamp01(0.5 - d / max(1e-6, aa_w * 2.0))


def _bolt_poly(cx: float, cy: float, sx: float, sy: float) -> tuple[tuple[float, float], ...]:
    return (
        (cx + 1.8 * sx, cy - 8.4 * sy),
        (cx - 4.4 * sx, cy + 0.8 * sy),
        (cx - 0.3 * sx, cy + 0.8 * sy),
        (cx - 1.8 * sx, cy + 8.4 * sy),
        (cx + 4.4 * sx, cy - 0.9 * sy),
        (cx + 0.3 * sx, cy - 0.9 * sy),
    )


def _sketch_wobble(x: float, y: float, phase: float = 0.0) -> float:
    return 0.22 * math.sin(x * 0.42 + y * 0.31 + phase)


# ---------------------------------------------------------------------------
# Premultiplied-alpha supersampled canvas
# ---------------------------------------------------------------------------

class _Canvas:
    __slots__ = ("w", "h", "sw", "sh", "r", "g", "b", "a")

    def __init__(self, w: int, h: int) -> None:
        self.w = w
        self.h = h
        self.sw = w * SCALE
        self.sh = h * SCALE
        n = self.sw * self.sh
        self.r = [0.0] * n
        self.g = [0.0] * n
        self.b = [0.0] * n
        self.a = [0.0] * n

    def _blend_idx(self, idx: int, sr: float, sg: float, sb: float, sa: float) -> None:
        if sa <= 1e-5:
            return
        inv = 1.0 - sa
        self.r[idx] = sr * sa + self.r[idx] * inv
        self.g[idx] = sg * sa + self.g[idx] * inv
        self.b[idx] = sb * sa + self.b[idx] * inv
        self.a[idx] = sa + self.a[idx] * inv

    def _erase_idx(self, idx: int, erase: float) -> None:
        if erase <= 1e-5:
            return
        keep = 1.0 - erase
        self.r[idx] *= keep
        self.g[idx] *= keep
        self.b[idx] *= keep
        self.a[idx] *= keep

    def clone(self) -> "_Canvas":
        c = _Canvas.__new__(_Canvas)
        c.w = self.w
        c.h = self.h
        c.sw = self.sw
        c.sh = self.sh
        c.r = self.r[:]
        c.g = self.g[:]
        c.b = self.b[:]
        c.a = self.a[:]
        return c

    def paint_fn(self, fn, col: tuple[int, int, int, int], erase: bool = False,
                 bbox: tuple[float, float, float, float] | None = None) -> None:
        sr = col[0] / 255.0
        sg = col[1] / 255.0
        sb = col[2] / 255.0
        base_a = col[3] / 255.0
        sw = self.sw
        sh = self.sh
        inv_s = 1.0 / SCALE
        r_arr, g_arr, b_arr, a_arr = self.r, self.g, self.b, self.a
        if bbox is None:
            sx0, sy0, sx1, sy1 = 0, 0, sw, sh
        else:
            sx0 = max(0, int(math.floor(bbox[0] * SCALE)) - 1)
            sy0 = max(0, int(math.floor(bbox[1] * SCALE)) - 1)
            sx1 = min(sw, int(math.ceil(bbox[2] * SCALE)) + 1)
            sy1 = min(sh, int(math.ceil(bbox[3] * SCALE)) + 1)
        for sy in range(sy0, sy1):
            py = (sy + 0.5) * inv_s
            row = sy * sw
            for sx in range(sx0, sx1):
                px = (sx + 0.5) * inv_s
                cov = fn(px, py)
                if cov > 1e-5:
                    eff = (1.0 if cov >= 1.0 else cov) * base_a
                    if eff > 1e-5:
                        idx = row + sx
                        if erase:
                            keep = 1.0 - eff
                            r_arr[idx] *= keep
                            g_arr[idx] *= keep
                            b_arr[idx] *= keep
                            a_arr[idx] *= keep
                        else:
                            inv = 1.0 - eff
                            r_arr[idx] = sr * eff + r_arr[idx] * inv
                            g_arr[idx] = sg * eff + g_arr[idx] * inv
                            b_arr[idx] = sb * eff + b_arr[idx] * inv
                            a_arr[idx] = eff + a_arr[idx] * inv

    def sample_sparse(self, fn, bbox: tuple[float, float, float, float] | None = None) -> list[tuple[int, float]]:
        sw = self.sw
        sh = self.sh
        inv_s = 1.0 / SCALE
        if bbox is None:
            sx0, sy0, sx1, sy1 = 0, 0, sw, sh
        else:
            sx0 = max(0, int(math.floor(bbox[0] * SCALE)) - 1)
            sy0 = max(0, int(math.floor(bbox[1] * SCALE)) - 1)
            sx1 = min(sw, int(math.ceil(bbox[2] * SCALE)) + 1)
            sy1 = min(sh, int(math.ceil(bbox[3] * SCALE)) + 1)
        out: list[tuple[int, float]] = []
        for sy in range(sy0, sy1):
            py = (sy + 0.5) * inv_s
            row = sy * sw
            for sx in range(sx0, sx1):
                cov = fn((sx + 0.5) * inv_s, py)
                if cov > 1e-5:
                    out.append((row + sx, 1.0 if cov >= 1.0 else cov))
        return out

    def apply_sparse(self, sparse: list[tuple[int, float]], col: tuple[int, int, int, int], erase: bool = False) -> None:
        base_a = col[3] / 255.0
        r_arr, g_arr, b_arr, a_arr = self.r, self.g, self.b, self.a
        if erase:
            for idx, cov in sparse:
                eff = cov * base_a
                if eff > 1e-5:
                    keep = 1.0 - eff
                    r_arr[idx] *= keep
                    g_arr[idx] *= keep
                    b_arr[idx] *= keep
                    a_arr[idx] *= keep
        else:
            sr = col[0] / 255.0
            sg = col[1] / 255.0
            sb = col[2] / 255.0
            for idx, cov in sparse:
                eff = cov * base_a
                if eff > 1e-5:
                    inv = 1.0 - eff
                    r_arr[idx] = sr * eff + r_arr[idx] * inv
                    g_arr[idx] = sg * eff + g_arr[idx] * inv
                    b_arr[idx] = sb * eff + b_arr[idx] * inv
                    a_arr[idx] = eff + a_arr[idx] * inv

    def paint_pixel_grid(self, grid: tuple[str, ...], ox_px: int, oy_px: int, cell: int,
                         col: tuple[int, int, int, int], dim_col: tuple[int, int, int, int] | None = None) -> None:
        """Rasterize exact hard-edge pixel bitmap; '#' = col, '.' = skip, 'o' = dim_col."""
        sr, sg, sb, sa = col[0] / 255.0, col[1] / 255.0, col[2] / 255.0, col[3] / 255.0
        if dim_col is None:
            dr, dg, db, da = sr, sg, sb, sa * 0.34
        else:
            dr, dg, db, da = dim_col[0] / 255.0, dim_col[1] / 255.0, dim_col[2] / 255.0, dim_col[3] / 255.0
        sw = self.sw
        sh = self.sh
        for gy, row_str in enumerate(grid):
            for gx, ch in enumerate(row_str):
                if ch == ".":
                    continue
                if ch == "#":
                    cr, cg, cb, ca = sr, sg, sb, sa
                elif ch == "o":
                    cr, cg, cb, ca = dr, dg, db, da
                else:
                    continue
                x0 = max(0, (ox_px + gx * cell) * SCALE)
                y0 = max(0, (oy_px + gy * cell) * SCALE)
                x1 = min(sw, (ox_px + (gx + 1) * cell) * SCALE)
                y1 = min(sh, (oy_px + (gy + 1) * cell) * SCALE)
                for sy in range(y0, y1):
                    row = sy * sw
                    for sx in range(x0, x1):
                        self._blend_idx(row + sx, cr, cg, cb, ca)

    def to_png(self) -> bytes:
        w, h, sw = self.w, self.h, self.sw
        r_arr, g_arr, b_arr, a_arr = self.r, self.g, self.b, self.a
        raw = bytearray(h * (1 + w * 4))
        inv_n = 1.0 / (SCALE * SCALE)
        for y in range(h):
            out_row = y * (1 + w * 4) + 1
            for x in range(w):
                sr = sg = sb = sa = 0.0
                for dy in range(SCALE):
                    hi_row = (y * SCALE + dy) * sw
                    for dx in range(SCALE):
                        idx = hi_row + x * SCALE + dx
                        sr += r_arr[idx]
                        sg += g_arr[idx]
                        sb += b_arr[idx]
                        sa += a_arr[idx]
                pa = sa * inv_n
                off = out_row + x * 4
                if pa > 1e-4:
                    rr = (sr * inv_n) / pa
                    gg = (sg * inv_n) / pa
                    bb = (sb * inv_n) / pa
                    raw[off] = min(255, max(0, int(math.floor(rr * 255.0 + 0.5))))
                    raw[off + 1] = min(255, max(0, int(math.floor(gg * 255.0 + 0.5))))
                    raw[off + 2] = min(255, max(0, int(math.floor(bb * 255.0 + 0.5))))
                    raw[off + 3] = min(255, max(0, int(math.floor(pa * 255.0 + 0.5))))
        return _encode_rgba_png(w, h, bytes(raw))


# ---------------------------------------------------------------------------
# Hand-crafted 3px-grid pixel bitmaps (exact 10-row height = 30px)
# ---------------------------------------------------------------------------

_PX_WIFI_ARC3 = (
    "..............",
    "..##########..",
    ".#..........#.",
)
_PX_WIFI_ARC2 = (
    "...########...",
    "..#........#..",
)
_PX_WIFI_ARC1 = (
    "....######....",
    "...#......#...",
)
_PX_WIFI_DOT = (
    "......##......",
    "......##......",
)


def _pixel_wifi_grid(level: int, double_wifi: bool = False, unavailable: bool = False) -> tuple[str, ...]:
    def row(s: str, active: bool) -> str:
        return s if active else s.replace("#", "o")

    rows = [
        row("...########...", level >= 3),
        row(".##........##.", level >= 3),
        row("#............#", level >= 3),
        row("....######....", level >= 2),
        row("..##......##..", level >= 2),
        "..............",
        row(".....####.....", level >= 1),
        row("....#....#....", level >= 1),
        row("......##......", level >= 0 and not unavailable),
        row("......##......", level >= 0 and not unavailable),
    ]
    if unavailable:
        r_list = [list(r) for r in rows]
        for gy in range(5, 10):
            for gx in range(9, 14):
                r_list[gy][gx] = "."
        for gx, gy in ((10, 6), (12, 6), (11, 7), (10, 8), (12, 8)):
            r_list[gy][gx] = "#"
        rows = ["".join(r) for r in r_list]
    elif double_wifi:
        r_list = [list(r) for r in rows]
        for gx, gy in ((0, 8), (0, 9), (1, 9), (13, 8), (13, 9), (12, 9)):
            r_list[gy][gx] = "#"
        rows = ["".join(r) for r in r_list]
    return tuple(rows)


def _pixel_signal_grid(level: int, total_bars: int = 4, combine: bool = False) -> tuple[str, ...]:
    # 12 cols wide (36px), 10 rows tall (30px)
    grid = [["."] * 12 for _ in range(10)]
    if total_bars == 5:
        for b_idx, bh in enumerate((2, 3, 5, 7, 8)):
            c = 1 + b_idx * 2
            ch = "#" if b_idx < level else "o"
            for r in range(9 - bh, 9):
                grid[r][c] = ch
    else:
        cols = ((1, 2), (4, 5), (7, 8), (10, 11))
        heights = (3, 5, 7, 8)
        for b_idx, (c_pair, bh) in enumerate(zip(cols, heights)):
            ch = "#" if b_idx < level else "o"
            for r in range(9 - bh, 9):
                for c in c_pair:
                    grid[r][c] = ch
    if combine:
        for c in (1, 2, 4, 5, 7, 8):
            grid[9][c] = "#" if level > 0 else "o"
    return tuple("".join(r) for r in grid)


_PX_GLYPHS: dict[str, tuple[str, ...]] = {
    "wifi_in": (
        ".......",
        "...#...",
        "...#...",
        "...#...",
        "#..#..#",
        ".#.#.#.",
        "..###..",
        "...#...",
        ".......",
    ),
    "wifi_out": (
        ".......",
        "...#...",
        "..###..",
        ".#.#.#.",
        "#..#..#",
        "...#...",
        "...#...",
        "...#...",
        ".......",
    ),
    "wifi_inout": (
        "...........",
        "..#........",
        ".###....#..",
        "#.#.#...#..",
        "..#.....#..",
        "..#...#.#.#",
        "..#....###.",
        "........#..",
        "...........",
    ),
    "wifi_6": (
        "...........",
        "...#####...",
        "..#........",
        ".#.........",
        ".#.#####...",
        ".##....##..",
        ".#......#..",
        ".#......#..",
        "..#....#...",
        "...####....",
        "...........",
    ),
    "hotspot": (
        "...........",
        "..##...##..",
        ".#..###..#.",
        "#..#.#.#..#",
        ".#..###..#.",
        "..#..#..#..",
        ".....#.....",
        ".....#.....",
        ".....#.....",
        "....###....",
        "...........",
    ),
    "alarm": (
        ".##.....##.",
        "#..#####..#",
        "..#..#..#..",
        ".#...#...#.",
        ".#...#...#.",
        ".#...###.#.",
        ".#.......#.",
        ".#.......#.",
        "..#.....#..",
        "..#######..",
        ".#.......#.",
    ),
    "bluetooth": (
        ".......",
        "...#...",
        "...##..",
        ".#.#.#.",
        "..###..",
        "...#...",
        "..###..",
        ".#.#.#.",
        "...##..",
        "...#...",
        ".......",
    ),
    "bt_connected": (
        ".......",
        "...#...",
        "...##..",
        ".#.#.#.",
        "..###..",
        "#..#..#",
        "..###..",
        ".#.#.#.",
        "...##..",
        "...#...",
        ".......",
    ),
    "silent": (
        ".#...#.....",
        "..#.###....",
        "..#.#..#...",
        "..##...#...",
        "..#.#..#...",
        ".#...#.#...",
        ".#...##.#..",
        ".######..#.",
        ".....#....#",
        "...........",
        "...........",
    ),
    "vibrate": (
        "...........",
        "...#####...",
        ".#.#...#.#.",
        "#..#...#..#",
        ".#.#...#.#.",
        "#..#...#..#",
        ".#.#...#.#.",
        "#..#...#..#",
        ".#.#...#.#.",
        "...#####...",
        "...........",
    ),
    "dnd": (
        "...........",
        "...#####...",
        "..#######..",
        ".#########.",
        ".#########.",
        ".##.....##.",
        ".#########.",
        ".#########.",
        "..#######..",
        "...#####...",
        "...........",
    ),
    "vpn": (
        "...........",
        "...........",
        "...........",
        "..###......",
        ".#...#.....",
        ".#...######",
        ".#...#.#.#.",
        "..###..#.#.",
        "...........",
        "...........",
        "...........",
    ),
    "airplane": (
        ".....#.....",
        "....###....",
        "....###....",
        "...#####...",
        ".#########.",
        "##..###..##",
        "....###....",
        "....###....",
        "...#####...",
        "..#..#..#..",
        "...........",
    ),
    "headset": (
        "...........",
        "...#####...",
        "..#.....#..",
        ".#.......#.",
        ".#.......#.",
        "##.......##",
        "##.......##",
        "##.......##",
        ".#.......#.",
        "...........",
        "...........",
    ),
    "headset_mic": (
        "...........",
        "...#####...",
        "..#.....#..",
        ".#.......#.",
        ".#.......#.",
        "##.......##",
        "##.......##",
        "##.......##",
        "........#..",
        "....#####..",
        "...........",
    ),
    "no_sim": (
        "#..####....",
        ".#.#...#...",
        "..#.....#..",
        "..##....#..",
        "..#.#...#..",
        "..#..#..#..",
        "..#...#.#..",
        "..#....##..",
        "..######.#.",
        "..........#",
        "...........",
    ),
    "sim_off": (
        "..#####.#..",
        ".#.....#...",
        ".#....#.#..",
        ".#...#..#..",
        ".#..#...#..",
        ".#.#....#..",
        ".##.....#..",
        ".#......#..",
        "..######...",
        "...........",
        "...........",
    ),
    "hd": (
        "...........",
        "...........",
        "...........",
        "#..#.####..",
        "#..#.#...#.",
        "####.#...#.",
        "#..#.#...#.",
        "#..#.####..",
        "...........",
        "...........",
        "...........",
    ),
    "volte": (
        "...........",
        "...........",
        "...........",
        "#...#.###..",
        "#...#.#..#.",
        ".#.#..#..#.",
        ".#.#..#..#.",
        "..#...###..",
        "...........",
        "...........",
        "...........",
    ),
}


# ---------------------------------------------------------------------------
# Compact Battery Renderer (strict height = 30px = 10dp)
# ---------------------------------------------------------------------------

def battery_size(kind: str) -> tuple[int, int]:
    if kind == "percent_in_charge":
        return (66, BAR_H)
    if kind == "percent_in":
        return (56, BAR_H)
    if kind in ("engine", "flash"):
        return (46, BAR_H)
    return (42, BAR_H)


def _battery_colors(level: int, white: bool, kind: str, style: str,
                    text_primary_light: str, accent: str | None) -> tuple[
                        tuple[int, int, int, int],
                        tuple[int, int, int, int],
                        tuple[int, int, int, int],
                        tuple[int, int, int, int],
                    ]:
    sub = _sub_style(style)
    is_percent_in = kind in ("percent_in", "percent_in_charge")
    is_save = kind in ("save", "save_charge")
    is_charge = kind in ("charge", "engine", "flash", "percent_in_charge", "save_charge")
    if white:
        stroke = (255, 255, 255, 255)
        trough = (255, 255, 255, 38 if is_percent_in else 58)
        fill_a = 145 if is_percent_in else 255
        if sub == "blackgold" and is_charge:
            fill = (242, 220, 159, fill_a)
            bolt = (242, 220, 159, 255)
        elif sub == "braun" and is_charge:
            fill = (255, 255, 255, fill_a)
            bolt = (232, 106, 48, 255)
        else:
            fill = (255, 255, 255, fill_a)
            bolt = (255, 255, 255, 255)
        return stroke, trough, fill, bolt

    txt = _parse_hex(text_primary_light, (38, 30, 24, 255))
    if sub == "blackgold":
        stroke = (28, 24, 20, 255)
    elif sub == "braun":
        stroke = (38, 38, 36, 255)
    else:
        stroke = (txt[0], txt[1], txt[2], 255)
    trough = (stroke[0], stroke[1], stroke[2], 22 if is_percent_in else 32)
    fill_a = 125 if is_percent_in else 255

    if is_save:
        base = (212, 138, 43)
        bolt_rgb = (212, 138, 43)
    elif kind == "flash":
        base = (201, 71, 18) if sub == "braun" else ((224, 159, 62) if sub == "blackgold" else (217, 107, 39))
        bolt_rgb = base
    elif kind == "engine":
        base = (214, 180, 108) if sub == "blackgold" else (212, 138, 43)
        bolt_rgb = base
    elif is_charge:
        if sub == "braun":
            base = (201, 71, 18)
        elif sub == "blackgold":
            base = (214, 180, 108)
        else:
            base = (52, 152, 92)
        bolt_rgb = base
    elif level <= 3:
        base = (201, 71, 18) if sub == "braun" else (201, 74, 56)
        bolt_rgb = base
    else:
        if sub == "blackgold":
            base = (196, 160, 86)
        elif sub == "braun":
            base = (46, 46, 44)
        else:
            base = (txt[0], txt[1], txt[2])
        bolt_rgb = base
    return stroke, trough, (base[0], base[1], base[2], fill_a), (bolt_rgb[0], bolt_rgb[1], bolt_rgb[2], 255)


def _render_pixel_battery_levels(levels, white: bool, kind: str, style: str,
                                  text_primary_light: str, accent: str | None) -> list[bytes]:
    w, h = battery_size(kind)
    stroke, trough, _, bolt_col = _battery_colors(10, white, kind, style, text_primary_light, accent)
    is_double = kind in ("engine", "flash")
    is_charge_inside = kind in ("charge", "engine", "flash", "save_charge")
    is_percent_in = kind in ("percent_in", "percent_in_charge")
    is_left_bolt = kind == "percent_in_charge"
    base = _Canvas(w, h)

    sub = _sub_style(style)
    is_dotmatrix = sub == "dotmatrix"
    if is_left_bolt:
        body_x0, body_x1 = 12, 60
        nub_x0, nub_x1 = 61, 63
        mini_bolt = (
            "...##",
            "..##.",
            ".##..",
            "#####",
            "..##.",
            ".##..",
            "#....",
        )
        base.paint_pixel_grid(mini_bolt, 1, 8, 2, bolt_col)
    elif kind == "percent_in":
        body_x0, body_x1 = 1, 49
        nub_x0, nub_x1 = 50, 52
    elif is_double:
        body_x0, body_x1 = 1, 40
        nub_x0, nub_x1 = 41, 43
    else:
        body_x0, body_x1 = 1, 36
        nub_x0, nub_x1 = 37, 39

    outer_y0 = 2.0 if is_percent_in else 6.0
    outer_y1 = 28.0 if is_percent_in else 24.0
    inner_y0 = 4.0 if is_percent_in else 8.0
    inner_y1 = 26.0 if is_percent_in else 22.0

    def _in_outer_chamfer(px: float, py: float) -> bool:
        if not (body_x0 <= px <= body_x1 and outer_y0 <= py <= outer_y1):
            return False
        if is_dotmatrix:
            if (px < body_x0 + 2.0 or px > body_x1 - 2.0) and (py < outer_y0 + 2.0 or py > outer_y1 - 2.0):
                return False
        return True

    def _in_hole_chamfer(px: float, py: float) -> bool:
        if not ((body_x0 + 2.0) <= px <= (body_x1 - 2.0) and inner_y0 <= py <= inner_y1):
            return False
        if is_dotmatrix and not is_percent_in:
            if (px < body_x0 + 4.0 or px > body_x1 - 4.0) and (py < inner_y0 + 2.0 or py > inner_y1 - 2.0):
                return False
        return True

    def shell_cov(px: float, py: float) -> float:
        in_out = _in_outer_chamfer(px, py)
        in_hole = _in_hole_chamfer(px, py)
        in_nub = nub_x0 <= px <= nub_x1 and 11.0 <= py <= 19.0
        return 1.0 if ((in_out and not in_hole) or in_nub) else 0.0

    def trough_cov(px: float, py: float) -> float:
        return 1.0 if _in_hole_chamfer(px, py) else 0.0

    base.paint_fn(shell_cov, stroke, bbox=(body_x0, outer_y0 - 0.5, nub_x1, outer_y1 + 0.5))
    base.paint_fn(trough_cov, trough, bbox=(body_x0 + 1.5, inner_y0 - 0.5, body_x1 - 1.5, inner_y1 + 0.5))

    ix0 = body_x0 + 4.0
    ix1 = body_x1 - 4.0
    halo_sp: list[tuple[int, float]] | None = None
    bolt_sp: list[tuple[int, float]] | None = None
    if is_charge_inside:
        bcx = (body_x0 + body_x1) * 0.5
        if is_double:
            polys = (_bolt_poly(bcx - 4.4, 15.0, 0.60, 0.64), _bolt_poly(bcx + 4.4, 15.0, 0.60, 0.64))
        else:
            polys = (_bolt_poly(bcx, 15.0, 0.74, 0.70),)
        bb = (bcx - 12.0, 6.0, bcx + 12.0, 24.0)

        def halo_cov(px: float, py: float) -> float:
            for poly in polys:
                if _sd_poly(px, py, poly) <= 1.15:
                    return 1.0
            return 0.0

        def bolt_cov(px: float, py: float) -> float:
            qx = math.floor(px) + 0.5
            qy = math.floor(py) + 0.5
            for poly in polys:
                if _sd_poly(qx, qy, poly) <= 0.15:
                    return 1.0
            return 0.0

        halo_sp = base.sample_sparse(halo_cov, bbox=bb)
        bolt_sp = base.sample_sparse(bolt_cov, bbox=bb)

    out: list[bytes] = []
    seg_count = max(1, int((ix1 - ix0) // 4.0))
    for raw_lvl in levels:
        lvl = max(0, min(19, int(raw_lvl)))
        _, _, fill, b_col = _battery_colors(lvl, white, kind, style, text_primary_light, accent)
        ratio = _clamp01((lvl + 1) / 20.0)
        cv = base.clone()
        if is_percent_in:
            # Thin bottom progress strip strictly below centered digits (y=6..23)
            fill_x1 = ix0 + max(3.0, (ix1 - ix0) * ratio)
            cv.paint_fn(lambda px, py, fx=fill_x1: 1.0 if (24.5 <= py <= 26.0 and ix0 <= px <= fx) else 0.0,
                        fill, bbox=(ix0, 24.0, fill_x1, 26.5))
        elif is_charge_inside:
            fill_x1 = ix0 + max(3.0, (ix1 - ix0) * ratio)
            cv.paint_fn(lambda px, py, fx=fill_x1: 1.0 if (9.0 <= py <= 21.0 and ix0 <= px <= fx and _in_hole_chamfer(px, py)) else 0.0,
                        fill, bbox=(ix0, 8.5, fill_x1, 21.5))
        else:
            filled_segs = max(1, int(math.ceil(ratio * seg_count)))

            def fill_cov(px: float, py: float, fs=filled_segs) -> float:
                if not (9.0 <= py <= 21.0 and ix0 <= px <= ix1 and _in_hole_chamfer(px, py)):
                    return 0.0
                rel = px - ix0
                idx = int(rel // 4.0)
                return 1.0 if ((rel - idx * 4.0) < 3.0 and idx < fs) else 0.0

            cv.paint_fn(fill_cov, fill, bbox=(ix0, 8.5, ix1, 21.5))
        if halo_sp is not None and bolt_sp is not None:
            cv.apply_sparse(halo_sp, (0, 0, 0, 255), erase=True)
            cv.apply_sparse(bolt_sp, b_col)
        out.append(cv.to_png())
    return out


def _render_battery_levels(levels, white: bool, kind: str = "normal", style: str = "toast",
                           text_primary_light: str = "#FF261E18", accent: str | None = None) -> list[bytes]:
    fam = style_family(style)
    sub = _sub_style(style)
    if fam == "pixel":
        return _render_pixel_battery_levels(levels, white, kind, style, text_primary_light, accent)

    w, h = battery_size(kind)
    stroke, trough, _, bolt_col = _battery_colors(10, white, kind, style, text_primary_light, accent)
    is_double = kind in ("engine", "flash")
    is_charge_inside = kind in ("charge", "engine", "flash", "save_charge")
    is_percent_in = kind in ("percent_in", "percent_in_charge")
    is_left_bolt = kind == "percent_in_charge"

    if fam == "soft":
        body_r, fill_r, stroke_w, gap = 8.0, 5.0, 1.65, 1.05
        nub_w, nub_h, nub_r = 2.6, 6.0, 1.3
    elif fam == "braun":
        body_r, fill_r, stroke_w, gap = 2.6, 1.0, 1.50, 1.15
        nub_w, nub_h, nub_r = 2.5, 6.6, 0.6
    elif fam == "deco":
        body_r, fill_r, stroke_w, gap = 3.6, 1.4, 1.40 if sub == "line" else 1.50, 1.15
        nub_w, nub_h, nub_r = 2.4, 6.4, 0.6
    else:  # sleek
        body_r, fill_r, stroke_w, gap = 5.0, 2.4, 1.50, 1.10
        nub_w, nub_h, nub_r = 2.5, 6.6, 1.25

    if is_percent_in:
        stroke_w = 1.35
        body_r = min(body_r, 4.5)

    by0 = 2.5 if is_percent_in else 6.0
    by1 = 27.5 if is_percent_in else 24.0
    if is_left_bolt:
        bx0, bx1 = 12.0, 59.5
        nub_x0, nub_x1 = 61.0, 61.0 + nub_w
    elif kind == "percent_in":
        bx0, bx1 = 1.0, 49.0
        nub_x0, nub_x1 = 50.5, 50.5 + nub_w
    elif is_double:
        bx0, bx1 = 1.5, 40.5
        nub_x0, nub_x1 = 42.0, 42.0 + nub_w
    else:
        bx0, bx1 = 1.5, 36.5
        nub_x0, nub_x1 = 38.0, 38.0 + nub_w
    nub_y0 = 15.0 - nub_h * 0.5
    nub_y1 = 15.0 + nub_h * 0.5

    def body_sdf(px: float, py: float, x0: float, y0: float, x1: float, y1: float, r: float) -> float:
        d = _sd_chamfer_box(px, py, x0, y0, x1, y1, r) if fam == "deco" else _sd_round_box(px, py, x0, y0, x1, y1, r)
        if sub == "sketch":
            d += _sketch_wobble(px, py, 0.4)
        return d

    base = _Canvas(w, h)
    in_r = max(0.0, body_r - stroke_w)

    def frame_cov(px: float, py: float) -> float:
        d_out = body_sdf(px, py, bx0, by0, bx1, by1, body_r)
        d_in = body_sdf(px, py, bx0 + stroke_w, by0 + stroke_w, bx1 - stroke_w, by1 - stroke_w, in_r)
        d_ring = max(d_out, -d_in)
        if sub == "line" and (bx0 + 6.0) < px < (bx0 + 11.5) and py > by1 - 3.5:
            return 0.0
        return _cov_aa(d_ring, 0.25)

    base.paint_fn(frame_cov, stroke, bbox=(bx0 - 1.0, by0 - 1.0, bx1 + 1.0, by1 + 1.0))

    if sub == "blackgold":
        bevel_col = (214, 180, 108, 220) if not white else (242, 220, 159, 175)

        def bevel_cov(px: float, py: float) -> float:
            d1 = _sd_chamfer_box(px, py, bx0 + stroke_w + 0.5, by0 + stroke_w + 0.5,
                                 bx1 - stroke_w - 0.5, by1 - stroke_w - 0.5, max(0.5, body_r - 1.8))
            d2 = _sd_chamfer_box(px, py, bx0 + stroke_w + 1.25, by0 + stroke_w + 1.25,
                                 bx1 - stroke_w - 1.25, by1 - stroke_w - 1.25, max(0.3, body_r - 2.3))
            return _cov_aa(max(d1, -d2), 0.22)

        base.paint_fn(bevel_cov, bevel_col, bbox=(bx0 + stroke_w, by0 + stroke_w, bx1 - stroke_w, by1 - stroke_w))

    nub_col = (201, 71, 18, 255) if (sub == "braun" and not white) else (
        (232, 106, 48, 255) if (sub == "braun" and white) else stroke
    )
    base.paint_fn(lambda px, py: _cov_aa(_sd_round_box(px, py, nub_x0, nub_y0, nub_x1, nub_y1, nub_r), 0.25),
                  nub_col, bbox=(nub_x0 - 1.0, nub_y0 - 1.0, nub_x1 + 1.0, nub_y1 + 1.0))

    tx0, ty0 = bx0 + stroke_w + (0.55 if sub == "line" else 0.2), by0 + stroke_w + (0.55 if sub == "line" else 0.2)
    tx1, ty1 = bx1 - stroke_w - (0.55 if sub == "line" else 0.2), by1 - stroke_w - (0.55 if sub == "line" else 0.2)
    base.paint_fn(lambda px, py: _cov_aa(body_sdf(px, py, tx0, ty0, tx1, ty1, max(0.4, body_r - stroke_w)), 0.22),
                  trough, bbox=(tx0 - 1.0, ty0 - 1.0, tx1 + 1.0, ty1 + 1.0))

    if is_left_bolt:
        mini_poly = _bolt_poly(6.0, 15.0, 0.74, 0.72)
        base.paint_fn(lambda px, py: _cov_aa(_sd_poly(px, py, mini_poly), 0.22), bolt_col, bbox=(1.0, 7.0, 12.0, 23.0))

    halo_sp: list[tuple[int, float]] | None = None
    bolt_sp: list[tuple[int, float]] | None = None
    if is_charge_inside:
        bcx = (bx0 + bx1) * 0.5
        if is_double:
            polys = (_bolt_poly(bcx - 4.2, 15.0, 0.58, 0.64), _bolt_poly(bcx + 4.2, 15.0, 0.58, 0.64))
        else:
            polys = (_bolt_poly(bcx, 15.0, 0.72, 0.70),)
        bb = (bcx - 12.0, 6.0, bcx + 12.0, 24.0)

        def halo_cov(px: float, py: float) -> float:
            best = 1e9
            for poly in polys:
                d = _sd_poly(px, py, poly) - 1.00
                if d < best:
                    best = d
            return _cov_aa(best, 0.22)

        def bolt_cov(px: float, py: float) -> float:
            best = 1e9
            for poly in polys:
                d = _sd_poly(px, py, poly)
                if d < best:
                    best = d
            return _cov_aa(best, 0.22)

        halo_sp = base.sample_sparse(halo_cov, bbox=bb)
        bolt_sp = base.sample_sparse(bolt_cov, bbox=bb)

    ix0 = bx0 + stroke_w + gap
    iy0 = by0 + stroke_w + gap
    ix1 = bx1 - stroke_w - gap
    iy1 = by1 - stroke_w - gap
    out: list[bytes] = []
    for raw_lvl in levels:
        lvl = max(0, min(19, int(raw_lvl)))
        _, _, fill, b_col = _battery_colors(lvl, white, kind, style, text_primary_light, accent)
        ratio = _clamp01((lvl + 1) / 20.0)
        fill_x1 = ix0 + max(2.8, (ix1 - ix0) * ratio)
        cv = base.clone()
        if is_percent_in:
            # Thin bottom progress bar strictly below centered digits (y=6..23)
            sy0, sy1 = 24.6, 26.0
            eff_r = min(0.65, (fill_x1 - ix0) * 0.45)
            cv.paint_fn(lambda px, py, fx=fill_x1, er=eff_r: _cov_aa(_sd_round_box(px, py, ix0, sy0, fx, sy1, er), 0.22),
                        fill, bbox=(ix0 - 1.0, sy0 - 1.0, fill_x1 + 1.0, sy1 + 1.0))
        elif fam == "braun" and not is_charge_inside:
            seg_n = 5
            seg_gap = 1.25
            seg_w = ((ix1 - ix0) - (seg_n - 1) * seg_gap) / seg_n
            active_n = max(1, int(math.ceil(ratio * seg_n)))

            def braun_fill_cov(px: float, py: float, an=active_n) -> float:
                best = 1e9
                for si in range(an):
                    sx0 = ix0 + si * (seg_w + seg_gap)
                    d = _sd_round_box(px, py, sx0, iy0, sx0 + seg_w, iy1, fill_r)
                    if d < best:
                        best = d
                return _cov_aa(best, 0.22)

            max_x = ix0 + active_n * (seg_w + seg_gap) + 1.0
            cv.paint_fn(braun_fill_cov, fill, bbox=(ix0 - 1.0, iy0 - 1.0, max_x, iy1 + 1.0))
        else:
            eff_r = min(fill_r, (fill_x1 - ix0) * 0.48)
            cv.paint_fn(lambda px, py, fx=fill_x1, er=eff_r: _cov_aa(body_sdf(px, py, ix0, iy0, fx, iy1, er), 0.22),
                        fill, bbox=(ix0 - 1.0, iy0 - 1.0, fill_x1 + 1.0, iy1 + 1.0))
        if halo_sp is not None and bolt_sp is not None:
            cv.apply_sparse(halo_sp, (0, 0, 0, 255), erase=True)
            cv.apply_sparse(bolt_sp, b_col)
        out.append(cv.to_png())
    return out


def render_battery(level: int, white: bool, kind: str = "normal", style: str = "toast",
                   text_primary_light: str = "#FF261E18", accent: str | None = None) -> bytes:
    """Render compact 30px-tall battery sprite matching one of 5 visual families."""
    return _render_battery_levels((level,), white, kind, style, text_primary_light, accent)[0]


# ---------------------------------------------------------------------------
# Wi-Fi, Signal & Companion Glyph Renderer (strict height = 30px = 10dp)
# ---------------------------------------------------------------------------

def _fg_color(dark: bool) -> tuple[int, int, int, int]:
    return (30, 30, 30, 255) if dark else (255, 255, 255, 255)


def _dim_color(dark: bool) -> tuple[int, int, int, int]:
    return (30, 30, 30, 78) if dark else (255, 255, 255, 84)


def render_wifi(level: int, style: str = "toast", dark: bool = False,
                double_wifi: bool = False, unavailable: bool = False,
                w: int = 42, h: int = BAR_H) -> bytes:
    """Render compact Wi-Fi icon (level 0..4, pure #FFFFFF silhouette unless dark=True)."""
    level = max(0, min(4, int(level)))
    fam = style_family(style)
    sub = _sub_style(style)
    fg = _fg_color(dark)
    dim = _dim_color(dark)
    cv = _Canvas(w, h)

    if fam == "pixel":
        grid = _pixel_wifi_grid(level, double_wifi=double_wifi, unavailable=unavailable)
        cv.paint_pixel_grid(grid, max(0, (w - 28) // 2), max(0, (h - 20) // 2), 2, fg, dim)
        return cv.to_png()

    cx = w * 0.5
    cy = 23.6 if fam != "soft" else 24.0
    if fam == "soft":
        thick, dot_r, half_ang, butt = 1.65, 2.85, 0.72, False
        radii = (6.6, 12.2, 17.8)
    elif fam == "braun":
        thick, dot_r, half_ang, butt = 1.20, 2.25, 0.78, True
        radii = (6.4, 11.8, 17.2)
    elif fam == "deco":
        thick = 1.00 if sub == "line" else 1.28
        dot_r, half_ang, butt = 2.05, 0.75, (sub in ("origami", "blackgold"))
        radii = (6.3, 11.8, 17.3)
    else:  # sleek
        thick, dot_r, half_ang, butt = 1.32, 2.25, 0.75, False
        radii = (6.4, 11.9, 17.4)

    # Note: level 0 = dot only; 1..3 = 1..3 arcs; 4 = full 3 arcs + dot
    active_arcs = min(3, level)

    def draw_arc(r_arc: float, active: bool) -> None:
        def fn(px: float, py: float) -> float:
            if sub == "origami":
                # Sharp 45° angular chevron fold arcs
                dx_a = abs(px - cx)
                dy_a = cy - py
                if dy_a < -0.5:
                    return 0.0
                d_left = _sd_segment_butt(px, py, cx, cy - r_arc, cx - r_arc * 0.76, cy - r_arc * 0.34, thick * 0.96)
                d_right = _sd_segment_butt(px, py, cx, cy - r_arc, cx + r_arc * 0.76, cy - r_arc * 0.34, thick * 0.96)
                d = min(d_left, d_right)
            else:
                d = _sd_ring_arc(px, py, cx, cy, r_arc, thick, half_ang, butt=butt)
            if sub == "sketch":
                d += _sketch_wobble(px, py, r_arc)
            if sub == "line":
                ang = math.atan2(px - cx, -(py - cy))
                if 0.08 < ang < 0.24 and r_arc > 10.0:
                    return 0.0
            return _cov_aa(d, 0.25)

        cv.paint_fn(fn, fg if active else dim)

    for idx, r_arc in enumerate(radii):
        draw_arc(r_arc, (idx < active_arcs) and not unavailable)

    if not unavailable:
        dot_col = fg
        if fam == "braun":
            cv.paint_fn(lambda px, py: _cov_aa(_sd_round_box(px, py, cx - dot_r, cy - dot_r, cx + dot_r, cy + dot_r, 0.6), 0.22), dot_col)
        elif fam == "deco" and sub == "origami":
            cv.paint_fn(lambda px, py: _cov_aa(_sd_chamfer_box(px, py, cx - dot_r, cy - dot_r, cx + dot_r, cy + dot_r, 2.0), 0.22), dot_col)
        elif fam == "deco" and sub == "blackgold":
            cv.paint_fn(lambda px, py: _cov_aa(max(
                _sd_chamfer_box(px, py, cx - dot_r - 0.3, cy - dot_r - 0.3, cx + dot_r + 0.3, cy + dot_r + 0.3, 1.5),
                -_sd_chamfer_box(px, py, cx - dot_r + 1.15, cy - dot_r + 1.15, cx + dot_r - 1.15, cy + dot_r - 1.15, 0.5),
            ), 0.22), dot_col)
        else:
            cv.paint_fn(lambda px, py: _cov_aa(_sd_circle(px, py, cx, cy, dot_r), 0.22), dot_col)

    if unavailable:
        # Clean X badge bottom-right with halo knockout
        x_cx, x_cy, x_r = cx + 11.0, 20.5, 4.0
        cv.paint_fn(lambda px, py: _cov_aa(min(
            _sd_segment(px, py, x_cx - x_r, x_cy - x_r, x_cx + x_r, x_cy + x_r) - 2.3,
            _sd_segment(px, py, x_cx - x_r, x_cy + x_r, x_cx + x_r, x_cy - x_r) - 2.3,
        ), 0.22), (0, 0, 0, 255), erase=True)
        cv.paint_fn(lambda px, py: _cov_aa(min(
            _sd_segment(px, py, x_cx - x_r, x_cy - x_r, x_cx + x_r, x_cy + x_r) - 1.15,
            _sd_segment(px, py, x_cx - x_r, x_cy + x_r, x_cx + x_r, x_cy - x_r) - 1.15,
        ), 0.22), fg)
    elif double_wifi:
        # Compact dual-band chevron tick at both lower flanks
        cv.paint_fn(lambda px, py: _cov_aa(min(
            _sd_round_box(px, py, 2.5, 19.5, 5.2, 25.0, 1.1),
            _sd_round_box(px, py, w - 5.2, 19.5, w - 2.5, 25.0, 1.1),
        ), 0.22), fg)
    return cv.to_png()


def render_signal(level: int, style: str = "toast", dark: bool = False,
                  total_bars: int = 4, combine: bool = False,
                  w: int = 36, h: int = BAR_H) -> bytes:
    """Render compact cellular signal bars (4-bar Vivo/Xiaomi/ColorOS or 5-bar Honor)."""
    total_bars = 5 if total_bars == 5 else 4
    level = max(0, min(total_bars, int(level)))
    fam = style_family(style)
    sub = _sub_style(style)
    fg = _fg_color(dark)
    dim = _dim_color(dark)
    cv = _Canvas(w, h)

    if fam == "pixel":
        grid = _pixel_signal_grid(level, total_bars=total_bars, combine=combine)
        cv.paint_pixel_grid(grid, max(0, (w - 36) // 2), max(0, (h - 30) // 2), 3, fg, dim)
        return cv.to_png()

    if total_bars == 5:
        bar_w, gap = 3.8, 2.4
        heights = (6.0, 10.0, 14.0, 18.0, 22.0)
    elif fam == "soft":
        bar_w, gap = 5.4, 2.8
        heights = (8.0, 12.6, 17.4, 22.2)
    elif fam == "braun":
        bar_w, gap = 4.8, 3.0
        heights = (6.2, 11.5, 16.8, 22.2)
    else:
        bar_w, gap = 4.6, 3.1
        heights = (7.0, 12.0, 17.0, 22.0)

    total_w = total_bars * bar_w + (total_bars - 1) * gap
    x_start = (w - total_w) * 0.5
    y_bot = 26.0 if not combine else 22.8

    for idx, bh in enumerate(heights):
        if combine:
            bh *= 0.80
        bx0 = x_start + idx * (bar_w + gap)
        bx1 = bx0 + bar_w
        by0 = y_bot - bh
        col = fg if idx < level else dim

        def bar_fn(px: float, py: float, x0=bx0, y0=by0, x1=bx1, y1=y_bot) -> float:
            if fam == "soft":
                d = _sd_round_box(px, py, x0, y0, x1, y1, bar_w * 0.48)
            elif fam == "braun":
                d = _sd_round_box(px, py, x0, y0, x1, y1 - 1.4, 0.45)
            elif fam == "deco" and sub == "origami":
                d = _sd_chamfer_box(px, py, x0, y0, x1, y1, 2.0)
            elif fam == "deco" and sub == "blackgold":
                d_main = _sd_chamfer_box(px, py, x0, y0, x1, y1 - 2.6, 1.35)
                d_base = _sd_round_box(px, py, x0, y1 - 1.35, x1, y1, 0.35)
                d = min(d_main, d_base)
            elif fam == "deco" and sub == "line":
                d_out = _sd_round_box(px, py, x0, y0, x1, y1, 1.8)
                d_in = _sd_round_box(px, py, x0 + 1.25, y0 + 1.25, x1 - 1.25, y1 - 1.25, 0.7)
                d = max(d_out, -d_in)
            else:
                d = _sd_round_box(px, py, x0, y0, x1, y1, bar_w * 0.42)
            if sub == "sketch":
                d += _sketch_wobble(px, py, idx * 1.1)
            return _cov_aa(d, 0.22)

        cv.paint_fn(bar_fn, col)

    if fam == "braun" and not combine:
        # Subtle precision zero-line tick bar beneath flat industrial signal bars
        cv.paint_fn(lambda px, py: _cov_aa(
            _sd_round_box(px, py, x_start, y_bot - 0.1, x_start + total_w, y_bot + 0.9, 0.35), 0.22
        ), fg if level > 0 else dim)

    if combine:
        # Subtle lower bar representing secondary SIM
        cv.paint_fn(lambda px, py: _cov_aa(
            _sd_round_box(px, py, x_start, 25.0, x_start + total_w, 27.2, 1.0), 0.22
        ), fg if level > 0 else dim)
    return cv.to_png()


def render_wifi_activity(mode: str, style: str = "toast", dark: bool = False,
                         w: int = 24, h: int = BAR_H) -> bytes:
    """Render compact Wi-Fi traffic arrows (in / out / inout)."""
    fam = style_family(style)
    fg = _fg_color(dark)
    cv = _Canvas(w, h)
    key = "wifi_" + mode
    if fam == "pixel" and key in _PX_GLYPHS:
        g = _PX_GLYPHS[key]
        gw = len(g[0]) * 2
        gh = len(g) * 2
        cv.paint_pixel_grid(g, max(0, (w - gw) // 2), max(0, (h - gh) // 2), 2, fg)
        return cv.to_png()

    sw = 1.15 if fam != "soft" else 1.45

    def up_arrow(cx: float, cy: float, half_len: float) -> None:
        cv.paint_fn(lambda px, py: _cov_aa(min(
            _sd_segment(px, py, cx, cy - half_len, cx, cy + half_len) - sw,
            _sd_segment(px, py, cx - 3.6, cy - half_len + 3.6, cx, cy - half_len) - sw,
            _sd_segment(px, py, cx + 3.6, cy - half_len + 3.6, cx, cy - half_len) - sw,
        ), 0.22), fg)

    def dn_arrow(cx: float, cy: float, half_len: float) -> None:
        cv.paint_fn(lambda px, py: _cov_aa(min(
            _sd_segment(px, py, cx, cy - half_len, cx, cy + half_len) - sw,
            _sd_segment(px, py, cx - 3.6, cy + half_len - 3.6, cx, cy + half_len) - sw,
            _sd_segment(px, py, cx + 3.6, cy + half_len - 3.6, cx, cy + half_len) - sw,
        ), 0.22), fg)

    if mode == "in":
        dn_arrow(w * 0.5, 15.0, 6.2)
    elif mode == "out":
        up_arrow(w * 0.5, 15.0, 6.2)
    else:
        up_arrow(w * 0.5 - 4.5, 15.0, 5.6)
        dn_arrow(w * 0.5 + 4.5, 15.0, 5.6)
    return cv.to_png()


def _stroke_w(fam: str, sub: str) -> float:
    if fam == "soft":
        return 1.25
    if fam == "braun":
        return 1.00
    if fam == "deco":
        return 0.85 if sub == "line" else 1.02
    return 1.02


def render_companion(kind: str, style: str = "toast", dark: bool = False,
                     w: int | None = None, h: int = BAR_H) -> bytes:
    """Render compact 10dp-tall status-bar companion icon (pure #FFFFFF silhouette unless dark=True)."""
    if w is None:
        w = 18 if kind in ("bluetooth", "bt_connected") else 30
    fam = style_family(style)
    sub = _sub_style(style)
    fg = _fg_color(dark)
    cv = _Canvas(w, h)

    if fam == "pixel" and kind in _PX_GLYPHS:
        g = _PX_GLYPHS[kind]
        gw = len(g[0]) * 2
        gh = len(g) * 2
        cv.paint_pixel_grid(g, max(0, (w - gw) // 2), max(0, (h - gh) // 2), 2, fg)
        return cv.to_png()

    cx, cy = w * 0.5, h * 0.5
    sw = _stroke_w(fam, sub)

    def draw(fn) -> None:
        if sub == "sketch":
            cv.paint_fn(lambda px, py: _cov_aa(fn(px, py) + _sketch_wobble(px, py, 0.7), 0.22), fg)
        else:
            cv.paint_fn(lambda px, py: _cov_aa(fn(px, py), 0.22), fg)

    if kind == "alarm":
        def alarm_sdf(px: float, py: float) -> float:
            if sub in ("origami", "blackgold"):
                ring = abs(_sd_chamfer_box(px, py, cx - 7.6, cy - 6.6, cx + 7.6, cy + 8.6, 4.2)) - sw
            else:
                ring = abs(_sd_circle(px, py, cx, cy + 1.0, 7.6)) - sw
            if sub == "line" and px > cx + 2.5 and py < cy - 3.5:
                ring = 1e9
            return min(
                ring,
                _sd_segment(px, py, cx, cy + 1.0, cx, cy - 3.6) - sw * 0.9,
                _sd_segment(px, py, cx, cy + 1.0, cx + 3.2, cy + 2.6) - sw * 0.9,
                _sd_segment(px, py, cx - 7.8, cy - 5.2, cx - 4.4, cy - 7.8) - sw,
                _sd_segment(px, py, cx + 7.8, cy - 5.2, cx + 4.4, cy - 7.8) - sw,
                _sd_segment(px, py, cx - 5.6, cy + 7.5, cx - 7.2, cy + 9.2) - sw * 0.85,
                _sd_segment(px, py, cx + 5.6, cy + 7.5, cx + 7.2, cy + 9.2) - sw * 0.85,
            )

        draw(alarm_sdf)
    elif kind in ("bluetooth", "bt_connected"):
        bw = 4.6 if w <= 18 else 5.2
        draw(lambda px, py: min(
            _sd_segment(px, py, cx - 0.5, cy - 9.0, cx - 0.5, cy + 9.0) - sw * 0.92,
            _sd_segment(px, py, cx - 0.5, cy - 9.0, cx + bw, cy - 4.2) - sw * 0.92,
            _sd_segment(px, py, cx + bw, cy - 4.2, cx - bw + 0.5, cy + 4.4) - sw * 0.92,
            _sd_segment(px, py, cx - 0.5, cy + 9.0, cx + bw, cy + 4.2) - sw * 0.92,
            _sd_segment(px, py, cx + bw, cy + 4.2, cx - bw + 0.5, cy - 4.4) - sw * 0.92,
        ))
        if kind == "bt_connected":
            dot_dx = 6.9 if w <= 18 else 8.5
            draw(lambda px, py: min(
                _sd_circle(px, py, cx - dot_dx, cy, 1.55),
                _sd_circle(px, py, cx + dot_dx, cy, 1.55),
            ))
    elif kind == "silent":
        # Crossed bell
        bell_poly = (
            (cx, cy - 8.0),
            (cx + 5.2, cy - 3.5),
            (cx + 6.4, cy + 4.4),
            (cx + 8.0, cy + 5.8),
            (cx - 8.0, cy + 5.8),
            (cx - 6.4, cy + 4.4),
            (cx - 5.2, cy - 3.5),
        )
        draw(lambda px, py: min(
            _sd_poly(px, py, bell_poly) if sub == "origami" else abs(_sd_poly(px, py, bell_poly)) - sw,
            _sd_circle(px, py, cx, cy + 7.4, 2.0),
        ))
        cv.paint_fn(lambda px, py: _cov_aa(
            _sd_segment(px, py, cx - 8.6, cy - 8.0, cx + 8.6, cy + 8.0) - (sw + 1.15), 0.22
        ), (0, 0, 0, 255), erase=True)
        draw(lambda px, py: _sd_segment(px, py, cx - 8.2, cy - 7.6, cx + 8.2, cy + 7.6) - sw)
    elif kind == "vibrate":
        draw(lambda px, py: min(
            max(_sd_round_box(px, py, cx - 4.5, cy - 7.8, cx + 4.5, cy + 7.8, 1.6),
                -_sd_round_box(px, py, cx - 2.6, cy - 5.9, cx + 2.6, cy + 5.9, 0.7)),
            _sd_segment(px, py, cx - 7.6, cy - 4.0, cx - 9.0, cy - 1.3) - sw * 0.85,
            _sd_segment(px, py, cx - 9.0, cy - 1.3, cx - 7.6, cy + 1.3) - sw * 0.85,
            _sd_segment(px, py, cx - 7.6, cy + 1.3, cx - 9.0, cy + 4.0) - sw * 0.85,
            _sd_segment(px, py, cx + 7.6, cy - 4.0, cx + 9.0, cy - 1.3) - sw * 0.85,
            _sd_segment(px, py, cx + 9.0, cy - 1.3, cx + 7.6, cy + 1.3) - sw * 0.85,
            _sd_segment(px, py, cx + 7.6, cy + 1.3, cx + 9.0, cy + 4.0) - sw * 0.85,
        ))
    elif kind == "dnd":
        if sub in ("origami", "blackgold"):
            draw(lambda px, py: _sd_chamfer_box(px, py, cx - 8.4, cy - 8.4, cx + 8.4, cy + 8.4, 4.8))
            cv.paint_fn(lambda px, py: _cov_aa(
                _sd_round_box(px, py, cx - 5.1, cy - 1.75, cx + 5.1, cy + 1.75, 1.4), 0.22
            ), (0, 0, 0, 255), erase=True)
        elif sub == "line":
            def dnd_ring(px: float, py: float) -> float:
                ring = abs(_sd_circle(px, py, cx, cy, 7.9)) - sw
                if (cx + 2.8) < px < (cx + 6.4) and py < cy - 3.6:
                    ring = 1e9
                return min(ring, _sd_round_box(px, py, cx - 4.4, cy - 0.9, cx + 4.4, cy + 0.9, 0.7))
            draw(dnd_ring)
        else:
            draw(lambda px, py: _sd_circle(px, py, cx, cy, 8.6))
            cv.paint_fn(lambda px, py: _cov_aa(
                _sd_round_box(px, py, cx - 5.1, cy - 1.75, cx + 5.1, cy + 1.75, 1.4), 0.22
            ), (0, 0, 0, 255), erase=True)
    elif kind == "vpn":
        def vpn_bow(px: float, py: float) -> float:
            if sub in ("origami", "blackgold"):
                return abs(_sd_chamfer_box(px, py, cx - 9.6, cy - 4.4, cx - 0.8, cy + 4.4, 2.8)) - sw
            d = abs(_sd_circle(px, py, cx - 5.2, cy, 4.4)) - sw
            if sub == "line" and px < cx - 3.2 and py > cy + 2.6:
                return 1e9
            return d

        draw(lambda px, py: min(
            vpn_bow(px, py),
            _sd_segment(px, py, cx - 0.8, cy, cx + 9.4, cy) - sw,
            _sd_segment(px, py, cx + 6.4, cy, cx + 6.4, cy + 3.8) - sw,
            _sd_segment(px, py, cx + 9.0, cy, cx + 9.0, cy + 3.2) - sw,
        ))
    elif kind == "hotspot":
        draw(lambda px, py: min(
            _sd_circle(px, py, cx, cy - 1.0, 2.2),
            _sd_ring_arc(px, py, cx, cy - 1.0, 5.4, sw * 0.88, 1.15),
            _sd_ring_arc(px, py, cx, cy - 1.0, 8.8, sw * 0.88, 1.20),
            _sd_segment(px, py, cx, cy + 1.6, cx, cy + 8.6) - sw * 0.9,
        ))
    elif kind == "airplane":
        plane = (
            (cx, cy - 9.2),
            (cx + 2.0, cy - 6.8),
            (cx + 2.0, cy - 2.0),
            (cx + 9.2, cy + 2.4),
            (cx + 9.2, cy + 4.4),
            (cx + 2.0, cy + 2.0),
            (cx + 2.0, cy + 6.2),
            (cx + 4.6, cy + 8.0),
            (cx + 4.6, cy + 9.4),
            (cx, cy + 8.2),
            (cx - 4.6, cy + 9.4),
            (cx - 4.6, cy + 8.0),
            (cx - 2.0, cy + 6.2),
            (cx - 2.0, cy + 2.0),
            (cx - 9.2, cy + 4.4),
            (cx - 9.2, cy + 2.4),
            (cx - 2.0, cy - 2.0),
            (cx - 2.0, cy - 6.8),
        )
        draw(lambda px, py: _sd_poly(px, py, plane))
    elif kind in ("headset", "headset_mic"):
        draw(lambda px, py: min(
            _sd_ring_arc(px, py, cx, cy - 0.5, 7.6, sw, 1.57),
            _sd_round_box(px, py, cx - 9.2, cy - 0.5, cx - 5.2, cy + 6.2, 1.8),
            _sd_round_box(px, py, cx + 5.2, cy - 0.5, cx + 9.2, cy + 6.2, 1.8),
        ))
        if kind == "headset_mic":
            draw(lambda px, py: min(
                _sd_segment(px, py, cx + 7.2, cy + 5.8, cx + 4.0, cy + 9.0) - sw * 0.78,
                _sd_segment(px, py, cx + 4.0, cy + 9.0, cx - 0.5, cy + 9.0) - sw * 0.78,
                _sd_circle(px, py, cx - 1.2, cy + 9.0, 1.55),
            ))
    elif kind in ("no_sim", "sim_off"):
        sim = (
            (cx - 5.5, cy - 8.5),
            (cx + 1.8, cy - 8.5),
            (cx + 6.5, cy - 3.8),
            (cx + 6.5, cy + 8.5),
            (cx - 5.5, cy + 8.5),
        )
        draw(lambda px, py: abs(_sd_poly(px, py, sim)) - sw * 0.92)
        cv.paint_fn(lambda px, py: _cov_aa(
            _sd_segment(px, py, cx - 8.0, cy - 6.5, cx + 8.0, cy + 6.5) - (sw + 1.1), 0.22
        ), (0, 0, 0, 255), erase=True)
        draw(lambda px, py: _sd_segment(px, py, cx - 7.6, cy - 6.2, cx + 7.6, cy + 6.2) - sw * 0.95)
    elif kind == "wifi_6":
        # Stylized '6' crisp compact badge inside 30x30
        draw(lambda px, py: min(
            abs(_sd_circle(px, py, cx, cy + 2.8, 5.2)) - sw,
            _sd_segment(px, py, cx - 5.1, cy + 2.0, cx - 3.2, cy - 6.0) - sw,
            _sd_segment(px, py, cx - 3.2, cy - 6.0, cx + 4.2, cy - 6.5) - sw,
        ))
    elif kind == "hd":
        draw(lambda px, py: min(
            _sd_segment(px, py, cx - 7.5, cy - 5.0, cx - 7.5, cy + 5.0) - sw * 0.85,
            _sd_segment(px, py, cx - 2.0, cy - 5.0, cx - 2.0, cy + 5.0) - sw * 0.85,
            _sd_segment(px, py, cx - 7.5, cy, cx - 2.0, cy) - sw * 0.85,
            _sd_segment(px, py, cx + 1.6, cy - 5.0, cx + 1.6, cy + 5.0) - sw * 0.85,
            _sd_segment(px, py, cx + 1.6, cy - 5.0, cx + 4.0, cy - 5.0) - sw * 0.85,
            _sd_segment(px, py, cx + 1.6, cy + 5.0, cx + 4.0, cy + 5.0) - sw * 0.85,
            abs(math.hypot(px - (cx + 4.0), py - cy) - 5.0) - sw * 0.85 if px >= cx + 4.0 else 1e9,
        ))
    elif kind == "volte":
        # Compact crisp VoLTE mark: V + pill ring
        draw(lambda px, py: min(
            _sd_segment(px, py, cx - 8.2, cy - 4.5, cx - 4.8, cy + 4.5) - sw * 0.82,
            _sd_segment(px, py, cx - 1.4, cy - 4.5, cx - 4.8, cy + 4.5) - sw * 0.82,
            abs(_sd_round_box(px, py, cx + 1.0, cy - 4.2, cx + 8.6, cy + 4.2, 3.6)) - sw * 0.78,
        ))
    else:
        draw(lambda px, py: _sd_circle(px, py, cx, cy, 6.0))
    return cv.to_png()


def _overlay_sim_badge(base_png: bytes, glyph: str, style: str, w: int = 36, h: int = BAR_H) -> bytes:
    """Render compact SIM-1 / SIM-2 / no-SIM / flightmode-SIM glyph inside 36x30."""
    fam = style_family(style)
    sub = _sub_style(style)
    fg = _fg_color(False)
    cv = _Canvas(w, h)
    cx, cy = 14.0, 15.0
    sw = _stroke_w(fam, sub)
    if glyph == "no_sim":
        if fam == "pixel":
            cv.paint_pixel_grid(_PX_GLYPHS["no_sim"], 2, 4, 2, fg)
        else:
            sim = ((cx - 5.2, cy - 8.0), (cx + 1.6, cy - 8.0), (cx + 6.0, cy - 3.6), (cx + 6.0, cy + 8.0), (cx - 5.2, cy + 8.0))
            cv.paint_fn(lambda px, py: _cov_aa(abs(_sd_poly(px, py, sim)) - sw * 0.88, 0.22), fg)
            cv.paint_fn(lambda px, py: _cov_aa(_sd_segment(px, py, cx - 7.0, cy - 6.0, cx + 7.0, cy + 6.0) - (sw + 1.0), 0.22), (0, 0, 0, 255), erase=True)
            cv.paint_fn(lambda px, py: _cov_aa(_sd_segment(px, py, cx - 6.6, cy - 5.7, cx + 6.6, cy + 5.7) - sw * 0.9, 0.22), fg)
    elif glyph == "sim_off":
        if fam == "pixel":
            cv.paint_pixel_grid(_PX_GLYPHS["sim_off"], 2, 4, 2, fg)
        else:
            sim = ((cx - 5.2, cy - 8.0), (cx + 1.6, cy - 8.0), (cx + 6.0, cy - 3.6), (cx + 6.0, cy + 8.0), (cx - 5.2, cy + 8.0))
            cv.paint_fn(lambda px, py: _cov_aa(abs(_sd_poly(px, py, sim)) - sw * 0.88, 0.22), fg)
            cv.paint_fn(lambda px, py: _cov_aa(min(
                _sd_segment(px, py, cx - 2.6, cy - 2.6, cx + 2.8, cy + 2.8) - sw * 0.82,
                _sd_segment(px, py, cx - 2.6, cy + 2.8, cx + 2.8, cy - 2.6) - sw * 0.82,
            ), 0.22), fg)
    else:  # flightmode
        if fam == "pixel":
            cv.paint_pixel_grid(_PX_GLYPHS["airplane"], 2, 4, 2, fg)
        else:
            plane = (
                (cx, cy - 8.2), (cx + 1.8, cy - 6.0), (cx + 1.8, cy - 1.8), (cx + 8.2, cy + 2.0),
                (cx + 8.2, cy + 3.8), (cx + 1.8, cy + 1.8), (cx + 1.8, cy + 5.5), (cx + 4.0, cy + 7.2),
                (cx + 4.0, cy + 8.4), (cx, cy + 7.3), (cx - 4.0, cy + 8.4), (cx - 4.0, cy + 7.2),
                (cx - 1.8, cy + 5.5), (cx - 1.8, cy + 1.8), (cx - 8.2, cy + 3.8), (cx - 8.2, cy + 2.0),
                (cx - 1.8, cy - 1.8), (cx - 1.8, cy - 6.0),
            )
            cv.paint_fn(lambda px, py: _cov_aa(_sd_poly(px, py, plane), 0.22), fg)
    # Compact digit '1' or '2' on bottom-right corner
    dx, dy = 29.0, 20.0
    if base_png == b"1":
        cv.paint_fn(lambda px, py: _cov_aa(min(
            _sd_segment(px, py, dx, dy - 4.2, dx, dy + 4.2) - 1.05,
            _sd_segment(px, py, dx - 2.2, dy - 2.2, dx, dy - 4.2) - 0.95,
        ), 0.22), fg)
    elif base_png == b"2":
        cv.paint_fn(lambda px, py: _cov_aa(min(
            _sd_segment(px, py, dx - 2.5, dy - 3.6, cx * 0 + dx + 2.2, dy - 3.6) - 0.95,
            _sd_segment(px, py, dx + 2.2, dy - 3.6, dx + 2.2, dy - 0.2) - 0.95,
            _sd_segment(px, py, dx + 2.2, dy - 0.2, dx - 2.5, dy + 4.0) - 0.95,
            _sd_segment(px, py, dx - 2.5, dy + 4.0, dx + 2.5, dy + 4.0) - 0.95,
        ), 0.22), fg)
    return cv.to_png()


# ---------------------------------------------------------------------------
# Vendor icon bundle builders (exact filenames per spec)
# ---------------------------------------------------------------------------

def render_vivo_statusbar_icons(m: dict) -> dict[str, bytes]:
    """OriginOS 4–7 full status-bar suite: 320 battery + 14 Wi-Fi + 20 signal + 20 companion."""
    style = m.get("style", "toast")
    tpl = m.get("textPrimaryLight", "#FF261E18")
    acc = m.get("accent")
    out: dict[str, bytes] = {}

    # 320 compact battery sprites (8 kinds x 20 levels x color/white; shared base layers per kind)
    for prefix, kind in (
        ("vivo_battery_20_", "normal"),
        ("vivo_battery_charge_20_", "charge"),
        ("vivo_battery_engine_charge_20_", "engine"),
        ("vivo_battery_flash_charge_20_", "flash"),
        ("vivo_battery_percent_in_20_", "percent_in"),
        ("vivo_battery_percent_in_charge_20_", "percent_in_charge"),
        ("vivo_save_mode_battery_20_", "save"),
        ("vivo_save_mode_battery_charge_20_", "save_charge"),
    ):
        cols_png = _render_battery_levels(range(20), False, kind, style, tpl, acc)
        whts_png = _render_battery_levels(range(20), True, kind, style, tpl, acc)
        for lvl in range(20):
            tag = f"{lvl:02d}"
            out[f"{prefix}{tag}_color.png"] = cols_png[lvl]
            out[f"{prefix}{tag}_white.png"] = whts_png[lvl]

    # 14 Wi-Fi sprites
    for lvl in range(4):
        out[f"vivo_wifi_signal_{lvl}.png"] = render_wifi(lvl, style, dark=False, double_wifi=False)
        out[f"vivo_double_wifi_signal_{lvl}.png"] = render_wifi(lvl, style, dark=False, double_wifi=True)
    out["vivo_wifi_unavailable.png"] = render_wifi(2, style, dark=False, unavailable=True)
    out["vivo_wifi_activity_in.png"] = render_wifi_activity("in", style, dark=False)
    out["vivo_wifi_activity_out.png"] = render_wifi_activity("out", style, dark=False)
    out["vivo_wifi_activity_inout.png"] = render_wifi_activity("inout", style, dark=False)
    out["vivo_wifi_6_white.png"] = render_companion("wifi_6", style, dark=False, w=30)
    out["vivo_wifi_hotspot_white.png"] = render_companion("hotspot", style, dark=False, w=30)

    # 20 Mobile signal sprites
    for lvl in range(5):
        out[f"vivo_signal_strength_{lvl}.png"] = render_signal(lvl, style, dark=False, total_bars=4, combine=False)
        out[f"vivo_signal_strength_{lvl}_combine.png"] = render_signal(lvl, style, dark=False, total_bars=4, combine=True)
    out["vivo_signal_no_sim.png"] = _overlay_sim_badge(b"", "no_sim", style, 36)
    out["vivo_signal_no_sim1.png"] = _overlay_sim_badge(b"1", "no_sim", style, 36)
    out["vivo_signal_no_sim2.png"] = _overlay_sim_badge(b"2", "no_sim", style, 36)
    out["vivo_stat_sys_no_sim.png"] = render_companion("no_sim", style, dark=False, w=30)
    out["vivo_signal_sim_off.png"] = _overlay_sim_badge(b"", "sim_off", style, 36)
    out["vivo_signal_sim1_off.png"] = _overlay_sim_badge(b"1", "sim_off", style, 36)
    out["vivo_signal_sim2_off.png"] = _overlay_sim_badge(b"2", "sim_off", style, 36)
    out["vivo_signal_flightmode.png"] = _overlay_sim_badge(b"", "flightmode", style, 36)
    out["vivo_signal_flightmode_sim1.png"] = _overlay_sim_badge(b"1", "flightmode", style, 36)
    out["vivo_signal_flightmode_sim2.png"] = _overlay_sim_badge(b"2", "flightmode", style, 36)

    # 20 Companion sprites
    alarm_w = render_companion("alarm", style, dark=False, w=30)
    out["vivo_alarm_white.png"] = alarm_w
    out["stat_sys_alarm.png"] = alarm_w
    out["vivo_bluetooth_white.png"] = render_companion("bluetooth", style, dark=False, w=18)
    bt_conn_w = render_companion("bt_connected", style, dark=False, w=18)
    out["vivo_bluetooth_connected_white.png"] = bt_conn_w
    out["vivo_bluetooth_connected_dark.png"] = render_companion("bt_connected", style, dark=True, w=18)
    out["stat_sys_data_bluetooth_connected.png"] = bt_conn_w
    out["stat_sys_ringer_silent.png"] = render_companion("silent", style, dark=False, w=30)
    out["stat_sys_ringer_vibrate.png"] = render_companion("vibrate", style, dark=False, w=30)
    out["stat_sys_dnd.png"] = render_companion("dnd", style, dark=False, w=30)
    vpn_w = render_companion("vpn", style, dark=False, w=30)
    out["vivo_vpn_white.png"] = vpn_w
    out["stat_sys_vpn_ic.png"] = vpn_w
    out["stat_sys_hotspot.png"] = render_companion("hotspot", style, dark=False, w=30)
    air_w = render_companion("airplane", style, dark=False, w=30)
    out["vivo_stat_sys_airplane_mode.png"] = air_w
    out["stat_sys_airplane_mode.png"] = air_w
    hs_w = render_companion("headset", style, dark=False, w=30)
    hsm_w = render_companion("headset_mic", style, dark=False, w=30)
    out["vivo_headset_with_mic_white.png"] = hsm_w
    out["vivo_headset_without_mic_white.png"] = hs_w
    out["stat_sys_headset.png"] = hs_w
    out["stat_sys_headset_mic.png"] = hsm_w
    out["vivo_hd_white.png"] = render_companion("hd", style, dark=False, w=30)
    out["vivo_volte.png"] = render_companion("volte", style, dark=False, w=30)
    return out


def render_honor_statusbar_icons(m: dict) -> dict[str, bytes]:
    """Honor MagicOS 8–10 lightweight ``com.android.systemui.status`` drawable set (30 PNGs)."""
    style = m.get("style", "toast")
    tpl = m.get("textPrimaryLight", "#FF261E18")
    acc = m.get("accent")
    prefix = "res/drawable-xxhdpi/"
    out: dict[str, bytes] = {}
    for lvl in range(5):
        wf = render_wifi(lvl, style, dark=False, double_wifi=False)
        out[f"{prefix}stat_sys_wifi_signal_{lvl}.png"] = wf
        out[f"{prefix}stat_sys_wifi6_signal_{lvl}.png"] = wf
    for lvl in range(6):
        out[f"{prefix}stat_sys_signal_five_{lvl}.png"] = render_signal(lvl, style, dark=False, total_bars=5)
    out[f"{prefix}ic_statusbar_battery.png"] = render_battery(14, True, "normal", style, tpl, acc)
    out[f"{prefix}ic_statusbar_battery_charge.png"] = render_battery(14, True, "charge", style, tpl, acc)
    out[f"{prefix}ic_statusbar_battery_supercharge.png"] = render_battery(14, True, "flash", style, tpl, acc)
    out[f"{prefix}ic_statusbar_battery_powersaving.png"] = render_battery(14, True, "save", style, tpl, acc)
    out[f"{prefix}stat_sys_alarm.png"] = render_companion("alarm", style, dark=False, w=30)
    out[f"{prefix}stat_sys_ringer_silent.png"] = render_companion("silent", style, dark=False, w=30)
    out[f"{prefix}stat_sys_ringer_vibrate.png"] = render_companion("vibrate", style, dark=False, w=30)
    out[f"{prefix}ic_statusbar_nodistub.png"] = render_companion("dnd", style, dark=False, w=30)
    out[f"{prefix}stat_sys_data_bluetooth.png"] = render_companion("bluetooth", style, dark=False, w=18)
    out[f"{prefix}stat_sys_data_bluetooth_connected.png"] = render_companion("bt_connected", style, dark=False, w=18)
    out[f"{prefix}stat_sys_vpn_ic.png"] = render_companion("vpn", style, dark=False, w=30)
    out[f"{prefix}stat_sys_hotspot.png"] = render_companion("hotspot", style, dark=False, w=30)
    out[f"{prefix}stat_sys_signal_flightmode.png"] = render_companion("airplane", style, dark=False, w=30)
    out[f"{prefix}stat_sys_no_sim.png"] = render_companion("no_sim", style, dark=False, w=30)
    return out


def render_generic_statusbar_icons(m: dict) -> dict[str, bytes]:
    """Compact status-bar icon map shared by Xiaomi HyperOS and ColorOS ``com.android.systemui``."""
    style = m.get("style", "toast")
    tpl = m.get("textPrimaryLight", "#FF261E18")
    acc = m.get("accent")
    out: dict[str, bytes] = {}
    for lvl in range(5):
        out[f"stat_sys_signal_{lvl}.png"] = render_signal(lvl, style, dark=False, total_bars=4)
        out[f"stat_sys_wifi_signal_{lvl}.png"] = render_wifi(lvl, style, dark=False)
    out["stat_sys_battery_bg.png"] = render_battery(14, True, "normal", style, tpl, acc)
    out["stat_sys_alarm.png"] = render_companion("alarm", style, dark=False, w=30)
    out["stat_sys_ringer_silent.png"] = render_companion("silent", style, dark=False, w=30)
    out["stat_sys_ringer_vibrate.png"] = render_companion("vibrate", style, dark=False, w=30)
    out["stat_sys_data_bluetooth.png"] = render_companion("bluetooth", style, dark=False, w=18)
    out["stat_sys_data_bluetooth_connected.png"] = render_companion("bt_connected", style, dark=False, w=18)
    out["stat_sys_dnd.png"] = render_companion("dnd", style, dark=False, w=30)
    out["stat_sys_vpn_ic.png"] = render_companion("vpn", style, dark=False, w=30)
    out["stat_sys_hotspot.png"] = render_companion("hotspot", style, dark=False, w=30)
    out["stat_sys_airplane_mode.png"] = render_companion("airplane", style, dark=False, w=30)
    out["stat_sys_headset.png"] = render_companion("headset", style, dark=False, w=30)
    out["stat_sys_headset_mic.png"] = render_companion("headset_mic", style, dark=False, w=30)
    out["stat_sys_no_sim.png"] = render_companion("no_sim", style, dark=False, w=30)
    return out
