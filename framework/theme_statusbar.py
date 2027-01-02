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

SLEEK_STYLES = frozenset({"toast", "light", "fangwu", "minimal", "spatial", "glass", "liuli", "ios6", "layer", "clear"})
SOFT_STYLES = frozenset({"sugar", "kcute", "plush", "sticker", "nook", "irasutoya"})
PIXEL_STYLES = frozenset({"voxel", "clearvoxel", "dotmatrix", "win95", "mac84", "crossstitch", "perler"})
BRAUN_STYLES = frozenset({"braun"})
DECO_STYLES = frozenset({"line", "origami", "sketch", "blackgold", "push", "doodle", "stainedglass"})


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
        for gx, gy in ((0, 7), (0, 8), (0, 9), (1, 9), (2, 9)):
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
    "location": (
        "...........",
        "...#####...",
        "..#######..",
        ".###...###.",
        ".###...###.",
        "..#######..",
        "...#####...",
        "....###....",
        ".....#.....",
        "...........",
        "...........",
    ),
    "vowifi": (
        "...........",
        "...#####...",
        ".##.....##.",
        "....###....",
        ".....#.....",
        "...........",
        ".#...#.###.",
        ".#...#.#.#.",
        "..#.#..#.#.",
        "...#...###.",
        "...........",
    ),
}


# ---------------------------------------------------------------------------
# Compact Battery Renderer (strict height = 30px = 10dp)
# ---------------------------------------------------------------------------

def battery_size(kind: str) -> tuple[int, int]:
    if kind in ("percent_in", "percent_in_charge"):
        return (64, BAR_H)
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
    is_right_bolt = kind == "percent_in_charge"
    base = _Canvas(w, h)

    sub = _sub_style(style)
    is_dotmatrix = sub == "dotmatrix"
    if is_percent_in:
        body_x0, body_x1 = 1, 49
        nub_x0, nub_x1 = 50, 52
        if is_right_bolt:
            mini_bolt = (
                "...##",
                "..##.",
                ".##..",
                "#####",
                "..##.",
                ".##..",
                "#....",
            )
            base.paint_pixel_grid(mini_bolt, 54, 8, 2, bolt_col)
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
    is_right_bolt = kind == "percent_in_charge"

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
    if is_percent_in:
        bx0, bx1 = 1.5, 48.5
        nub_x0, nub_x1 = 49.5, 49.5 + nub_w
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

    if is_right_bolt:
        mini_poly = _bolt_poly(58.0, 15.0, 0.74, 0.72)
        base.paint_fn(lambda px, py: _cov_aa(_sd_poly(px, py, mini_poly), 0.22), bolt_col, bbox=(52.5, 6.0, 63.5, 24.0))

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
                d_left = _sd_segment_butt(px, py, cx, cy - r_arc, cx - r_arc * 0.66, cy - r_arc * 0.46, thick * 0.96)
                d_right = _sd_segment_butt(px, py, cx, cy - r_arc, cx + r_arc * 0.66, cy - r_arc * 0.46, thick * 0.96)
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
        # Compact dual-band ticks tucked bottom-left so bottom-right stays free for traffic arrows
        cv.paint_fn(lambda px, py: _cov_aa(min(
            _sd_round_box(px, py, 2.0, 19.0, 4.4, 26.5, 1.0),
            _sd_round_box(px, py, 5.8, 22.0, 8.2, 26.5, 1.0),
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
                         w: int = 42, h: int = BAR_H) -> bytes:
    """Render compact Wi-Fi traffic arrows (in / out / inout) as 42x30 bottom-right overlays."""
    fam = style_family(style)
    fg = _fg_color(dark)
    cv = _Canvas(w, h)
    draw_out = mode != "in"
    draw_in = mode != "out"
    if fam == "pixel":
        if draw_out:
            cv.paint_pixel_grid(
                ("...#...", "..###..", ".#####.", "#######"),
                33, 17, 1, fg,
            )
        if draw_in:
            cv.paint_pixel_grid(
                ("#######", ".#####.", "..###..", "...#..."),
                33, 24, 1, fg,
            )
        return cv.to_png()

    if fam == "soft":
        r = 0.65
        out_pts = ((36.0, 16.5), (38.8, 20.6), (33.2, 20.6))
        out_bbox = (31.5, 15.0, 40.5, 22.0)
        in_pts = ((36.0, 28.5), (38.8, 24.4), (33.2, 24.4))
        in_bbox = (31.5, 23.0, 40.5, 30.0)
    else:
        r = 0.25 if fam == "sleek" else 0.0
        out_pts = ((36.0, 15.8), (39.5, 21.0), (32.5, 21.0))
        out_bbox = (31.5, 14.8, 40.5, 22.0)
        in_pts = ((36.0, 29.2), (39.5, 24.0), (32.5, 24.0))
        in_bbox = (31.5, 23.0, 40.5, 30.0)

    if draw_out:
        cv.paint_fn(lambda px, py: _cov_aa(_sd_poly(px, py, out_pts) - r, 0.22), fg, bbox=out_bbox)
    if draw_in:
        cv.paint_fn(lambda px, py: _cov_aa(_sd_poly(px, py, in_pts) - r, 0.22), fg, bbox=in_bbox)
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
    elif kind == "location":
        pin_tri = ((cx - 6.6, cy + 0.4), (cx + 6.6, cy + 0.4), (cx, cy + 9.2))
        draw(lambda px, py: min(
            _sd_circle(px, py, cx, cy - 2.2, 6.8),
            _sd_poly(px, py, pin_tri),
        ))
        cv.paint_fn(lambda px, py: _cov_aa(_sd_circle(px, py, cx, cy - 2.2, 2.7), 0.22), (0, 0, 0, 255), erase=True)
    elif kind == "vowifi":
        draw(lambda px, py: min(
            _sd_ring_arc(px, py, cx, cy - 1.5, 6.8, sw * 0.78, 0.85),
            _sd_ring_arc(px, py, cx, cy - 1.5, 3.6, sw * 0.78, 0.85),
            _sd_segment(px, py, cx - 7.8, cy + 1.0, cx - 4.8, cy + 8.2) - sw * 0.78,
            _sd_segment(px, py, cx - 1.8, cy + 1.0, cx - 4.8, cy + 8.2) - sw * 0.78,
            abs(_sd_round_box(px, py, cx + 0.8, cy + 1.4, cx + 7.8, cy + 8.2, 3.2)) - sw * 0.75,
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
    """OriginOS 4–7 full status-bar suite: 320 battery + 23 Wi-Fi + 20 signal + 21 companion (384 PNGs)."""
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

    # 23 Wi-Fi sprites (incl. OriginOS 7 deputy / triple / unavailable Wi-Fi)
    for lvl in range(4):
        wf_single = render_wifi(lvl, style, dark=False, double_wifi=False)
        wf_double = render_wifi(lvl, style, dark=False, double_wifi=True)
        out[f"vivo_wifi_signal_{lvl}.png"] = wf_single
        out[f"vivo_double_wifi_signal_{lvl}.png"] = wf_double
        out[f"vivo_deputy_wifi_signal_{lvl}.png"] = wf_single
        out[f"vivo_triple_wifi_signal_{lvl}.png"] = wf_double
    wf_unavail = render_wifi(2, style, dark=False, unavailable=True)
    out["vivo_wifi_unavailable.png"] = wf_unavail
    out["vivo_unavailable_wifi_signal.png"] = wf_unavail
    out["vivo_wifi_activity_in.png"] = render_wifi_activity("in", style, dark=False, w=42)
    out["vivo_wifi_activity_out.png"] = render_wifi_activity("out", style, dark=False, w=42)
    out["vivo_wifi_activity_inout.png"] = render_wifi_activity("inout", style, dark=False, w=42)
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
    out["vivo_vowifi_white.png"] = render_companion("vowifi", style, dark=False, w=30)
    return out


def render_honor_statusbar_icons(m: dict) -> dict[str, bytes]:
    """Honor MagicOS 8–11 lightweight ``com.android.systemui.status`` drawable set (35 PNGs, incl. Wi-Fi 7)."""
    style = m.get("style", "toast")
    tpl = m.get("textPrimaryLight", "#FF261E18")
    acc = m.get("accent")
    prefix = "res/drawable-xxhdpi/"
    out: dict[str, bytes] = {}
    for lvl in range(5):
        wf = render_wifi(lvl, style, dark=False, double_wifi=False)
        out[f"{prefix}stat_sys_wifi_signal_{lvl}.png"] = wf
        out[f"{prefix}stat_sys_wifi6_signal_{lvl}.png"] = wf
        out[f"{prefix}stat_sys_wifi7_signal_{lvl}.png"] = wf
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
    out["stat_sys_location.png"] = render_companion("location", style, dark=False, w=30)
    return out


# ---------------------------------------------------------------------------
# Xiaomi HyperOS 3–4 (v17) Status-Bar Renderer (60px icons, 105x75 batteries)
# ---------------------------------------------------------------------------

MI_SCALE = 2
_MI_WHITE = (255, 255, 255)
_MI_BLACK = (0, 0, 0)


def _mi_box_sdf(fam: str, sub: str, px: float, py: float,
                x0: float, y0: float, x1: float, y1: float, r: float) -> float:
    if fam == "deco":
        d = _sd_chamfer_box(px, py, x0, y0, x1, y1, r)
    elif fam == "braun":
        d = _sd_round_box(px, py, x0, y0, x1, y1, min(r, 4.5))
    elif fam == "pixel":
        d = _sd_round_box(px, py, x0, y0, x1, y1, min(r, 3.0))
    elif fam == "soft":
        max_r = min((x1 - x0) * 0.48, (y1 - y0) * 0.48)
        d = _sd_round_box(px, py, x0, y0, x1, y1, min(r * 1.28, max_r))
    else:
        d = _sd_round_box(px, py, x0, y0, x1, y1, r)
    if sub == "sketch":
        d += _sketch_wobble(px, py, 0.4)
    return d


def _mi_sample_sdf(w: int, h: int, fn, fam: str, q: float = 3.0,
                   bbox: tuple[float, float, float, float] | None = None) -> list[float]:
    mask = [0.0] * (w * h)
    if bbox is None:
        x0, y0, x1, y1 = 0, 0, w, h
    else:
        x0 = max(0, int(math.floor(bbox[0])) - 1)
        y0 = max(0, int(math.floor(bbox[1])) - 1)
        x1 = min(w, int(math.ceil(bbox[2])) + 1)
        y1 = min(h, int(math.ceil(bbox[3])) + 1)
    is_px = fam == "pixel"
    inv_s = 1.0 / MI_SCALE
    inv_n = 1.0 / (MI_SCALE * MI_SCALE)
    for y in range(y0, y1):
        row = y * w
        for x in range(x0, x1):
            acc = 0.0
            for dy in range(MI_SCALE):
                py = y + (dy + 0.5) * inv_s
                for dx in range(MI_SCALE):
                    px = x + (dx + 0.5) * inv_s
                    if is_px:
                        qx = math.floor(px / q) * q + q * 0.5
                        qy = math.floor(py / q) * q + q * 0.5
                        acc += 1.0 if fn(qx, qy) <= 0.0 else 0.0
                    else:
                        acc += _cov_aa(fn(px, py), 0.40)
            v = acc * inv_n
            if v > 1e-5:
                mask[row + x] = 1.0 if v >= 1.0 else v
    return mask


def _mi_mask_sub(base: list[float], cut: list[float]) -> list[float]:
    return [b * (1.0 - c) for b, c in zip(base, cut)]


def _mi_mask_union(a: list[float], b: list[float]) -> list[float]:
    return [va + vb * (1.0 - va) for va, vb in zip(a, b)]


def _mi_encode_mono(w: int, h: int, mask: list[float], rgb: tuple[int, int, int], max_a: int) -> bytes:
    rr, gg, bb = rgb
    raw = bytearray(h * (1 + w * 4))
    fa = float(max_a)
    for y in range(h):
        out_row = y * (1 + w * 4) + 1
        src_row = y * w
        for x in range(w):
            v = mask[src_row + x]
            if v > 1e-5:
                a = int(math.floor(v * fa + 0.5))
                if a > 0:
                    if a > 255:
                        a = 255
                    off = out_row + x * 4
                    raw[off] = rr
                    raw[off + 1] = gg
                    raw[off + 2] = bb
                    raw[off + 3] = a
    return _encode_rgba_png(w, h, bytes(raw))


def _mi_encode_two_tone(w: int, h: int, hi: list[float], lo: list[float],
                        rgb: tuple[int, int, int], hi_a: int, lo_a: int) -> bytes:
    rr, gg, bb = rgb
    raw = bytearray(h * (1 + w * 4))
    fhi = float(hi_a)
    flo = float(lo_a)
    for y in range(h):
        out_row = y * (1 + w * 4) + 1
        src_row = y * w
        for x in range(w):
            hv = hi[src_row + x]
            lv = lo[src_row + x]
            if hv > 1e-5 or lv > 1e-5:
                eff = hv * fhi + lv * flo * (1.0 - hv)
                a = int(math.floor(eff + 0.5))
                if a > 0:
                    if a > 255:
                        a = 255
                    off = out_row + x * 4
                    raw[off] = rr
                    raw[off + 1] = gg
                    raw[off + 2] = bb
                    raw[off + 3] = a
    return _encode_rgba_png(w, h, bytes(raw))


def _mi_put_tri_mono(out: dict[str, bytes], stem: str, w: int, h: int, mask: list[float],
                     is_battery: bool = False,
                     white_a: int | None = None, dark_a: int | None = None, tint_a: int | None = None) -> None:
    if is_battery:
        wa = 230 if white_a is None else white_a
        da = 191 if dark_a is None else dark_a
        ta = 255 if tint_a is None else tint_a
        dark_suf = "_dark"
    else:
        wa = 255 if white_a is None else white_a
        da = 153 if dark_a is None else dark_a
        ta = 255 if tint_a is None else tint_a
        dark_suf = "_darkmode"
    out[f"{stem}.png"] = _mi_encode_mono(w, h, mask, _MI_WHITE, wa)
    out[f"{stem}{dark_suf}.png"] = _mi_encode_mono(w, h, mask, _MI_BLACK, da)
    out[f"{stem}_tint.png"] = _mi_encode_mono(w, h, mask, _MI_BLACK, ta)


def _mi_put_tri_two(out: dict[str, bytes], stem: str, w: int, h: int,
                    hi: list[float], lo: list[float]) -> None:
    out[f"{stem}.png"] = _mi_encode_two_tone(w, h, hi, lo, _MI_WHITE, 255, 92)
    out[f"{stem}_darkmode.png"] = _mi_encode_two_tone(w, h, hi, lo, _MI_BLACK, 153, 76)
    out[f"{stem}_tint.png"] = _mi_encode_two_tone(w, h, hi, lo, _MI_BLACK, 255, 102)


def _mi_bolt_single_sdf(px: float, py: float, cx: float, cy: float, sx: float, sy: float) -> float:
    return _sd_poly(px, py, _bolt_poly(cx, cy, sx, sy))


def _mi_bolt_double_sdf(px: float, py: float, cx: float, cy: float, sx: float, sy: float) -> float:
    # Bold stepped double-charge bolt mirroring HyperOS v17 quick-charge silhouette
    p1 = (
        (cx + 2.6 * sx, cy - 10.2 * sy),
        (cx - 5.4 * sx, cy - 0.6 * sy),
        (cx - 0.6 * sx, cy - 0.6 * sy),
        (cx - 2.6 * sx, cy + 4.0 * sy),
        (cx + 4.4 * sx, cy - 4.4 * sy),
        (cx + 0.0 * sx, cy - 4.4 * sy),
    )
    p2 = (
        (cx + 2.6 * sx, cy - 4.0 * sy),
        (cx - 4.4 * sx, cy + 4.4 * sy),
        (cx + 0.0 * sx, cy + 4.4 * sy),
        (cx - 2.6 * sx, cy + 10.2 * sy),
        (cx + 5.4 * sx, cy + 0.6 * sy),
        (cx + 0.6 * sx, cy + 0.6 * sy),
    )
    return min(_sd_poly(px, py, p1), _sd_poly(px, py, p2))


def _mi_perf_chevrons_sdf(px: float, py: float, cx: float, cy: float, hw: float = 4.2, t: float = 1.65) -> float:
    # Compact double upward chevron ("^^") at top-left performance notch
    def chev(yc: float) -> float:
        return min(
            _sd_segment(px, py, cx - hw, yc + 2.8, cx, yc - 2.2) - t,
            _sd_segment(px, py, cx, yc - 2.2, cx + hw, yc + 2.8) - t,
        )
    return min(chev(cy - 3.6), chev(cy + 3.6))


def _mi_char_h(px: float, py: float, x0: float, y0: float, x1: float, y1: float, ht: float) -> float:
    ym = (y0 + y1) * 0.5
    return min(
        _sd_segment(px, py, x0, y0, x0, y1) - ht,
        _sd_segment(px, py, x1, y0, x1, y1) - ht,
        _sd_segment(px, py, x0, ym, x1, ym) - ht,
    )


def _mi_char_d(px: float, py: float, x0: float, y0: float, x1: float, y1: float, ht: float) -> float:
    ym = (y0 + y1) * 0.5
    r = (y1 - y0) * 0.5
    xc = max(x0, x1 - r)
    d_arc = abs(math.hypot(px - xc, py - ym) - r) - ht if px >= xc else 1e9
    return min(
        _sd_segment(px, py, x0, y0, x0, y1) - ht,
        _sd_segment(px, py, x0, y0, xc, y0) - ht,
        _sd_segment(px, py, x0, y1, xc, y1) - ht,
        d_arc,
    )


def _mi_char_v(px: float, py: float, x0: float, y0: float, x1: float, y1: float, ht: float) -> float:
    xm = (x0 + x1) * 0.5
    return min(
        _sd_segment(px, py, x0, y0, xm, y1) - ht,
        _sd_segment(px, py, x1, y0, xm, y1) - ht,
    )


def _mi_char_p(px: float, py: float, x0: float, y0: float, x1: float, y1: float, ht: float) -> float:
    ym = y0 + (y1 - y0) * 0.54
    r = (ym - y0) * 0.5
    yc = (y0 + ym) * 0.5
    xc = max(x0, x1 - r)
    d_arc = abs(math.hypot(px - xc, py - yc) - r) - ht if px >= xc else 1e9
    return min(
        _sd_segment(px, py, x0, y0, x0, y1) - ht,
        _sd_segment(px, py, x0, y0, xc, y0) - ht,
        _sd_segment(px, py, x0, ym, xc, ym) - ht,
        d_arc,
    )


def _mi_char_n(px: float, py: float, x0: float, y0: float, x1: float, y1: float, ht: float) -> float:
    return min(
        _sd_segment(px, py, x0, y0, x0, y1) - ht,
        _sd_segment(px, py, x0, y0, x1, y1) - ht,
        _sd_segment(px, py, x1, y0, x1, y1) - ht,
    )


def _mi_char_o(px: float, py: float, x0: float, y0: float, x1: float, y1: float, ht: float) -> float:
    r = min((x1 - x0) * 0.45, (y1 - y0) * 0.45)
    return abs(_sd_round_box(px, py, x0, y0, x1, y1, r)) - ht


def _mi_char_5(px: float, py: float, x0: float, y0: float, x1: float, y1: float, ht: float) -> float:
    ym = y0 + (y1 - y0) * 0.46
    r = (y1 - ym) * 0.5
    yc = (ym + y1) * 0.5
    xc = max(x0, x1 - r)
    d_arc = abs(math.hypot(px - xc, py - yc) - r) - ht if px >= xc else 1e9
    return min(
        _sd_segment(px, py, x0, y0, x1, y0) - ht,
        _sd_segment(px, py, x0, y0, x0, ym) - ht,
        _sd_segment(px, py, x0, ym, xc, ym) - ht,
        _sd_segment(px, py, x0, y1, xc, y1) - ht,
        d_arc,
    )


def _mi_char_g(px: float, py: float, x0: float, y0: float, x1: float, y1: float, ht: float) -> float:
    xm = (x0 + x1) * 0.5
    ym = (y0 + y1) * 0.5
    r = min((x1 - x0) * 0.46, (y1 - y0) * 0.46)
    d_ring = abs(_sd_round_box(px, py, x0, y0, x1, y1, r)) - ht
    # Open right gap above midline
    if px > xm + 0.4 and y0 + 2.2 < py < ym - 0.2:
        d_ring = 1e9
    return min(
        d_ring,
        _sd_segment(px, py, xm + 0.4, ym + 0.5, x1, ym + 0.5) - ht,
        _sd_segment(px, py, x1, ym + 0.5, x1, y1 - 1.6) - ht,
    )


def _mi_char_plus(px: float, py: float, cx: float, cy: float, arm: float, ht: float) -> float:
    return min(
        _sd_segment(px, py, cx - arm, cy, cx + arm, cy) - ht,
        _sd_segment(px, py, cx, cy - arm, cx, cy + arm) - ht,
    )


def _mi_battery_palette(sub: str) -> tuple[
    tuple[int, int, int], tuple[int, int, int], tuple[int, int, int], tuple[int, int, int]
]:
    # (charging_green, low_red, power_save_orange, performance_blue)
    if sub == "braun":
        return ((216, 98, 36), (220, 62, 46), (236, 152, 24), (54, 128, 232))
    if sub == "blackgold":
        return ((214, 180, 108), (242, 68, 56), (236, 160, 42), (76, 146, 244))
    return ((29, 205, 58), (250, 56, 46), (255, 159, 4), (51, 130, 255))


def _emit_xiaomi_batteries(out: dict[str, bytes], fam: str, sub: str) -> None:
    """Emit complete v17 HyperOS 3–4 battery suite: 22 hollow + 33 classic (55 PNGs total)."""
    bw, bh = 105, 75
    col_chg, col_low, col_save, col_perf = _mi_battery_palette(sub)
    body_r = 11.5 if fam != "braun" else 4.5
    prog_r = 5.5 if fam != "braun" else 2.0
    sw = 4.8 if fam == "soft" else (3.8 if sub == "line" else 4.3)
    nub_r = 2.6 if fam not in ("braun", "deco", "pixel") else 1.2
    bat_bb = (2.0, 8.0, 98.0, 64.0)

    # --- A. HyperOS 3–4 Hollow Battery (digits inside, 105x75 + 30x75 bolts) ---
    hollow_rad_mask = _mi_sample_sdf(
        bw, bh,
        lambda px, py: _mi_box_sdf(fam, sub, px, py, 9.0, 14.5, 95.5, 60.5, body_r),
        fam, q=3.0, bbox=bat_bb,
    )
    out["hollow_battery_meter_radius.png"] = _mi_encode_mono(bw, bh, hollow_rad_mask, _MI_WHITE, 255)

    def hollow_shape_sdf(px: float, py: float) -> float:
        d_body = _mi_box_sdf(fam, sub, px, py, 9.0, 14.5, 87.5, 60.5, body_r)
        d_nub = _mi_box_sdf(fam, sub, px, py, 89.8, 29.5, 95.5, 45.5, nub_r)
        return min(d_body, d_nub)

    hollow_norm_mask = _mi_sample_sdf(bw, bh, hollow_shape_sdf, fam, q=3.0, bbox=bat_bb)

    # Performance hollow mask: carve clean top-left notch + double upward chevron
    hollow_notch_cut = _mi_sample_sdf(
        bw, bh,
        lambda px, py: _sd_round_box(px, py, 6.0, 10.0, 26.5, 31.0, 6.0),
        fam, q=3.0, bbox=(5.0, 9.0, 28.0, 33.0),
    )
    hollow_perf_chev = _mi_sample_sdf(
        bw, bh,
        lambda px, py: _mi_perf_chevrons_sdf(px, py, 16.5, 21.5, hw=4.4, t=1.65),
        fam, q=3.0, bbox=(9.0, 12.0, 25.0, 31.0),
    )
    hollow_perf_mask = _mi_mask_union(_mi_mask_sub(hollow_norm_mask, hollow_notch_cut), hollow_perf_chev)

    # Hollow backgrounds (low alpha trough: white 92, dark 76, tint 102)
    _mi_put_tri_mono(out, "hollow_battery_meter_normal", bw, bh, hollow_norm_mask,
                     is_battery=True, white_a=92, dark_a=76, tint_a=102)
    _mi_put_tri_mono(out, "hollow_battery_meter_performance", bw, bh, hollow_perf_mask,
                     is_battery=True, white_a=92, dark_a=76, tint_a=102)

    # Hollow progress fills
    _mi_put_tri_mono(out, "hollow_battery_meter_progress_normal", bw, bh, hollow_norm_mask,
                     is_battery=True, white_a=230, dark_a=191, tint_a=255)
    out["hollow_battery_meter_progress_charging.png"] = _mi_encode_mono(bw, bh, hollow_norm_mask, col_chg, 255)
    out["hollow_battery_meter_progress_low.png"] = _mi_encode_mono(bw, bh, hollow_norm_mask, col_low, 255)
    out["hollow_battery_meter_progress_power_save.png"] = _mi_encode_mono(bw, bh, hollow_norm_mask, col_save, 255)
    out["hollow_battery_meter_progress_performance.png"] = _mi_encode_mono(bw, bh, hollow_perf_mask, col_perf, 255)
    out["hollow_battery_meter_progress_performance_tint.png"] = _mi_encode_mono(bw, bh, hollow_perf_mask, _MI_BLACK, 255)
    out["hollow_battery_meter_progress_performance_charging.png"] = _mi_encode_mono(bw, bh, hollow_perf_mask, col_chg, 255)

    # Hollow standalone charging / quick-charging bolts (30x75)
    hchg_mask = _mi_sample_sdf(
        30, bh,
        lambda px, py: _mi_bolt_single_sdf(px, py, 13.0, 37.5, 2.35, 2.40),
        fam, q=2.0, bbox=(0.0, 14.0, 28.0, 61.0),
    )
    hqchg_mask = _mi_sample_sdf(
        30, bh,
        lambda px, py: _mi_bolt_double_sdf(px, py, 12.5, 37.5, 2.10, 2.05),
        fam, q=2.0, bbox=(0.0, 14.0, 28.0, 61.0),
    )
    _mi_put_tri_mono(out, "hollow_battery_meter_charging", 30, bh, hchg_mask, is_battery=True)
    _mi_put_tri_mono(out, "hollow_battery_meter_quick_charging", 30, bh, hqchg_mask, is_battery=True)

    # --- B. Classic Battery (digits outside / graphical, 105x75) ---
    in_r = max(2.0, body_r - sw)

    def classic_frame_sdf(px: float, py: float) -> float:
        d_out = _mi_box_sdf(fam, sub, px, py, 9.5, 15.5, 88.5, 59.5, body_r)
        d_in = _mi_box_sdf(fam, sub, px, py, 9.5 + sw, 15.5 + sw, 88.5 - sw, 59.5 - sw, in_r)
        d_ring = max(d_out, -d_in)
        d_nub = _mi_box_sdf(fam, sub, px, py, 90.2, 29.5, 95.5, 45.5, nub_r)
        return min(d_ring, d_nub)

    bg_norm = _mi_sample_sdf(bw, bh, classic_frame_sdf, fam, q=3.0, bbox=bat_bb)

    # Center bolts & cutouts for classic charge / quick_charge
    bolt_bb = (30.0, 10.0, 68.0, 65.0)
    c_bolt1 = _mi_sample_sdf(
        bw, bh, lambda px, py: _mi_bolt_single_sdf(px, py, 49.0, 37.5, 2.35, 2.45),
        fam, q=2.0, bbox=bolt_bb,
    )
    c_bolt1_cut = _mi_sample_sdf(
        bw, bh, lambda px, py: _mi_bolt_single_sdf(px, py, 49.0, 37.5, 2.35, 2.45) - 3.6,
        fam, q=2.0, bbox=bolt_bb,
    )
    c_bolt2 = _mi_sample_sdf(
        bw, bh, lambda px, py: _mi_bolt_double_sdf(px, py, 49.0, 37.5, 2.15, 2.15),
        fam, q=2.0, bbox=bolt_bb,
    )
    c_bolt2_cut = _mi_sample_sdf(
        bw, bh, lambda px, py: _mi_bolt_double_sdf(px, py, 49.0, 37.5, 2.15, 2.15) - 3.6,
        fam, q=2.0, bbox=bolt_bb,
    )

    bg_chg = _mi_mask_union(_mi_mask_sub(bg_norm, c_bolt1_cut), c_bolt1)
    bg_qchg = _mi_mask_union(_mi_mask_sub(bg_norm, c_bolt2_cut), c_bolt2)

    # Performance classic frame (top-left notch + chevrons at (12.5, 19.5))
    perf_cut = _mi_sample_sdf(
        bw, bh, lambda px, py: _sd_round_box(px, py, 2.0, 7.0, 24.5, 29.5, 5.0),
        fam, q=3.0, bbox=(2.0, 7.0, 26.0, 31.0),
    )
    perf_chev = _mi_sample_sdf(
        bw, bh, lambda px, py: _mi_perf_chevrons_sdf(px, py, 13.0, 19.5, hw=4.8, t=1.75),
        fam, q=3.0, bbox=(3.0, 8.0, 23.0, 30.0),
    )
    bg_perf = _mi_mask_union(_mi_mask_sub(bg_norm, perf_cut), perf_chev)
    bg_perf_chg = _mi_mask_union(_mi_mask_sub(bg_perf, c_bolt1_cut), c_bolt1)
    bg_perf_qchg = _mi_mask_union(_mi_mask_sub(bg_perf, c_bolt2_cut), c_bolt2)

    _mi_put_tri_mono(out, "battery_meter_bg", bw, bh, bg_norm, is_battery=True)
    _mi_put_tri_mono(out, "battery_meter_bg_charge", bw, bh, bg_chg, is_battery=True)
    _mi_put_tri_mono(out, "battery_meter_bg_quick_charge", bw, bh, bg_qchg, is_battery=True)
    _mi_put_tri_mono(out, "battery_meter_bg_performance", bw, bh, bg_perf, is_battery=True)
    _mi_put_tri_mono(out, "battery_meter_bg_performance_charge", bw, bh, bg_perf_chg, is_battery=True)
    _mi_put_tri_mono(out, "battery_meter_bg_performance_quick_charge", bw, bh, bg_perf_qchg, is_battery=True)

    # Classic inner progress fills (bbox 18..81, 24..51)
    prog_bb = (16.0, 22.0, 83.0, 53.0)
    prog_full = _mi_sample_sdf(
        bw, bh,
        lambda px, py: _mi_box_sdf(fam, sub, px, py, 18.0, 24.0, 80.5, 51.0, prog_r),
        fam, q=3.0, bbox=prog_bb,
    )
    prog_chg = _mi_mask_sub(prog_full, c_bolt1_cut)
    prog_qchg = _mi_mask_sub(prog_full, c_bolt2_cut)

    out["battery_meter_progress_radius.png"] = _mi_encode_mono(bw, bh, prog_full, _MI_WHITE, 255)
    out["battery_meter_progress_normal.png"] = _mi_encode_mono(bw, bh, prog_full, _MI_WHITE, 230)
    out["battery_meter_progress_normal_dark.png"] = _mi_encode_mono(bw, bh, prog_full, _MI_BLACK, 191)
    out["battery_meter_progress_low.png"] = _mi_encode_mono(bw, bh, prog_full, col_low, 255)
    out["battery_meter_progress_power_save.png"] = _mi_encode_mono(bw, bh, prog_full, col_save, 255)

    out["battery_meter_progress_charging.png"] = _mi_encode_mono(bw, bh, prog_chg, col_chg, 255)
    out["battery_meter_progress_charging_tint.png"] = _mi_encode_mono(bw, bh, prog_chg, _MI_BLACK, 255)
    out["battery_meter_progress_quick_charging.png"] = _mi_encode_mono(bw, bh, prog_qchg, col_chg, 255)
    out["battery_meter_progress_quick_charging_tint.png"] = _mi_encode_mono(bw, bh, prog_qchg, _MI_BLACK, 255)

    out["battery_meter_progress_performance.png"] = _mi_encode_mono(bw, bh, prog_full, col_perf, 255)
    out["battery_meter_progress_performance_tint.png"] = _mi_encode_mono(bw, bh, prog_full, _MI_BLACK, 255)
    out["battery_meter_progress_performance_charging.png"] = _mi_encode_mono(bw, bh, prog_chg, col_chg, 255)
    out["battery_meter_progress_performance_charging_tint.png"] = _mi_encode_mono(bw, bh, prog_chg, _MI_BLACK, 255)
    out["battery_meter_progress_performance_quick_charging.png"] = _mi_encode_mono(bw, bh, prog_qchg, col_chg, 255)
    out["battery_meter_progress_performance_quick_charging_tint.png"] = _mi_encode_mono(bw, bh, prog_qchg, _MI_BLACK, 255)


def _emit_xiaomi_wifi(out: dict[str, bytes], fam: str, sub: str) -> None:
    """Emit Xiaomi v17 Wi-Fi levels 0..3, unavailable 0..3, hotspot AP, and traffic arrows (36 PNGs)."""
    w, h = 60, 60
    cx, cy = 30.0, 44.5
    if fam == "soft":
        thick, dot_r, half_ang, butt = 3.0, 4.7, 0.74, False
    elif fam == "braun":
        thick, dot_r, half_ang, butt = 2.35, 3.9, 0.78, True
    elif fam == "deco":
        thick = 2.05 if sub == "line" else 2.45
        dot_r, half_ang, butt = 3.8, 0.76, (sub in ("origami", "blackgold"))
    else:
        thick, dot_r, half_ang, butt = 2.55, 4.1, 0.76, False
    radii = (11.5, 20.2, 29.0)

    def make_arc(r_arc: float) -> list[float]:
        def fn(px: float, py: float) -> float:
            if sub == "origami":
                if cy - py < -1.0:
                    return 1e9
                d = min(
                    _sd_segment_butt(px, py, cx, cy - r_arc, cx - r_arc * 0.66, cy - r_arc * 0.46, thick * 0.96),
                    _sd_segment_butt(px, py, cx, cy - r_arc, cx + r_arc * 0.66, cy - r_arc * 0.46, thick * 0.96),
                )
            else:
                d = _sd_ring_arc(px, py, cx, cy, r_arc, thick, half_ang, butt=butt)
            if sub == "sketch":
                d += _sketch_wobble(px, py, r_arc)
            return d
        return _mi_sample_sdf(w, h, fn, fam, q=3.0, bbox=(3.0, 10.0, 57.0, 50.0))

    def dot_fn(px: float, py: float) -> float:
        if fam == "braun":
            return _sd_round_box(px, py, cx - dot_r, cy - dot_r, cx + dot_r, cy + dot_r, 1.0)
        if fam == "deco" and sub in ("origami", "blackgold"):
            return _sd_chamfer_box(px, py, cx - dot_r, cy - dot_r, cx + dot_r, cy + dot_r, 2.4)
        return _sd_circle(px, py, cx, cy, dot_r)

    dot_m = _mi_sample_sdf(w, h, dot_fn, fam, q=3.0, bbox=(22.0, 36.0, 38.0, 52.0))
    arc_ms = [make_arc(r) for r in radii]
    all_parts = [dot_m, arc_ms[0], arc_ms[1], arc_ms[2]]
    empty_m = [0.0] * (w * h)

    # Bottom-right unavailable X cutout + glyph
    xcx, xcy, xr = 46.0, 41.5, 5.6
    x_cut = _mi_sample_sdf(
        w, h,
        lambda px, py: min(
            _sd_segment(px, py, xcx - xr, xcy - xr, xcx + xr, xcy + xr) - 4.4,
            _sd_segment(px, py, xcx - xr, xcy + xr, xcx + xr, xcy - xr) - 4.4,
        ),
        fam, q=2.0, bbox=(35.0, 30.0, 58.0, 53.0),
    )
    x_glyph = _mi_sample_sdf(
        w, h,
        lambda px, py: min(
            _sd_segment(px, py, xcx - xr, xcy - xr, xcx + xr, xcy + xr) - 2.1,
            _sd_segment(px, py, xcx - xr, xcy + xr, xcx + xr, xcy - xr) - 2.1,
        ),
        fam, q=2.0, bbox=(37.0, 32.0, 56.0, 51.0),
    )

    for lvl in range(4):
        hi = empty_m[:]
        lo = empty_m[:]
        # level 0: all dim; level k (1..3): dot + first k arcs active
        active_cnt = 0 if lvl == 0 else (lvl + 1)
        for idx, part in enumerate(all_parts):
            if idx < active_cnt:
                hi = _mi_mask_union(hi, part)
            else:
                lo = _mi_mask_union(lo, part)
        _mi_put_tri_two(out, f"stat_sys_wifi_signal_{lvl}", w, h, hi, lo)

        u_hi = _mi_mask_union(_mi_mask_sub(hi, x_cut), x_glyph)
        u_lo = _mi_mask_sub(lo, x_cut)
        _mi_put_tri_two(out, f"stat_sys_wifi_signal_unavailable_{lvl}", w, h, u_hi, u_lo)

    # Personal hotspot (57x60): twin interlocking links mirroring official stat_sys_wifi_ap_on
    ap_w = 57
    r_ring = 10.6
    ht_ring = 2.15 if fam != "soft" else 2.55
    ring1 = _mi_sample_sdf(
        ap_w, h,
        lambda px, py: abs(_sd_circle(px, py, 21.0, 34.5, r_ring)) - ht_ring,
        fam, q=3.0, bbox=(6.0, 19.0, 36.0, 49.0),
    )
    ring2 = _mi_sample_sdf(
        ap_w, h,
        lambda px, py: abs(_sd_circle(px, py, 36.0, 25.5, r_ring)) - ht_ring,
        fam, q=3.0, bbox=(21.0, 10.0, 51.0, 40.0),
    )
    # Clean interlocking gap at upper-right crossing (ring2 passes over ring1)
    cut1 = _mi_sample_sdf(
        ap_w, h,
        lambda px, py: _sd_circle(px, py, 25.8, 25.0, 3.6),
        fam, q=3.0, bbox=(20.0, 19.0, 32.0, 31.0),
    )
    cut2 = _mi_sample_sdf(
        ap_w, h,
        lambda px, py: _sd_circle(px, py, 31.2, 35.0, 3.6),
        fam, q=3.0, bbox=(25.0, 29.0, 37.0, 41.0),
    )
    ap_mask = _mi_mask_union(_mi_mask_sub(ring1, cut1), _mi_mask_sub(ring2, cut2))
    _mi_put_tri_mono(out, "stat_sys_wifi_ap_on", ap_w, h, ap_mask)

    # Wi-Fi traffic arrows (18x60): up (out) and down (in) triangles
    aw = 18
    up_pts = ((9.0, 33.2), (14.2, 39.2), (3.8, 39.2))
    dn_pts = ((9.0, 48.8), (14.2, 42.8), (3.8, 42.8))
    tr_r = 0.65 if fam == "soft" else (0.30 if fam == "sleek" else 0.0)
    up_m = _mi_sample_sdf(aw, h, lambda px, py: _sd_poly(px, py, up_pts) - tr_r, fam, q=2.0, bbox=(2.0, 32.0, 16.0, 41.0))
    dn_m = _mi_sample_sdf(aw, h, lambda px, py: _sd_poly(px, py, dn_pts) - tr_r, fam, q=2.0, bbox=(2.0, 41.0, 16.0, 50.0))
    _mi_put_tri_two(out, "stat_sys_wifi_in", aw, h, dn_m, up_m)
    _mi_put_tri_two(out, "stat_sys_wifi_out", aw, h, up_m, dn_m)
    _mi_put_tri_two(out, "stat_sys_wifi_inout", aw, h, _mi_mask_union(up_m, dn_m), [0.0] * (aw * h))


def _emit_xiaomi_signal_and_comm(out: dict[str, bytes], fam: str, sub: str) -> None:
    """Emit Xiaomi v17 cellular signal, satellite, VoNR/HD+, flight, no-SIM, VPN (45 PNGs)."""
    h = 60
    sw_bar = 61
    if fam == "soft":
        bar_w, gap, heights = 8.4, 4.0, (14.0, 22.0, 30.0, 38.0)
    elif fam == "braun":
        bar_w, gap, heights = 7.4, 4.8, (12.0, 20.5, 29.0, 37.5)
    else:
        bar_w, gap, heights = 7.8, 4.6, (13.0, 21.0, 29.5, 37.5)
    total_w = 4 * bar_w + 3 * gap
    x_start = (sw_bar - total_w) * 0.5
    y_bot = 48.5

    bar_ms: list[list[float]] = []
    for idx, bh in enumerate(heights):
        bx0 = x_start + idx * (bar_w + gap)
        bx1 = bx0 + bar_w
        by0 = y_bot - bh
        r_bar = bar_w * (0.48 if fam == "soft" else 0.44)

        def bar_fn(px: float, py: float, x0=bx0, y0=by0, x1=bx1, rb=r_bar, bi=idx) -> float:
            if fam == "deco" and sub == "line":
                d = max(
                    _sd_round_box(px, py, x0, y0, x1, y_bot, 2.8),
                    -_sd_round_box(px, py, x0 + 2.0, y0 + 2.0, x1 - 2.0, y_bot - 2.0, 1.0),
                )
            elif fam == "deco" and sub == "origami":
                d = _sd_chamfer_box(px, py, x0, y0, x1, y_bot, 2.8)
            else:
                d = _mi_box_sdf(fam, sub, px, py, x0, y0, x1, y_bot, rb)
            if sub == "sketch":
                d += _sketch_wobble(px, py, bi * 1.1)
            return d

        bar_ms.append(_mi_sample_sdf(sw_bar, h, bar_fn, fam, q=3.0, bbox=(bx0 - 2.0, by0 - 2.0, bx1 + 2.0, y_bot + 2.0)))

    empty_sig = [0.0] * (sw_bar * h)
    all_bars = empty_sig[:]
    for bm in bar_ms:
        all_bars = _mi_mask_union(all_bars, bm)

    for lvl in range(5):
        hi = empty_sig[:]
        lo = empty_sig[:]
        for idx, bm in enumerate(bar_ms):
            if idx < lvl:
                hi = _mi_mask_union(hi, bm)
            else:
                lo = _mi_mask_union(lo, bm)
        _mi_put_tri_two(out, f"stat_sys_signal_{lvl}", sw_bar, h, hi, lo)

    # stat_sys_signal_null: 4 dim bars + top-left X
    nx, ny, nr = 16.5, 16.0, 6.2
    null_x = _mi_sample_sdf(
        sw_bar, h,
        lambda px, py: min(
            _sd_segment(px, py, nx - nr, ny - nr, nx + nr, ny + nr) - 2.15,
            _sd_segment(px, py, nx - nr, ny + nr, nx + nr, ny - nr) - 2.15,
        ),
        fam, q=2.0, bbox=(6.0, 6.0, 27.0, 27.0),
    )
    _mi_put_tri_two(out, "stat_sys_signal_null", sw_bar, h, null_x, all_bars)

    # stat_sys_signal_satellite_null (HyperOS 3–4 new): 4 dim bars + bottom-right cutout X
    sx, sy, sr = 43.0, 39.5, 6.2
    sat_cut = _mi_sample_sdf(
        sw_bar, h,
        lambda px, py: min(
            _sd_segment(px, py, sx - sr, sy - sr, sx + sr, sy + sr) - 4.4,
            _sd_segment(px, py, sx - sr, sy + sr, sx + sr, sy - sr) - 4.4,
        ),
        fam, q=2.0, bbox=(31.0, 28.0, 56.0, 51.0),
    )
    sat_x = _mi_sample_sdf(
        sw_bar, h,
        lambda px, py: min(
            _sd_segment(px, py, sx - sr, sy - sr, sx + sr, sy + sr) - 2.15,
            _sd_segment(px, py, sx - sr, sy + sr, sx + sr, sy - sr) - 2.15,
        ),
        fam, q=2.0, bbox=(33.0, 30.0, 54.0, 49.0),
    )
    _mi_put_tri_two(out, "stat_sys_signal_satellite_null", sw_bar, h, sat_x, _mi_mask_sub(all_bars, sat_cut))

    # stat_sys_satellite_connected / disconnected (70x60, upper-left satellite glyph)
    sat_w = 70

    def sat_glyph_sdf(px: float, py: float) -> float:
        # 45-degree rotated satellite body + solar panels centered around (21, 18)
        u = (px - 21.0) * 0.7071067811865476 + (py - 18.0) * 0.7071067811865476
        v = -(px - 21.0) * 0.7071067811865476 + (py - 18.0) * 0.7071067811865476
        body = _sd_round_box(u, v, -3.4, -5.2, 3.4, 5.2, 2.2)
        wing_l = _sd_round_box(u, v, -14.2, -3.4, -5.4, 3.4, 1.4)
        wing_r = _sd_round_box(u, v, 5.4, -3.4, 14.2, 3.4, 1.4)
        bar = _sd_segment(u, v, -5.6, 0.0, 5.6, 0.0) - 1.3
        dish = _sd_circle(u, v, 0.0, 7.6, 2.2)
        return min(body, wing_l, wing_r, bar, dish)

    sat_m = _mi_sample_sdf(sat_w, h, sat_glyph_sdf, fam, q=2.0, bbox=(4.0, 2.0, 40.0, 34.0))
    _mi_put_tri_mono(out, "stat_sys_satellite_connected", sat_w, h, sat_m)
    _mi_put_tri_mono(out, "stat_sys_satellite_disconnected", sat_w, h, sat_m, white_a=92, dark_a=76, tint_a=102)

    # stat_sys_signal_vonr_vo5g (54x60, HyperOS 3–4 new): rounded square badge with cutout "Vo / 5G"
    vo_w = 54
    vo_badge = _mi_sample_sdf(
        vo_w, h, lambda px, py: _mi_box_sdf(fam, sub, px, py, 7.0, 10.0, 47.0, 50.0, 8.5),
        fam, q=3.0, bbox=(5.0, 8.0, 49.0, 52.0),
    )
    vo_txt = _mi_sample_sdf(
        vo_w, h,
        lambda px, py: min(
            _mi_char_v(px, py, 14.0, 15.0, 24.5, 27.5, 1.75),
            _mi_char_o(px, py, 28.5, 18.0, 39.0, 27.5, 1.75),
            _mi_char_5(px, py, 14.5, 32.0, 24.5, 44.5, 1.75),
            _mi_char_g(px, py, 28.0, 32.0, 39.5, 44.5, 1.75),
        ),
        fam, q=2.0, bbox=(11.0, 12.0, 43.0, 48.0),
    )
    _mi_put_tri_mono(out, "stat_sys_signal_vonr_vo5g", vo_w, h, _mi_mask_sub(vo_badge, vo_txt))

    # stat_sys_signal_vonr_hd_plus (75x60, HyperOS 3–4 new): capsule badge with cutout "HD+"
    hdp_w = 75
    hdp_badge = _mi_sample_sdf(
        hdp_w, h, lambda px, py: _mi_box_sdf(fam, sub, px, py, 7.0, 11.5, 68.0, 48.5, 10.0),
        fam, q=3.0, bbox=(5.0, 9.0, 70.0, 51.0),
    )
    hdp_txt = _mi_sample_sdf(
        hdp_w, h,
        lambda px, py: min(
            _mi_char_h(px, py, 15.5, 21.0, 27.5, 39.0, 2.05),
            _mi_char_d(px, py, 33.0, 21.0, 45.5, 39.0, 2.05),
            _mi_char_plus(px, py, 56.5, 30.0, 6.2, 2.05),
        ),
        fam, q=2.0, bbox=(12.0, 18.0, 65.0, 42.0),
    )
    _mi_put_tri_mono(out, "stat_sys_signal_vonr_hd_plus", hdp_w, h, _mi_mask_sub(hdp_badge, hdp_txt))

    # stat_sys_speech_hd (57x60): handset arch above crisp "HD"
    shd_w = 57
    shd_m = _mi_sample_sdf(
        shd_w, h,
        lambda px, py: min(
            _sd_ring_arc(px, py, 28.5, 28.0, 15.0, 2.6, 1.08, butt=False),
            _mi_char_h(px, py, 11.5, 31.0, 24.5, 48.0, 2.2),
            _mi_char_d(px, py, 31.0, 31.0, 44.5, 48.0, 2.2),
        ),
        fam, q=2.0, bbox=(7.0, 9.0, 50.0, 51.0),
    )
    _mi_put_tri_mono(out, "stat_sys_speech_hd", shd_w, h, shd_m)

    # stat_sys_vpn (75x60): capsule badge with cutout "VPN"
    vpn_w = 75
    vpn_badge = _mi_sample_sdf(
        vpn_w, h, lambda px, py: _mi_box_sdf(fam, sub, px, py, 7.0, 12.0, 68.0, 48.0, 10.0),
        fam, q=3.0, bbox=(5.0, 10.0, 70.0, 50.0),
    )
    vpn_txt = _mi_sample_sdf(
        vpn_w, h,
        lambda px, py: min(
            _mi_char_v(px, py, 14.5, 21.5, 26.5, 38.5, 1.95),
            _mi_char_p(px, py, 32.0, 21.5, 43.0, 38.5, 1.95),
            _mi_char_n(px, py, 48.5, 21.5, 59.5, 38.5, 1.95),
        ),
        fam, q=2.0, bbox=(11.0, 18.0, 64.0, 42.0),
    )
    _mi_put_tri_mono(out, "stat_sys_vpn", vpn_w, h, _mi_mask_sub(vpn_badge, vpn_txt))

    # stat_sys_signal_flightmode (63x60): crisp centered airplane
    air_w = 63
    acx, acy = 31.5, 30.0
    plane = (
        (acx, acy - 18.5), (acx + 4.0, acy - 13.5), (acx + 4.0, acy - 4.0), (acx + 18.5, acy + 4.5),
        (acx + 18.5, acy + 8.5), (acx + 4.0, acy + 4.0), (acx + 4.0, acy + 12.2), (acx + 9.2, acy + 15.8),
        (acx + 9.2, acy + 18.6), (acx, acy + 16.2), (acx - 9.2, acy + 18.6), (acx - 9.2, acy + 15.8),
        (acx - 4.0, acy + 12.2), (acx - 4.0, acy + 4.0), (acx - 18.5, acy + 8.5), (acx - 18.5, acy + 4.5),
        (acx - 4.0, acy - 4.0), (acx - 4.0, acy - 13.5),
    )
    air_m = _mi_sample_sdf(air_w, h, lambda px, py: _sd_poly(px, py, plane), fam, q=3.0, bbox=(9.0, 9.0, 54.0, 51.0))
    _mi_put_tri_mono(out, "stat_sys_signal_flightmode", air_w, h, air_m)

    # stat_sys_no_sim (61x60): solid chamfered SIM card with cutout X
    ns_w = 61
    sim_poly = ((13.0, 11.5), (38.0, 11.5), (49.0, 22.5), (49.0, 48.5), (13.0, 48.5))
    sim_body = _mi_sample_sdf(
        ns_w, h, lambda px, py: _sd_poly(px, py, sim_poly) - 2.2,
        fam, q=3.0, bbox=(9.0, 9.0, 53.0, 52.0),
    )
    sim_x = _mi_sample_sdf(
        ns_w, h,
        lambda px, py: min(
            _sd_segment(px, py, 23.0, 24.0, 38.0, 39.0) - 2.2,
            _sd_segment(px, py, 23.0, 39.0, 38.0, 24.0) - 2.2,
        ),
        fam, q=2.0, bbox=(19.0, 20.0, 42.0, 43.0),
    )
    _mi_put_tri_mono(out, "stat_sys_no_sim", ns_w, h, _mi_mask_sub(sim_body, sim_x))


def _emit_xiaomi_companions(out: dict[str, bytes], fam: str, sub: str) -> None:
    """Emit Xiaomi v17 Bluetooth, DND, alarm, silent, vibrate, GPS, headsets (30 PNGs)."""
    h = 60
    sw = 2.45 if fam == "soft" else (1.85 if sub == "line" else 2.15)

    # Bluetooth (45x60) & Connected (48x60)
    def bt_sdf(px: float, py: float, cx: float) -> float:
        cy = 30.0
        bw = 10.5
        d = min(
            _sd_segment(px, py, cx - 1.0, cy - 18.0, cx - 1.0, cy + 18.0) - sw,
            _sd_segment(px, py, cx - 1.0, cy - 18.0, cx + bw, cy - 8.4) - sw,
            _sd_segment(px, py, cx + bw, cy - 8.4, cx - bw + 1.0, cy + 8.6) - sw,
            _sd_segment(px, py, cx - 1.0, cy + 18.0, cx + bw, cy + 8.4) - sw,
            _sd_segment(px, py, cx + bw, cy + 8.4, cx - bw + 1.0, cy - 8.6) - sw,
        )
        return d + (_sketch_wobble(px, py, 0.7) if sub == "sketch" else 0.0)

    bt_m = _mi_sample_sdf(45, h, lambda px, py: bt_sdf(px, py, 22.5), fam, q=3.0, bbox=(6.0, 8.0, 39.0, 52.0))
    _mi_put_tri_mono(out, "stat_sys_data_bluetooth", 45, h, bt_m)
    btc_m = _mi_sample_sdf(
        48, h,
        lambda px, py: min(
            bt_sdf(px, py, 24.0),
            _sd_circle(px, py, 7.5, 30.0, 3.0),
            _sd_circle(px, py, 40.5, 30.0, 3.0),
        ),
        fam, q=3.0, bbox=(3.0, 8.0, 45.0, 52.0),
    )
    _mi_put_tri_mono(out, "stat_sys_data_bluetooth_connected", 48, h, btc_m)

    # Quiet mode / DND (48x60): crisp crescent moon matching HyperOS v17
    moon_m = _mi_sample_sdf(
        48, h,
        lambda px, py: max(_sd_circle(px, py, 24.5, 30.5, 17.5), -_sd_circle(px, py, 33.0, 22.0, 14.8)),
        fam, q=3.0, bbox=(5.0, 10.0, 44.0, 50.0),
    )
    _mi_put_tri_mono(out, "stat_sys_quiet_mode", 48, h, moon_m)

    # Alarm (54x60)
    acx, acy = 27.0, 31.5

    def alarm_sdf(px: float, py: float) -> float:
        if sub in ("origami", "blackgold"):
            ring = abs(_sd_chamfer_box(px, py, acx - 15.0, acy - 15.0, acx + 15.0, acy + 15.0, 7.5)) - sw
        else:
            ring = abs(_sd_circle(px, py, acx, acy, 15.0)) - sw
        return min(
            ring,
            _sd_segment(px, py, acx, acy, acx, acy - 8.0) - sw * 0.9,
            _sd_segment(px, py, acx, acy, acx + 6.5, acy + 3.5) - sw * 0.9,
            _sd_segment(px, py, acx - 15.5, acy - 11.0, acx - 9.0, acy - 16.5) - sw,
            _sd_segment(px, py, acx + 15.5, acy - 11.0, acx + 9.0, acy - 16.5) - sw,
            _sd_segment(px, py, acx - 11.0, acy + 14.0, acx - 14.0, acy + 17.5) - sw * 0.9,
            _sd_segment(px, py, acx + 11.0, acy + 14.0, acx + 14.0, acy + 17.5) - sw * 0.9,
        )

    _mi_put_tri_mono(out, "stat_sys_alarm", 54, h,
                     _mi_sample_sdf(54, h, alarm_sdf, fam, q=3.0, bbox=(6.0, 8.0, 48.0, 52.0)))

    # Ringer silent (51x60): crossed bell
    scx, scy = 25.5, 30.0
    bell_poly = (
        (scx, scy - 15.5), (scx + 10.2, scy - 7.0), (scx + 12.6, scy + 8.5), (scx + 15.5, scy + 11.5),
        (scx - 15.5, scy + 11.5), (scx - 12.6, scy + 8.5), (scx - 10.2, scy - 7.0),
    )
    bell_m = _mi_sample_sdf(
        51, h,
        lambda px, py: min(
            _sd_poly(px, py, bell_poly) if sub == "origami" else abs(_sd_poly(px, py, bell_poly)) - sw,
            _sd_circle(px, py, scx, scy + 14.8, 3.8),
        ),
        fam, q=3.0, bbox=(6.0, 8.0, 45.0, 52.0),
    )
    slash_cut = _mi_sample_sdf(
        51, h,
        lambda px, py: _sd_segment(px, py, scx - 16.5, scy - 15.5, scx + 16.5, scy + 15.5) - (sw + 2.6),
        fam, q=3.0, bbox=(5.0, 8.0, 46.0, 52.0),
    )
    slash_m = _mi_sample_sdf(
        51, h,
        lambda px, py: _sd_segment(px, py, scx - 16.0, scy - 15.0, scx + 16.0, scy + 15.0) - sw,
        fam, q=3.0, bbox=(5.0, 8.0, 46.0, 52.0),
    )
    _mi_put_tri_mono(out, "stat_sys_ringer_silent", 51, h, _mi_mask_union(_mi_mask_sub(bell_m, slash_cut), slash_m))

    # Ringer vibrate (63x60): phone + vibration waves
    vcx, vcy = 31.5, 30.0
    vib_m = _mi_sample_sdf(
        63, h,
        lambda px, py: min(
            max(_mi_box_sdf(fam, sub, px, py, vcx - 9.5, vcy - 16.0, vcx + 9.5, vcy + 16.0, 3.6),
                -_mi_box_sdf(fam, sub, px, py, vcx - 5.5, vcy - 12.0, vcx + 5.5, vcy + 12.0, 1.5)),
            _sd_segment(px, py, vcx - 15.5, vcy - 8.5, vcx - 18.5, vcy - 2.8) - sw * 0.9,
            _sd_segment(px, py, vcx - 18.5, vcy - 2.8, vcx - 15.5, vcy + 2.8) - sw * 0.9,
            _sd_segment(px, py, vcx - 15.5, vcy + 2.8, vcx - 18.5, vcy + 8.5) - sw * 0.9,
            _sd_segment(px, py, vcx + 15.5, vcy - 8.5, vcx + 18.5, vcy - 2.8) - sw * 0.9,
            _sd_segment(px, py, vcx + 18.5, vcy - 2.8, vcx + 15.5, vcy + 2.8) - sw * 0.9,
            _sd_segment(px, py, vcx + 15.5, vcy + 2.8, vcx + 18.5, vcy + 8.5) - sw * 0.9,
        ),
        fam, q=3.0, bbox=(8.0, 9.0, 55.0, 51.0),
    )
    _mi_put_tri_mono(out, "stat_sys_ringer_vibrate", 63, h, vib_m)

    # GPS pin (48x60): teardrop pin with center cutout circle
    pin_tri = ((10.5, 29.0), (37.5, 29.0), (24.0, 50.5))
    gps_body = _mi_sample_sdf(
        48, h,
        lambda px, py: min(_sd_circle(px, py, 24.0, 23.5, 14.2), _sd_poly(px, py, pin_tri)),
        fam, q=3.0, bbox=(7.0, 7.0, 41.0, 53.0),
    )
    gps_hole = _mi_sample_sdf(
        48, h, lambda px, py: _sd_circle(px, py, 24.0, 23.5, 5.6),
        fam, q=3.0, bbox=(16.0, 15.0, 32.0, 32.0),
    )
    _mi_put_tri_mono(out, "stat_sys_gps_on", 48, h, _mi_mask_sub(gps_body, gps_hole))

    # Wired headset (without mic & with mic, 54x60)
    hcx, hcy = 27.0, 29.0
    hs_base = _mi_sample_sdf(
        54, h,
        lambda px, py: min(
            _sd_ring_arc(px, py, hcx, hcy, 15.2, sw, 1.57, butt=False),
            _mi_box_sdf(fam, sub, px, py, hcx - 18.2, hcy - 0.5, hcx - 10.6, hcy + 13.5, 3.6),
            _mi_box_sdf(fam, sub, px, py, hcx + 10.6, hcy - 0.5, hcx + 18.2, hcy + 13.5, 3.6),
        ),
        fam, q=3.0, bbox=(6.0, 9.0, 48.0, 48.0),
    )
    hs_mic = _mi_sample_sdf(
        54, h,
        lambda px, py: min(
            _sd_segment(px, py, hcx + 14.4, hcy + 12.5, hcx + 8.0, hcy + 19.5) - sw * 0.85,
            _sd_segment(px, py, hcx + 8.0, hcy + 19.5, hcx - 1.0, hcy + 19.5) - sw * 0.85,
            _sd_circle(px, py, hcx - 2.2, hcy + 19.5, 3.0),
        ),
        fam, q=3.0, bbox=(18.0, 36.0, 46.0, 54.0),
    )
    _mi_put_tri_mono(out, "stat_sys_headset_without_mic", 54, h, hs_base)
    _mi_put_tri_mono(out, "stat_sys_headset", 54, h, _mi_mask_union(hs_base, hs_mic))

    # Wireless TWS earbuds pair (63x60)
    tws_m = _mi_sample_sdf(
        63, h,
        lambda px, py: min(
            _sd_circle(px, py, 19.0, 22.0, 8.8),
            _mi_box_sdf(fam, sub, px, py, 21.5, 22.0, 28.0, 48.0, 3.2),
            _sd_circle(px, py, 44.0, 22.0, 8.8),
            _mi_box_sdf(fam, sub, px, py, 35.0, 22.0, 41.5, 48.0, 3.2),
        ),
        fam, q=3.0, bbox=(7.0, 10.0, 56.0, 51.0),
    )
    tws_cut = _mi_sample_sdf(
        63, h,
        lambda px, py: min(
            _sd_circle(px, py, 16.0, 22.0, 2.8),
            _sd_circle(px, py, 47.0, 22.0, 2.8),
        ),
        fam, q=3.0, bbox=(10.0, 16.0, 53.0, 28.0),
    )
    _mi_put_tri_mono(out, "stat_sys_wireless_headset", 63, h, _mi_mask_sub(tws_m, tws_cut))


def render_xiaomi_statusbar_icons(m: dict) -> dict[str, bytes]:
    """Xiaomi HyperOS 3–4 (v17) full status-bar suite (166 PNGs, bare filenames).

    Returns ``{filename: png_bytes}`` without directory prefix; callers place the same
    map into both ``res/drawable-xxhdpi/`` and ``nightmode/res/drawable-xxhdpi/``
    because HyperOS switches light/dark/tinted status-bar states via filename suffixes
    (``""`` / ``_darkmode`` / ``_tint`` for ``stat_sys_*``, ``""`` / ``_dark`` / ``_tint``
    for battery drawables).
    """
    style = (m.get("style") if isinstance(m, dict) else None) or "toast"
    fam = style_family(style)
    sub = _sub_style(style)
    out: dict[str, bytes] = {}
    _emit_xiaomi_batteries(out, fam, sub)
    _emit_xiaomi_wifi(out, fam, sub)
    _emit_xiaomi_signal_and_comm(out, fam, sub)
    _emit_xiaomi_companions(out, fam, sub)
    return out
