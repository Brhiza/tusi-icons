package iconkit;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic 4x-supersampled compact status-bar icon renderer (10dp = 30px height).
 *
 * Pure JDK (zero java.awt / android.* dependencies), mirroring
 * {@code framework/theme_statusbar.py} 1:1 via analytical SDF rasterization and exact
 * 4x4 premultiplied-alpha box downsampling.
 */
public final class ThemeStatusBar {
    static final int SCALE = 4;
    static final int BAR_H = 30;

    private static final Set<String> SOFT_STYLES = Set.of("sugar", "kcute", "plush", "sticker");
    private static final Set<String> PIXEL_STYLES = Set.of("voxel", "clearvoxel", "dotmatrix", "win95", "mac84");
    private static final Set<String> BRAUN_STYLES = Set.of("braun");
    private static final Set<String> DECO_STYLES = Set.of("line", "origami", "sketch", "blackgold");

    private static final double INV_SQRT2 = 0.7071067811865476;

    @FunctionalInterface
    private interface CovFn {
        double eval(double px, double py);
    }

    @FunctionalInterface
    private interface SdfFn {
        double eval(double px, double py);
    }

    private ThemeStatusBar() {}

    public static String styleFamily(String style) {
        String s = style == null ? "" : style.trim().toLowerCase(Locale.ROOT);
        if (SOFT_STYLES.contains(s)) return "soft";
        if (PIXEL_STYLES.contains(s)) return "pixel";
        if (BRAUN_STYLES.contains(s)) return "braun";
        if (DECO_STYLES.contains(s)) return "deco";
        return "sleek";
    }

    private static String subStyle(String style) {
        return style == null || style.trim().isEmpty() ? "toast" : style.trim().toLowerCase(Locale.ROOT);
    }

    private static double clamp01(double v) {
        if (v <= 0.0) return 0.0;
        return v >= 1.0 ? 1.0 : v;
    }

    private static int[] parseHex(String hex, int[] fallback) {
        if (hex == null) return fallback;
        String s = hex.trim();
        if (s.startsWith("#")) s = s.substring(1);
        try {
            if (s.length() == 6) {
                return new int[]{
                        Integer.parseInt(s.substring(0, 2), 16),
                        Integer.parseInt(s.substring(2, 4), 16),
                        Integer.parseInt(s.substring(4, 6), 16),
                        255
                };
            }
            if (s.length() == 8) {
                return new int[]{
                        Integer.parseInt(s.substring(2, 4), 16),
                        Integer.parseInt(s.substring(4, 6), 16),
                        Integer.parseInt(s.substring(6, 8), 16),
                        Integer.parseInt(s.substring(0, 2), 16)
                };
            }
        } catch (NumberFormatException ignored) {
            return fallback;
        }
        return fallback;
    }

    private static double sdRoundBox(double px, double py, double x0, double y0, double x1, double y1, double r) {
        double cx = (x0 + x1) * 0.5;
        double cy = (y0 + y1) * 0.5;
        double hw = (x1 - x0) * 0.5 - r;
        double hh = (y1 - y0) * 0.5 - r;
        double dx = Math.abs(px - cx) - hw;
        double dy = Math.abs(py - cy) - hh;
        double ox = dx > 0.0 ? dx : 0.0;
        double oy = dy > 0.0 ? dy : 0.0;
        double inside = Math.min(Math.max(dx, dy), 0.0);
        return Math.hypot(ox, oy) + inside - r;
    }

    private static double sdChamferBox(double px, double py, double x0, double y0, double x1, double y1, double c) {
        double cx = (x0 + x1) * 0.5;
        double cy = (y0 + y1) * 0.5;
        double hw = (x1 - x0) * 0.5;
        double hh = (y1 - y0) * 0.5;
        double dx = Math.abs(px - cx) - hw;
        double dy = Math.abs(py - cy) - hh;
        double diag = (Math.abs(px - cx) + Math.abs(py - cy) - (hw + hh - c)) * INV_SQRT2;
        return Math.max(Math.max(dx, dy), diag);
    }

    private static double sdCircle(double px, double py, double cx, double cy, double r) {
        return Math.hypot(px - cx, py - cy) - r;
    }

    private static double sdSegment(double px, double py, double ax, double ay, double bx, double by) {
        double vx = bx - ax;
        double vy = by - ay;
        double wx = px - ax;
        double wy = py - ay;
        double ll = vx * vx + vy * vy;
        double t = ll <= 1e-12 ? 0.0 : clamp01((wx * vx + wy * vy) / ll);
        return Math.hypot(wx - vx * t, wy - vy * t);
    }

    private static double sdSegmentButt(double px, double py, double ax, double ay, double bx, double by, double halfW) {
        double vx = bx - ax;
        double vy = by - ay;
        double ln = Math.hypot(vx, vy);
        if (ln <= 1e-12) return Math.hypot(px - ax, py - ay) - halfW;
        double ux = vx / ln;
        double uy = vy / ln;
        double wx = px - ax;
        double wy = py - ay;
        double proj = wx * ux + wy * uy;
        double perp = Math.abs(wx * (-uy) + wy * ux);
        double dAlong = Math.max(-proj, proj - ln);
        return Math.max(perp - halfW, dAlong);
    }

    private static double sdRingArc(double px, double py, double cx, double cy, double r,
                                    double halfT, double halfAng, boolean butt) {
        double dx = px - cx;
        double dy = py - cy;
        double ang = Math.atan2(dx, -dy);
        if (Math.abs(ang) <= halfAng) {
            return Math.abs(Math.hypot(dx, dy) - r) - halfT;
        }
        if (butt) {
            double dRad = Math.abs(Math.hypot(dx, dy) - r) - halfT;
            double tx = cx + Math.sin(halfAng) * r;
            double ty = cy - Math.cos(halfAng) * r;
            double nx = Math.cos(halfAng);
            double ny = Math.sin(halfAng);
            double ex = Math.abs(dx) - (tx - cx);
            double ey = dy - (ty - cy);
            double dEnd = ex * nx + ey * ny;
            return Math.max(dRad, dEnd);
        }
        double tx = Math.sin(halfAng) * r;
        double ty = -Math.cos(halfAng) * r;
        return Math.hypot(Math.abs(dx) - tx, dy - ty) - halfT;
    }

    private static double sdPoly(double px, double py, double[][] pts) {
        int n = pts.length;
        double minD2 = 1e18;
        boolean inside = false;
        int j = n - 1;
        for (int i = 0; i < n; i++) {
            double xi = pts[i][0], yi = pts[i][1];
            double xj = pts[j][0], yj = pts[j][1];
            double vx = xi - xj, vy = yi - yj;
            double wx = px - xj, wy = py - yj;
            double ll = vx * vx + vy * vy;
            double t = ll <= 1e-12 ? 0.0 : clamp01((wx * vx + wy * vy) / ll);
            double dx = wx - vx * t, dy = wy - vy * t;
            double d2 = dx * dx + dy * dy;
            if (d2 < minD2) minD2 = d2;
            if (((yi > py) != (yj > py)) && (px < (xj - xi) * (py - yi) / (yj - yi) + xi)) {
                inside = !inside;
            }
            j = i;
        }
        double d = Math.sqrt(minD2);
        return inside ? -d : d;
    }

    private static double covAa(double d, double aaW) {
        return clamp01(0.5 - d / Math.max(1e-6, aaW * 2.0));
    }

    private static double[][] boltPoly(double cx, double cy, double sx, double sy) {
        return new double[][]{
                {cx + 1.8 * sx, cy - 8.4 * sy},
                {cx - 4.4 * sx, cy + 0.8 * sy},
                {cx - 0.3 * sx, cy + 0.8 * sy},
                {cx - 1.8 * sx, cy + 8.4 * sy},
                {cx + 4.4 * sx, cy - 0.9 * sy},
                {cx + 0.3 * sx, cy - 0.9 * sy}
        };
    }

    private static double sketchWobble(double x, double y, double phase) {
        return 0.22 * Math.sin(x * 0.42 + y * 0.31 + phase);
    }

    private static double minOf(double... vals) {
        double m = vals[0];
        for (int i = 1; i < vals.length; i++) {
            if (vals[i] < m) m = vals[i];
        }
        return m;
    }

    private static final class Canvas {
        final int w, h, sw, sh;
        final double[] r, g, b, a;

        Canvas(int w, int h) {
            this.w = w;
            this.h = h;
            this.sw = w * SCALE;
            this.sh = h * SCALE;
            int n = sw * sh;
            this.r = new double[n];
            this.g = new double[n];
            this.b = new double[n];
            this.a = new double[n];
        }

        void blendIdx(int idx, double sr, double sg, double sb, double sa) {
            if (sa <= 1e-5) return;
            double inv = 1.0 - sa;
            r[idx] = sr * sa + r[idx] * inv;
            g[idx] = sg * sa + g[idx] * inv;
            b[idx] = sb * sa + b[idx] * inv;
            a[idx] = sa + a[idx] * inv;
        }

        void eraseIdx(int idx, double erase) {
            if (erase <= 1e-5) return;
            double keep = 1.0 - erase;
            r[idx] *= keep;
            g[idx] *= keep;
            b[idx] *= keep;
            a[idx] *= keep;
        }

        void paintFn(CovFn fn, int[] col, boolean erase) {
            double sr = col[0] / 255.0;
            double sg = col[1] / 255.0;
            double sb = col[2] / 255.0;
            double baseA = col[3] / 255.0;
            double invS = 1.0 / SCALE;
            for (int sy = 0; sy < sh; sy++) {
                double py = (sy + 0.5) * invS;
                int row = sy * sw;
                for (int sx = 0; sx < sw; sx++) {
                    double px = (sx + 0.5) * invS;
                    double cov = fn.eval(px, py);
                    if (cov > 1e-5) {
                        double eff = clamp01(cov) * baseA;
                        if (erase) {
                            eraseIdx(row + sx, eff);
                        } else {
                            blendIdx(row + sx, sr, sg, sb, eff);
                        }
                    }
                }
            }
        }

        void paintPixelGrid(String[] grid, int oxPx, int oyPx, int cell, int[] col, int[] dimCol) {
            double sr = col[0] / 255.0, sg = col[1] / 255.0, sb = col[2] / 255.0, sa = col[3] / 255.0;
            double dr, dg, db, da;
            if (dimCol == null) {
                dr = sr; dg = sg; db = sb; da = sa * 0.34;
            } else {
                dr = dimCol[0] / 255.0; dg = dimCol[1] / 255.0; db = dimCol[2] / 255.0; da = dimCol[3] / 255.0;
            }
            for (int gy = 0; gy < grid.length; gy++) {
                String rowStr = grid[gy];
                for (int gx = 0; gx < rowStr.length(); gx++) {
                    char ch = rowStr.charAt(gx);
                    if (ch == '.') continue;
                    double cr, cg, cb, ca;
                    if (ch == '#') {
                        cr = sr; cg = sg; cb = sb; ca = sa;
                    } else if (ch == 'o') {
                        cr = dr; cg = dg; cb = db; ca = da;
                    } else {
                        continue;
                    }
                    int x0 = Math.max(0, (oxPx + gx * cell) * SCALE);
                    int y0 = Math.max(0, (oyPx + gy * cell) * SCALE);
                    int x1 = Math.min(sw, (oxPx + (gx + 1) * cell) * SCALE);
                    int y1 = Math.min(sh, (oyPx + (gy + 1) * cell) * SCALE);
                    for (int sy = y0; sy < y1; sy++) {
                        int row = sy * sw;
                        for (int sx = x0; sx < x1; sx++) {
                            blendIdx(row + sx, cr, cg, cb, ca);
                        }
                    }
                }
            }
        }

        byte[] toPng() {
            byte[] raw = new byte[h * (1 + w * 4)];
            double invN = 1.0 / (SCALE * SCALE);
            for (int y = 0; y < h; y++) {
                int outRow = y * (1 + w * 4) + 1;
                for (int x = 0; x < w; x++) {
                    double sr = 0.0, sg = 0.0, sb = 0.0, sa = 0.0;
                    for (int dy = 0; dy < SCALE; dy++) {
                        int hiRow = (y * SCALE + dy) * sw;
                        for (int dx = 0; dx < SCALE; dx++) {
                            int idx = hiRow + x * SCALE + dx;
                            sr += r[idx];
                            sg += g[idx];
                            sb += b[idx];
                            sa += a[idx];
                        }
                    }
                    double pa = sa * invN;
                    int off = outRow + x * 4;
                    if (pa > 1e-4) {
                        double rr = (sr * invN) / pa;
                        double gg = (sg * invN) / pa;
                        double bb = (sb * invN) / pa;
                        raw[off] = (byte) Math.min(255, Math.max(0, (int) Math.floor(rr * 255.0 + 0.5)));
                        raw[off + 1] = (byte) Math.min(255, Math.max(0, (int) Math.floor(gg * 255.0 + 0.5)));
                        raw[off + 2] = (byte) Math.min(255, Math.max(0, (int) Math.floor(bb * 255.0 + 0.5)));
                        raw[off + 3] = (byte) Math.min(255, Math.max(0, (int) Math.floor(pa * 255.0 + 0.5)));
                    }
                }
            }
            return ThemeFullPack.encodeRgbaPng(w, h, raw);
        }
    }

    private static String rowActive(String s, boolean active) {
        return active ? s : s.replace('#', 'o');
    }

    private static String[] pixelWifiGrid(int level, boolean doubleWifi, boolean unavailable) {
        String[] rows = new String[]{
                rowActive("...########...", level >= 3),
                rowActive(".##........##.", level >= 3),
                rowActive("#............#", level >= 3),
                rowActive("....######....", level >= 2),
                rowActive("..##......##..", level >= 2),
                "..............",
                rowActive(".....####.....", level >= 1),
                rowActive("....#....#....", level >= 1),
                rowActive("......##......", level >= 0 && !unavailable),
                rowActive("......##......", level >= 0 && !unavailable)
        };
        if (unavailable) {
            char[][] g = toCharGrid(rows);
            for (int gy = 5; gy < 10; gy++) {
                for (int gx = 9; gx < 14; gx++) g[gy][gx] = '.';
            }
            int[][] xs = new int[][]{{10, 6}, {12, 6}, {11, 7}, {10, 8}, {12, 8}};
            for (int[] p : xs) g[p[1]][p[0]] = '#';
            return fromCharGrid(g);
        }
        if (doubleWifi) {
            char[][] g = toCharGrid(rows);
            int[][] ts = new int[][]{{0, 8}, {0, 9}, {1, 9}, {13, 8}, {13, 9}, {12, 9}};
            for (int[] p : ts) g[p[1]][p[0]] = '#';
            return fromCharGrid(g);
        }
        return rows;
    }

    private static char[][] toCharGrid(String[] rows) {
        char[][] g = new char[rows.length][];
        for (int i = 0; i < rows.length; i++) g[i] = rows[i].toCharArray();
        return g;
    }

    private static String[] fromCharGrid(char[][] g) {
        String[] out = new String[g.length];
        for (int i = 0; i < g.length; i++) out[i] = new String(g[i]);
        return out;
    }

    private static String[] pixelSignalGrid(int level, int totalBars, boolean combine) {
        char[][] g = new char[10][12];
        for (int r = 0; r < 10; r++) {
            for (int c = 0; c < 12; c++) g[r][c] = '.';
        }
        if (totalBars == 5) {
            int[] hs = new int[]{2, 3, 5, 7, 8};
            for (int b = 0; b < 5; b++) {
                int c = 1 + b * 2;
                char ch = b < level ? '#' : 'o';
                for (int r = 9 - hs[b]; r < 9; r++) g[r][c] = ch;
            }
        } else {
            int[][] cols = new int[][]{{1, 2}, {4, 5}, {7, 8}, {10, 11}};
            int[] hs = new int[]{3, 5, 7, 8};
            for (int b = 0; b < 4; b++) {
                char ch = b < level ? '#' : 'o';
                for (int r = 9 - hs[b]; r < 9; r++) {
                    for (int c : cols[b]) g[r][c] = ch;
                }
            }
        }
        if (combine) {
            char ch = level > 0 ? '#' : 'o';
            for (int c : new int[]{1, 2, 4, 5, 7, 8}) g[9][c] = ch;
        }
        return fromCharGrid(g);
    }

    private static final Map<String, String[]> PX_GLYPHS = buildPxGlyphs();

    private static Map<String, String[]> buildPxGlyphs() {
        LinkedHashMap<String, String[]> m = new LinkedHashMap<>();
        m.put("wifi_in", new String[]{
                ".......", "...#...", "...#...", "...#...", "#..#..#",
                ".#.#.#.", "..###..", "...#...", "......."
        });
        m.put("wifi_out", new String[]{
                ".......", "...#...", "..###..", ".#.#.#.", "#..#..#",
                "...#...", "...#...", "...#...", "......."
        });
        m.put("wifi_inout", new String[]{
                "...........", "..#........", ".###....#..", "#.#.#...#..", "..#.....#..",
                "..#...#.#.#", "..#....###.", "........#..", "..........."
        });
        m.put("wifi_6", new String[]{
                "...........", "...#####...", "..#........", ".#.........", ".#.#####...",
                ".##....##..", ".#......#..", ".#......#..", "..#....#...", "...####....",
                "..........."
        });
        m.put("hotspot", new String[]{
                "...........", "..##...##..", ".#..###..#.", "#..#.#.#..#", ".#..###..#.",
                "..#..#..#..", ".....#.....", ".....#.....", ".....#.....", "....###....",
                "..........."
        });
        m.put("alarm", new String[]{
                ".##.....##.", "#..#####..#", "..#..#..#..", ".#...#...#.", ".#...#...#.",
                ".#...###.#.", ".#.......#.", ".#.......#.", "..#.....#..", "..#######..",
                ".#.......#."
        });
        m.put("bluetooth", new String[]{
                ".......", "...#...", "...##..", ".#.#.#.", "..###..", "...#...",
                "..###..", ".#.#.#.", "...##..", "...#...", "......."
        });
        m.put("bt_connected", new String[]{
                ".......", "...#...", "...##..", ".#.#.#.", "..###..", "#..#..#",
                "..###..", ".#.#.#.", "...##..", "...#...", "......."
        });
        m.put("silent", new String[]{
                ".#...#.....", "..#.###....", "..#.#..#...", "..##...#...", "..#.#..#...",
                ".#...#.#...", ".#...##.#..", ".######..#.", ".....#....#", "...........",
                "..........."
        });
        m.put("vibrate", new String[]{
                "...........", "...#####...", ".#.#...#.#.", "#..#...#..#", ".#.#...#.#.",
                "#..#...#..#", ".#.#...#.#.", "#..#...#..#", ".#.#...#.#.", "...#####...",
                "..........."
        });
        m.put("dnd", new String[]{
                "...........", "...#####...", "..#######..", ".#########.", ".#########.",
                ".##.....##.", ".#########.", ".#########.", "..#######..", "...#####...",
                "..........."
        });
        m.put("vpn", new String[]{
                "...........", "...........", "...........", "..###......", ".#...#.....",
                ".#...######", ".#...#.#.#.", "..###..#.#.", "...........", "...........",
                "..........."
        });
        m.put("airplane", new String[]{
                ".....#.....", "....###....", "....###....", "...#####...", ".#########.",
                "##..###..##", "....###....", "....###....", "...#####...", "..#..#..#..",
                "..........."
        });
        m.put("headset", new String[]{
                "...........", "...#####...", "..#.....#..", ".#.......#.", ".#.......#.",
                "##.......##", "##.......##", "##.......##", ".#.......#.", "...........",
                "..........."
        });
        m.put("headset_mic", new String[]{
                "...........", "...#####...", "..#.....#..", ".#.......#.", ".#.......#.",
                "##.......##", "##.......##", "##.......##", "........#..", "....#####..",
                "..........."
        });
        m.put("no_sim", new String[]{
                "#..####....", ".#.#...#...", "..#.....#..", "..##....#..", "..#.#...#..",
                "..#..#..#..", "..#...#.#..", "..#....##..", "..######.#.", "..........#",
                "..........."
        });
        m.put("sim_off", new String[]{
                "..#####.#..", ".#.....#...", ".#....#.#..", ".#...#..#..", ".#..#...#..",
                ".#.#....#..", ".##.....#..", ".#......#..", "..######...", "...........",
                "..........."
        });
        m.put("hd", new String[]{
                "...........", "...........", "...........", "#..#.####..", "#..#.#...#.",
                "####.#...#.", "#..#.#...#.", "#..#.####..", "...........", "...........",
                "..........."
        });
        m.put("volte", new String[]{
                "...........", "...........", "...........", "#...#.###..", "#...#.#..#.",
                ".#.#..#..#.", ".#.#..#..#.", "..#...###..", "...........", "...........",
                "..........."
        });
        return m;
    }

    public static int[] batterySize(String kind) {
        if ("percent_in_charge".equals(kind)) return new int[]{66, BAR_H};
        if ("percent_in".equals(kind)) return new int[]{56, BAR_H};
        if ("engine".equals(kind) || "flash".equals(kind)) return new int[]{46, BAR_H};
        return new int[]{42, BAR_H};
    }

    private static int[][] batteryColors(int level, boolean white, String kind, String style, String textPrimaryLight) {
        String sub = subStyle(style);
        boolean isPercentIn = "percent_in".equals(kind) || "percent_in_charge".equals(kind);
        boolean isSave = "save".equals(kind) || "save_charge".equals(kind);
        boolean isCharge = "charge".equals(kind) || "engine".equals(kind) || "flash".equals(kind)
                || "percent_in_charge".equals(kind) || "save_charge".equals(kind);
        if (white) {
            int[] stroke = new int[]{255, 255, 255, 255};
            int[] trough = new int[]{255, 255, 255, isPercentIn ? 38 : 58};
            int fillA = isPercentIn ? 145 : 255;
            if ("blackgold".equals(sub) && isCharge) {
                return new int[][]{stroke, trough, {242, 220, 159, fillA}, {242, 220, 159, 255}};
            }
            if ("braun".equals(sub) && isCharge) {
                return new int[][]{stroke, trough, {255, 255, 255, fillA}, {232, 106, 48, 255}};
            }
            return new int[][]{stroke, trough, {255, 255, 255, fillA}, {255, 255, 255, 255}};
        }
        int[] txt = parseHex(textPrimaryLight, new int[]{38, 30, 24, 255});
        int[] stroke;
        if ("blackgold".equals(sub)) {
            stroke = new int[]{28, 24, 20, 255};
        } else if ("braun".equals(sub)) {
            stroke = new int[]{38, 38, 36, 255};
        } else {
            stroke = new int[]{txt[0], txt[1], txt[2], 255};
        }
        int[] trough = new int[]{stroke[0], stroke[1], stroke[2], isPercentIn ? 22 : 32};
        int fillA = isPercentIn ? 125 : 255;
        int[] base;
        if (isSave) {
            base = new int[]{212, 138, 43};
        } else if ("flash".equals(kind)) {
            base = "braun".equals(sub) ? new int[]{201, 71, 18}
                    : ("blackgold".equals(sub) ? new int[]{224, 159, 62} : new int[]{217, 107, 39});
        } else if ("engine".equals(kind)) {
            base = "blackgold".equals(sub) ? new int[]{214, 180, 108} : new int[]{212, 138, 43};
        } else if (isCharge) {
            if ("braun".equals(sub)) base = new int[]{201, 71, 18};
            else if ("blackgold".equals(sub)) base = new int[]{214, 180, 108};
            else base = new int[]{52, 152, 92};
        } else if (level <= 3) {
            base = "braun".equals(sub) ? new int[]{201, 71, 18} : new int[]{201, 74, 56};
        } else {
            if ("blackgold".equals(sub)) base = new int[]{196, 160, 86};
            else if ("braun".equals(sub)) base = new int[]{46, 46, 44};
            else base = new int[]{txt[0], txt[1], txt[2]};
        }
        return new int[][]{stroke, trough, {base[0], base[1], base[2], fillA}, {base[0], base[1], base[2], 255}};
    }

    private static byte[] renderPixelBattery(int level, boolean white, String kind, String style, String textPrimaryLight) {
        int[] sz = batterySize(kind);
        int[][] cols = batteryColors(level, white, kind, style, textPrimaryLight);
        int[] stroke = cols[0], trough = cols[1], fill = cols[2], boltCol = cols[3];
        boolean isDouble = "engine".equals(kind) || "flash".equals(kind);
        boolean isChargeInside = "charge".equals(kind) || isDouble || "save_charge".equals(kind);
        boolean isPercentIn = "percent_in".equals(kind) || "percent_in_charge".equals(kind);
        boolean isLeftBolt = "percent_in_charge".equals(kind);
        double ratio = clamp01((level + 1) / 20.0);
        Canvas cv = new Canvas(sz[0], sz[1]);

        boolean isDotmatrix = "dotmatrix".equals(subStyle(style));
        int bodyX0, bodyX1, nubX0, nubX1;
        if (isLeftBolt) {
            bodyX0 = 12; bodyX1 = 60; nubX0 = 61; nubX1 = 63;
            String[] miniBolt = new String[]{"...##", "..##.", ".##..", "#####", "..##.", ".##..", "#...."};
            cv.paintPixelGrid(miniBolt, 1, 8, 2, boltCol, null);
        } else if ("percent_in".equals(kind)) {
            bodyX0 = 1; bodyX1 = 49; nubX0 = 50; nubX1 = 52;
        } else if (isDouble) {
            bodyX0 = 1; bodyX1 = 40; nubX0 = 41; nubX1 = 43;
        } else {
            bodyX0 = 1; bodyX1 = 36; nubX0 = 37; nubX1 = 39;
        }
        final int bx0 = bodyX0, bx1 = bodyX1, nx0 = nubX0, nx1 = nubX1;
        final double outerY0 = isPercentIn ? 2.0 : 6.0;
        final double outerY1 = isPercentIn ? 28.0 : 24.0;
        final double innerY0 = isPercentIn ? 4.0 : 8.0;
        final double innerY1 = isPercentIn ? 26.0 : 22.0;
        cv.paintFn((px, py) -> {
            boolean inOut = px >= bx0 && px <= bx1 && py >= outerY0 && py <= outerY1;
            if (inOut && isDotmatrix && (px < bx0 + 2.0 || px > bx1 - 2.0) && (py < outerY0 + 2.0 || py > outerY1 - 2.0)) {
                inOut = false;
            }
            boolean inHole = px >= bx0 + 2.0 && px <= bx1 - 2.0 && py >= innerY0 && py <= innerY1;
            if (inHole && isDotmatrix && !isPercentIn && (px < bx0 + 4.0 || px > bx1 - 4.0) && (py < innerY0 + 2.0 || py > innerY1 - 2.0)) {
                inHole = false;
            }
            boolean inNub = px >= nx0 && px <= nx1 && py >= 11.0 && py <= 19.0;
            return ((inOut && !inHole) || inNub) ? 1.0 : 0.0;
        }, stroke, false);
        cv.paintFn((px, py) -> {
            boolean inHole = px >= bx0 + 2.0 && px <= bx1 - 2.0 && py >= innerY0 && py <= innerY1;
            if (inHole && isDotmatrix && !isPercentIn && (px < bx0 + 4.0 || px > bx1 - 4.0) && (py < innerY0 + 2.0 || py > innerY1 - 2.0)) {
                inHole = false;
            }
            return inHole ? 1.0 : 0.0;
        }, trough, false);

        final double ix0 = bx0 + 4.0;
        final double ix1 = bx1 - 4.0;
        if (isPercentIn) {
            final double fillX1 = ix0 + Math.max(3.0, (ix1 - ix0) * ratio);
            cv.paintFn((px, py) -> (py >= 24.5 && py <= 26.0 && px >= ix0 && px <= fillX1) ? 1.0 : 0.0, fill, false);
        } else if (isChargeInside) {
            final double fillX1 = ix0 + Math.max(3.0, (ix1 - ix0) * ratio);
            cv.paintFn((px, py) -> {
                if (py < 9.0 || py > 21.0 || px < ix0 || px > fillX1) return 0.0;
                if (isDotmatrix && (px < bx0 + 4.0 || px > bx1 - 4.0) && (py < 10.0 || py > 20.0)) return 0.0;
                return 1.0;
            }, fill, false);
        } else {
            int segCount = Math.max(1, (int) ((ix1 - ix0) / 4.0));
            final int filledSegs = Math.max(1, (int) Math.ceil(ratio * segCount));
            cv.paintFn((px, py) -> {
                if (py < 9.0 || py > 21.0 || px < ix0 || px > ix1) return 0.0;
                if (isDotmatrix && (px < bx0 + 4.0 || px > bx1 - 4.0) && (py < 10.0 || py > 20.0)) return 0.0;
                double rel = px - ix0;
                int idx = (int) (rel / 4.0);
                boolean inBlk = (rel - idx * 4.0) < 3.0;
                return (inBlk && idx < filledSegs) ? 1.0 : 0.0;
            }, fill, false);
        }

        if (isChargeInside) {
            double bcx = (bx0 + bx1) * 0.5;
            double[][][] polys = isDouble
                    ? new double[][][]{boltPoly(bcx - 4.4, 15.0, 0.60, 0.64), boltPoly(bcx + 4.4, 15.0, 0.60, 0.64)}
                    : new double[][][]{boltPoly(bcx, 15.0, 0.74, 0.70)};
            cv.paintFn((px, py) -> {
                for (double[][] poly : polys) {
                    if (sdPoly(px, py, poly) <= 1.15) return 1.0;
                }
                return 0.0;
            }, new int[]{0, 0, 0, 255}, true);
            cv.paintFn((px, py) -> {
                double qx = Math.floor(px) + 0.5;
                double qy = Math.floor(py) + 0.5;
                for (double[][] poly : polys) {
                    if (sdPoly(qx, qy, poly) <= 0.15) return 1.0;
                }
                return 0.0;
            }, boltCol, false);
        }
        return cv.toPng();
    }

    private static double bodySdf(String fam, String sub, double px, double py,
                                  double x0, double y0, double x1, double y1, double r) {
        double d = "deco".equals(fam) ? sdChamferBox(px, py, x0, y0, x1, y1, r) : sdRoundBox(px, py, x0, y0, x1, y1, r);
        if ("sketch".equals(sub)) d += sketchWobble(px, py, 0.4);
        return d;
    }

    public static byte[] renderBattery(int level, boolean white, String kind, String style, String textPrimaryLight) {
        level = Math.max(0, Math.min(19, level));
        String fam = styleFamily(style);
        String sub = subStyle(style);
        if ("pixel".equals(fam)) {
            return renderPixelBattery(level, white, kind, style, textPrimaryLight);
        }
        int[] sz = batterySize(kind);
        int[][] cols = batteryColors(level, white, kind, style, textPrimaryLight);
        int[] stroke = cols[0], trough = cols[1], fill = cols[2], boltCol = cols[3];
        boolean isDouble = "engine".equals(kind) || "flash".equals(kind);
        boolean isChargeInside = "charge".equals(kind) || isDouble || "save_charge".equals(kind);
        boolean isPercentIn = "percent_in".equals(kind) || "percent_in_charge".equals(kind);
        boolean isLeftBolt = "percent_in_charge".equals(kind);
        double ratio = clamp01((level + 1) / 20.0);

        double baseBodyR, fillR, baseStrokeW, gap, nubW, nubH, nubR;
        if ("soft".equals(fam)) {
            baseBodyR = 8.0; fillR = 5.0; baseStrokeW = 1.65; gap = 1.05; nubW = 2.6; nubH = 6.0; nubR = 1.3;
        } else if ("braun".equals(fam)) {
            baseBodyR = 2.6; fillR = 1.0; baseStrokeW = 1.50; gap = 1.15; nubW = 2.5; nubH = 6.6; nubR = 0.6;
        } else if ("deco".equals(fam)) {
            baseBodyR = 3.6; fillR = 1.4; baseStrokeW = "line".equals(sub) ? 1.40 : 1.50; gap = 1.15; nubW = 2.4; nubH = 6.4; nubR = 0.6;
        } else {
            baseBodyR = 5.0; fillR = 2.4; baseStrokeW = 1.50; gap = 1.10; nubW = 2.5; nubH = 6.6; nubR = 1.25;
        }
        final double strokeW = isPercentIn ? 1.35 : baseStrokeW;
        final double bodyR = isPercentIn ? Math.min(baseBodyR, 4.5) : baseBodyR;
        double bx0, bx1, by0 = isPercentIn ? 2.5 : 6.0, by1 = isPercentIn ? 27.5 : 24.0, nubX0, nubX1;
        if (isLeftBolt) {
            bx0 = 12.0; bx1 = 59.5; nubX0 = 61.0; nubX1 = 61.0 + nubW;
        } else if ("percent_in".equals(kind)) {
            bx0 = 1.0; bx1 = 49.0; nubX0 = 50.5; nubX1 = 50.5 + nubW;
        } else if (isDouble) {
            bx0 = 1.5; bx1 = 40.5; nubX0 = 42.0; nubX1 = 42.0 + nubW;
        } else {
            bx0 = 1.5; bx1 = 36.5; nubX0 = 38.0; nubX1 = 38.0 + nubW;
        }
        double nubY0 = 15.0 - nubH * 0.5;
        double nubY1 = 15.0 + nubH * 0.5;

        Canvas cv = new Canvas(sz[0], sz[1]);
        cv.paintFn((px, py) -> {
            double dOut = bodySdf(fam, sub, px, py, bx0, by0, bx1, by1, bodyR);
            double dIn = bodySdf(fam, sub, px, py, bx0 + strokeW, by0 + strokeW, bx1 - strokeW, by1 - strokeW,
                    Math.max(0.0, bodyR - strokeW));
            double dRing = Math.max(dOut, -dIn);
            if ("line".equals(sub) && px > bx0 + 6.0 && px < bx0 + 11.5 && py > by1 - 3.5) {
                return 0.0;
            }
            return covAa(dRing, 0.25);
        }, stroke, false);

        if ("blackgold".equals(sub)) {
            int[] bevelCol = !white ? new int[]{214, 180, 108, 220} : new int[]{242, 220, 159, 175};
            cv.paintFn((px, py) -> {
                double d1 = sdChamferBox(px, py, bx0 + strokeW + 0.5, by0 + strokeW + 0.5,
                        bx1 - strokeW - 0.5, by1 - strokeW - 0.5, Math.max(0.5, bodyR - 1.8));
                double d2 = sdChamferBox(px, py, bx0 + strokeW + 1.25, by0 + strokeW + 1.25,
                        bx1 - strokeW - 1.25, by1 - strokeW - 1.25, Math.max(0.3, bodyR - 2.3));
                return covAa(Math.max(d1, -d2), 0.22);
            }, bevelCol, false);
        }

        int[] nubCol = ("braun".equals(sub) && !white) ? new int[]{201, 71, 18, 255}
                : (("braun".equals(sub) && white) ? new int[]{232, 106, 48, 255} : stroke);
        cv.paintFn((px, py) -> covAa(sdRoundBox(px, py, nubX0, nubY0, nubX1, nubY1, nubR), 0.25), nubCol, false);

        double tIns = "line".equals(sub) ? 0.55 : 0.2;
        double tx0 = bx0 + strokeW + tIns, ty0 = by0 + strokeW + tIns;
        double tx1 = bx1 - strokeW - tIns, ty1 = by1 - strokeW - tIns;
        cv.paintFn((px, py) -> covAa(bodySdf(fam, sub, px, py, tx0, ty0, tx1, ty1, Math.max(0.4, bodyR - strokeW)), 0.22),
                trough, false);

        double ix0 = bx0 + strokeW + gap, iy0 = by0 + strokeW + gap;
        double ix1 = bx1 - strokeW - gap, iy1 = by1 - strokeW - gap;
        double fillX1 = ix0 + Math.max(2.8, (ix1 - ix0) * ratio);
        if (isPercentIn) {
            double sy0 = 24.6, sy1 = 26.0;
            double effR = Math.min(0.65, (fillX1 - ix0) * 0.45);
            cv.paintFn((px, py) -> covAa(sdRoundBox(px, py, ix0, sy0, fillX1, sy1, effR), 0.22), fill, false);
        } else if ("braun".equals(fam) && !isChargeInside) {
            int segN = 5;
            double segGap = 1.25;
            double segW = ((ix1 - ix0) - (segN - 1) * segGap) / segN;
            int activeN = Math.max(1, (int) Math.ceil(ratio * segN));
            cv.paintFn((px, py) -> {
                double best = 1e9;
                for (int si = 0; si < activeN; si++) {
                    double sx0 = ix0 + si * (segW + segGap);
                    double d = sdRoundBox(px, py, sx0, iy0, sx0 + segW, iy1, fillR);
                    if (d < best) best = d;
                }
                return covAa(best, 0.22);
            }, fill, false);
        } else {
            double effR = Math.min(fillR, (fillX1 - ix0) * 0.48);
            cv.paintFn((px, py) -> covAa(bodySdf(fam, sub, px, py, ix0, iy0, fillX1, iy1, effR), 0.22), fill, false);
        }

        if (isLeftBolt) {
            double[][] miniPoly = boltPoly(6.0, 15.0, 0.74, 0.72);
            cv.paintFn((px, py) -> covAa(sdPoly(px, py, miniPoly), 0.22), boltCol, false);
        } else if (isChargeInside) {
            double bcx = (bx0 + bx1) * 0.5;
            double[][][] polys = isDouble
                    ? new double[][][]{boltPoly(bcx - 4.2, 15.0, 0.58, 0.64), boltPoly(bcx + 4.2, 15.0, 0.58, 0.64)}
                    : new double[][][]{boltPoly(bcx, 15.0, 0.72, 0.70)};
            cv.paintFn((px, py) -> {
                double best = 1e9;
                for (double[][] poly : polys) {
                    double d = sdPoly(px, py, poly) - 1.00;
                    if (d < best) best = d;
                }
                return covAa(best, 0.22);
            }, new int[]{0, 0, 0, 255}, true);
            cv.paintFn((px, py) -> {
                double best = 1e9;
                for (double[][] poly : polys) {
                    double d = sdPoly(px, py, poly);
                    if (d < best) best = d;
                }
                return covAa(best, 0.22);
            }, boltCol, false);
        }
        return cv.toPng();
    }

    private static int[] fgColor(boolean dark) {
        return dark ? new int[]{30, 30, 30, 255} : new int[]{255, 255, 255, 255};
    }

    private static int[] dimColor(boolean dark) {
        return dark ? new int[]{30, 30, 30, 78} : new int[]{255, 255, 255, 84};
    }

    public static byte[] renderWifi(int level, String style, boolean dark, boolean doubleWifi,
                             boolean unavailable, int w, int h) {
        level = Math.max(0, Math.min(4, level));
        String fam = styleFamily(style);
        String sub = subStyle(style);
        int[] fg = fgColor(dark);
        int[] dim = dimColor(dark);
        Canvas cv = new Canvas(w, h);
        if ("pixel".equals(fam)) {
            cv.paintPixelGrid(pixelWifiGrid(level, doubleWifi, unavailable),
                    Math.max(0, (w - 28) / 2), Math.max(0, (h - 20) / 2), 2, fg, dim);
            return cv.toPng();
        }
        double cx = w * 0.5;
        double cy = "soft".equals(fam) ? 24.0 : 23.6;
        double thick, dotR, halfAng;
        boolean butt;
        double[] radii;
        if ("soft".equals(fam)) {
            thick = 1.65; dotR = 2.85; halfAng = 0.72; butt = false; radii = new double[]{6.6, 12.2, 17.8};
        } else if ("braun".equals(fam)) {
            thick = 1.20; dotR = 2.25; halfAng = 0.78; butt = true; radii = new double[]{6.4, 11.8, 17.2};
        } else if ("deco".equals(fam)) {
            thick = "line".equals(sub) ? 1.00 : 1.28; dotR = 2.05; halfAng = 0.75;
            butt = "origami".equals(sub) || "blackgold".equals(sub);
            radii = new double[]{6.3, 11.8, 17.3};
        } else {
            thick = 1.32; dotR = 2.25; halfAng = 0.75; butt = false; radii = new double[]{6.4, 11.9, 17.4};
        }
        int activeArcs = Math.min(3, level);
        for (int idx = 0; idx < radii.length; idx++) {
            final double rArc = radii[idx];
            boolean active = (idx < activeArcs) && !unavailable;
            cv.paintFn((px, py) -> {
                double d;
                if ("origami".equals(sub)) {
                    if (cy - py < -0.5) return 0.0;
                    double dLeft = sdSegmentButt(px, py, cx, cy - rArc, cx - rArc * 0.76, cy - rArc * 0.34, thick * 0.96);
                    double dRight = sdSegmentButt(px, py, cx, cy - rArc, cx + rArc * 0.76, cy - rArc * 0.34, thick * 0.96);
                    d = Math.min(dLeft, dRight);
                } else {
                    d = sdRingArc(px, py, cx, cy, rArc, thick, halfAng, butt);
                }
                if ("sketch".equals(sub)) d += sketchWobble(px, py, rArc);
                if ("line".equals(sub)) {
                    double ang = Math.atan2(px - cx, -(py - cy));
                    if (ang > 0.08 && ang < 0.24 && rArc > 10.0) return 0.0;
                }
                return covAa(d, 0.25);
            }, active ? fg : dim, false);
        }
        if (!unavailable) {
            if ("braun".equals(fam)) {
                cv.paintFn((px, py) -> covAa(sdRoundBox(px, py, cx - dotR, cy - dotR, cx + dotR, cy + dotR, 0.6), 0.22), fg, false);
            } else if ("deco".equals(fam) && "origami".equals(sub)) {
                cv.paintFn((px, py) -> covAa(sdChamferBox(px, py, cx - dotR, cy - dotR, cx + dotR, cy + dotR, 2.0), 0.22), fg, false);
            } else if ("deco".equals(fam) && "blackgold".equals(sub)) {
                cv.paintFn((px, py) -> covAa(Math.max(
                        sdChamferBox(px, py, cx - dotR - 0.3, cy - dotR - 0.3, cx + dotR + 0.3, cy + dotR + 0.3, 1.5),
                        -sdChamferBox(px, py, cx - dotR + 1.15, cy - dotR + 1.15, cx + dotR - 1.15, cy + dotR - 1.15, 0.5)
                ), 0.22), fg, false);
            } else {
                cv.paintFn((px, py) -> covAa(sdCircle(px, py, cx, cy, dotR), 0.22), fg, false);
            }
        }
        if (unavailable) {
            double xCx = cx + 11.0, xCy = 20.5, xR = 4.0;
            cv.paintFn((px, py) -> covAa(Math.min(
                    sdSegment(px, py, xCx - xR, xCy - xR, xCx + xR, xCy + xR) - 2.3,
                    sdSegment(px, py, xCx - xR, xCy + xR, xCx + xR, xCy - xR) - 2.3
            ), 0.22), new int[]{0, 0, 0, 255}, true);
            cv.paintFn((px, py) -> covAa(Math.min(
                    sdSegment(px, py, xCx - xR, xCy - xR, xCx + xR, xCy + xR) - 1.15,
                    sdSegment(px, py, xCx - xR, xCy + xR, xCx + xR, xCy - xR) - 1.15
            ), 0.22), fg, false);
        } else if (doubleWifi) {
            cv.paintFn((px, py) -> covAa(Math.min(
                    sdRoundBox(px, py, 2.5, 19.5, 5.2, 25.0, 1.1),
                    sdRoundBox(px, py, w - 5.2, 19.5, w - 2.5, 25.0, 1.1)
            ), 0.22), fg, false);
        }
        return cv.toPng();
    }

    public static byte[] renderSignal(int level, String style, boolean dark, int totalBars, boolean combine, int w, int h) {
        totalBars = totalBars == 5 ? 5 : 4;
        level = Math.max(0, Math.min(totalBars, level));
        String fam = styleFamily(style);
        String sub = subStyle(style);
        int[] fg = fgColor(dark);
        int[] dim = dimColor(dark);
        Canvas cv = new Canvas(w, h);
        if ("pixel".equals(fam)) {
            cv.paintPixelGrid(pixelSignalGrid(level, totalBars, combine),
                    Math.max(0, (w - 36) / 2), Math.max(0, (h - 30) / 2), 3, fg, dim);
            return cv.toPng();
        }
        double barW, gap;
        double[] heights;
        if (totalBars == 5) {
            barW = 3.8; gap = 2.4; heights = new double[]{6.0, 10.0, 14.0, 18.0, 22.0};
        } else if ("soft".equals(fam)) {
            barW = 5.4; gap = 2.8; heights = new double[]{8.0, 12.6, 17.4, 22.2};
        } else if ("braun".equals(fam)) {
            barW = 4.8; gap = 3.0; heights = new double[]{6.2, 11.5, 16.8, 22.2};
        } else {
            barW = 4.6; gap = 3.1; heights = new double[]{7.0, 12.0, 17.0, 22.0};
        }
        double totalW = totalBars * barW + (totalBars - 1) * gap;
        double xStart = (w - totalW) * 0.5;
        double yBot = combine ? 22.8 : 26.0;
        for (int idx = 0; idx < heights.length; idx++) {
            double bh = combine ? heights[idx] * 0.80 : heights[idx];
            final double x0 = xStart + idx * (barW + gap);
            final double x1 = x0 + barW;
            final double y0 = yBot - bh;
            final int fi = idx;
            cv.paintFn((px, py) -> {
                double d;
                if ("soft".equals(fam)) {
                    d = sdRoundBox(px, py, x0, y0, x1, yBot, barW * 0.48);
                } else if ("braun".equals(fam)) {
                    d = sdRoundBox(px, py, x0, y0, x1, yBot - 1.4, 0.45);
                } else if ("deco".equals(fam) && "origami".equals(sub)) {
                    d = sdChamferBox(px, py, x0, y0, x1, yBot, 2.0);
                } else if ("deco".equals(fam) && "blackgold".equals(sub)) {
                    double dMain = sdChamferBox(px, py, x0, y0, x1, yBot - 2.6, 1.35);
                    double dBase = sdRoundBox(px, py, x0, yBot - 1.35, x1, yBot, 0.35);
                    d = Math.min(dMain, dBase);
                } else if ("deco".equals(fam) && "line".equals(sub)) {
                    d = Math.max(sdRoundBox(px, py, x0, y0, x1, yBot, 1.8),
                            -sdRoundBox(px, py, x0 + 1.25, y0 + 1.25, x1 - 1.25, yBot - 1.25, 0.7));
                } else {
                    d = sdRoundBox(px, py, x0, y0, x1, yBot, barW * 0.42);
                }
                if ("sketch".equals(sub)) d += sketchWobble(px, py, fi * 1.1);
                return covAa(d, 0.22);
            }, idx < level ? fg : dim, false);
        }
        if ("braun".equals(fam) && !combine) {
            cv.paintFn((px, py) -> covAa(sdRoundBox(px, py, xStart, yBot - 0.1, xStart + totalW, yBot + 0.9, 0.35), 0.22),
                    level > 0 ? fg : dim, false);
        }
        if (combine) {
            cv.paintFn((px, py) -> covAa(sdRoundBox(px, py, xStart, 25.0, xStart + totalW, 27.2, 1.0), 0.22),
                    level > 0 ? fg : dim, false);
        }
        return cv.toPng();
    }

    static byte[] renderWifiActivity(String mode, String style, boolean dark, int w, int h) {
        String fam = styleFamily(style);
        int[] fg = fgColor(dark);
        Canvas cv = new Canvas(w, h);
        String key = "wifi_" + mode;
        if ("pixel".equals(fam) && PX_GLYPHS.containsKey(key)) {
            String[] g = PX_GLYPHS.get(key);
            int gw = g[0].length() * 2;
            int gh = g.length * 2;
            cv.paintPixelGrid(g, Math.max(0, (w - gw) / 2), Math.max(0, (h - gh) / 2), 2, fg, null);
            return cv.toPng();
        }
        double sw = "soft".equals(fam) ? 1.45 : 1.15;
        if ("in".equals(mode)) {
            paintArrow(cv, w * 0.5, 15.0, 6.2, sw, false, fg);
        } else if ("out".equals(mode)) {
            paintArrow(cv, w * 0.5, 15.0, 6.2, sw, true, fg);
        } else {
            paintArrow(cv, w * 0.5 - 4.5, 15.0, 5.6, sw, true, fg);
            paintArrow(cv, w * 0.5 + 4.5, 15.0, 5.6, sw, false, fg);
        }
        return cv.toPng();
    }

    private static void paintArrow(Canvas cv, double cx, double cy, double halfLen, double sw, boolean up, int[] fg) {
        double tipY = up ? cy - halfLen : cy + halfLen;
        double wingY = up ? tipY + 3.6 : tipY - 3.6;
        cv.paintFn((px, py) -> covAa(minOf(
                sdSegment(px, py, cx, cy - halfLen, cx, cy + halfLen) - sw,
                sdSegment(px, py, cx - 3.6, wingY, cx, tipY) - sw,
                sdSegment(px, py, cx + 3.6, wingY, cx, tipY) - sw
        ), 0.22), fg, false);
    }

    private static double strokeW(String fam, String sub) {
        if ("soft".equals(fam)) return 1.25;
        if ("braun".equals(fam)) return 1.00;
        if ("deco".equals(fam)) return "line".equals(sub) ? 0.85 : 1.02;
        return 1.02;
    }

    private static void drawGlyph(Canvas cv, String sub, SdfFn fn, int[] fg) {
        if ("sketch".equals(sub)) {
            cv.paintFn((px, py) -> covAa(fn.eval(px, py) + sketchWobble(px, py, 0.7), 0.22), fg, false);
        } else {
            cv.paintFn((px, py) -> covAa(fn.eval(px, py), 0.22), fg, false);
        }
    }

    public static byte[] renderCompanion(String kind, String style, boolean dark, int w, int h) {
        String fam = styleFamily(style);
        String sub = subStyle(style);
        int[] fg = fgColor(dark);
        Canvas cv = new Canvas(w, h);
        if ("pixel".equals(fam) && PX_GLYPHS.containsKey(kind)) {
            String[] g = PX_GLYPHS.get(kind);
            int gw = g[0].length() * 2;
            int gh = g.length * 2;
            cv.paintPixelGrid(g, Math.max(0, (w - gw) / 2), Math.max(0, (h - gh) / 2), 2, fg, null);
            return cv.toPng();
        }
        double cx = w * 0.5, cy = h * 0.5;
        double sw = strokeW(fam, sub);
        switch (kind) {
            case "alarm":
                drawGlyph(cv, sub, (px, py) -> {
                    double ring = ("origami".equals(sub) || "blackgold".equals(sub))
                            ? Math.abs(sdChamferBox(px, py, cx - 7.6, cy - 6.6, cx + 7.6, cy + 8.6, 4.2)) - sw
                            : Math.abs(sdCircle(px, py, cx, cy + 1.0, 7.6)) - sw;
                    if ("line".equals(sub) && px > cx + 2.5 && py < cy - 3.5) ring = 1e9;
                    return minOf(
                            ring,
                            sdSegment(px, py, cx, cy + 1.0, cx, cy - 3.6) - sw * 0.9,
                            sdSegment(px, py, cx, cy + 1.0, cx + 3.2, cy + 2.6) - sw * 0.9,
                            sdSegment(px, py, cx - 7.8, cy - 5.2, cx - 4.4, cy - 7.8) - sw,
                            sdSegment(px, py, cx + 7.8, cy - 5.2, cx + 4.4, cy - 7.8) - sw,
                            sdSegment(px, py, cx - 5.6, cy + 7.5, cx - 7.2, cy + 9.2) - sw * 0.85,
                            sdSegment(px, py, cx + 5.6, cy + 7.5, cx + 7.2, cy + 9.2) - sw * 0.85
                    );
                }, fg);
                break;
            case "bluetooth":
            case "bt_connected": {
                double bw = w <= 18 ? 4.6 : 5.2;
                drawGlyph(cv, sub, (px, py) -> minOf(
                        sdSegment(px, py, cx - 0.5, cy - 9.0, cx - 0.5, cy + 9.0) - sw * 0.92,
                        sdSegment(px, py, cx - 0.5, cy - 9.0, cx + bw, cy - 4.2) - sw * 0.92,
                        sdSegment(px, py, cx + bw, cy - 4.2, cx - bw + 0.5, cy + 4.4) - sw * 0.92,
                        sdSegment(px, py, cx - 0.5, cy + 9.0, cx + bw, cy + 4.2) - sw * 0.92,
                        sdSegment(px, py, cx + bw, cy + 4.2, cx - bw + 0.5, cy - 4.4) - sw * 0.92
                ), fg);
                if ("bt_connected".equals(kind)) {
                    double dotDx = w <= 18 ? 6.9 : 8.5;
                    drawGlyph(cv, sub, (px, py) -> Math.min(
                            sdCircle(px, py, cx - dotDx, cy, 1.55),
                            sdCircle(px, py, cx + dotDx, cy, 1.55)
                    ), fg);
                }
                break;
            }
            case "silent": {
                double[][] bell = new double[][]{
                        {cx, cy - 8.0}, {cx + 5.2, cy - 3.5}, {cx + 6.4, cy + 4.4}, {cx + 8.0, cy + 5.8},
                        {cx - 8.0, cy + 5.8}, {cx - 6.4, cy + 4.4}, {cx - 5.2, cy - 3.5}
                };
                drawGlyph(cv, sub, (px, py) -> Math.min(
                        "origami".equals(sub) ? sdPoly(px, py, bell) : Math.abs(sdPoly(px, py, bell)) - sw,
                        sdCircle(px, py, cx, cy + 7.4, 2.0)
                ), fg);
                cv.paintFn((px, py) -> covAa(sdSegment(px, py, cx - 8.6, cy - 8.0, cx + 8.6, cy + 8.0) - (sw + 1.15), 0.22),
                        new int[]{0, 0, 0, 255}, true);
                drawGlyph(cv, sub, (px, py) -> sdSegment(px, py, cx - 8.2, cy - 7.6, cx + 8.2, cy + 7.6) - sw, fg);
                break;
            }
            case "vibrate":
                drawGlyph(cv, sub, (px, py) -> minOf(
                        Math.max(sdRoundBox(px, py, cx - 4.5, cy - 7.8, cx + 4.5, cy + 7.8, 1.6),
                                -sdRoundBox(px, py, cx - 2.6, cy - 5.9, cx + 2.6, cy + 5.9, 0.7)),
                        sdSegment(px, py, cx - 7.6, cy - 4.0, cx - 9.0, cy - 1.3) - sw * 0.85,
                        sdSegment(px, py, cx - 9.0, cy - 1.3, cx - 7.6, cy + 1.3) - sw * 0.85,
                        sdSegment(px, py, cx - 7.6, cy + 1.3, cx - 9.0, cy + 4.0) - sw * 0.85,
                        sdSegment(px, py, cx + 7.6, cy - 4.0, cx + 9.0, cy - 1.3) - sw * 0.85,
                        sdSegment(px, py, cx + 9.0, cy - 1.3, cx + 7.6, cy + 1.3) - sw * 0.85,
                        sdSegment(px, py, cx + 7.6, cy + 1.3, cx + 9.0, cy + 4.0) - sw * 0.85
                ), fg);
                break;
            case "dnd":
                if ("origami".equals(sub) || "blackgold".equals(sub)) {
                    drawGlyph(cv, sub, (px, py) -> sdChamferBox(px, py, cx - 8.4, cy - 8.4, cx + 8.4, cy + 8.4, 4.8), fg);
                    cv.paintFn((px, py) -> covAa(sdRoundBox(px, py, cx - 5.1, cy - 1.75, cx + 5.1, cy + 1.75, 1.4), 0.22),
                            new int[]{0, 0, 0, 255}, true);
                } else if ("line".equals(sub)) {
                    drawGlyph(cv, sub, (px, py) -> {
                        double ring = Math.abs(sdCircle(px, py, cx, cy, 7.9)) - sw;
                        if (px > cx + 2.8 && px < cx + 6.4 && py < cy - 3.6) ring = 1e9;
                        return Math.min(ring, sdRoundBox(px, py, cx - 4.4, cy - 0.9, cx + 4.4, cy + 0.9, 0.7));
                    }, fg);
                } else {
                    drawGlyph(cv, sub, (px, py) -> sdCircle(px, py, cx, cy, 8.6), fg);
                    cv.paintFn((px, py) -> covAa(sdRoundBox(px, py, cx - 5.1, cy - 1.75, cx + 5.1, cy + 1.75, 1.4), 0.22),
                            new int[]{0, 0, 0, 255}, true);
                }
                break;
            case "vpn":
                drawGlyph(cv, sub, (px, py) -> {
                    double bow;
                    if ("origami".equals(sub) || "blackgold".equals(sub)) {
                        bow = Math.abs(sdChamferBox(px, py, cx - 9.6, cy - 4.4, cx - 0.8, cy + 4.4, 2.8)) - sw;
                    } else if ("line".equals(sub) && px < cx - 3.2 && py > cy + 2.6) {
                        bow = 1e9;
                    } else {
                        bow = Math.abs(sdCircle(px, py, cx - 5.2, cy, 4.4)) - sw;
                    }
                    return minOf(
                            bow,
                            sdSegment(px, py, cx - 0.8, cy, cx + 9.4, cy) - sw,
                            sdSegment(px, py, cx + 6.4, cy, cx + 6.4, cy + 3.8) - sw,
                            sdSegment(px, py, cx + 9.0, cy, cx + 9.0, cy + 3.2) - sw
                    );
                }, fg);
                break;
            case "hotspot":
                drawGlyph(cv, sub, (px, py) -> minOf(
                        sdCircle(px, py, cx, cy - 1.0, 2.2),
                        sdRingArc(px, py, cx, cy - 1.0, 5.4, sw * 0.88, 1.15, false),
                        sdRingArc(px, py, cx, cy - 1.0, 8.8, sw * 0.88, 1.20, false),
                        sdSegment(px, py, cx, cy + 1.6, cx, cy + 8.6) - sw * 0.9
                ), fg);
                break;
            case "airplane": {
                double[][] plane = new double[][]{
                        {cx, cy - 9.2}, {cx + 2.0, cy - 6.8}, {cx + 2.0, cy - 2.0}, {cx + 9.2, cy + 2.4},
                        {cx + 9.2, cy + 4.4}, {cx + 2.0, cy + 2.0}, {cx + 2.0, cy + 6.2}, {cx + 4.6, cy + 8.0},
                        {cx + 4.6, cy + 9.4}, {cx, cy + 8.2}, {cx - 4.6, cy + 9.4}, {cx - 4.6, cy + 8.0},
                        {cx - 2.0, cy + 6.2}, {cx - 2.0, cy + 2.0}, {cx - 9.2, cy + 4.4}, {cx - 9.2, cy + 2.4},
                        {cx - 2.0, cy - 2.0}, {cx - 2.0, cy - 6.8}
                };
                drawGlyph(cv, sub, (px, py) -> sdPoly(px, py, plane), fg);
                break;
            }
            case "headset":
            case "headset_mic":
                drawGlyph(cv, sub, (px, py) -> minOf(
                        sdRingArc(px, py, cx, cy - 0.5, 7.6, sw, 1.57, false),
                        sdRoundBox(px, py, cx - 9.2, cy - 0.5, cx - 5.2, cy + 6.2, 1.8),
                        sdRoundBox(px, py, cx + 5.2, cy - 0.5, cx + 9.2, cy + 6.2, 1.8)
                ), fg);
                if ("headset_mic".equals(kind)) {
                    drawGlyph(cv, sub, (px, py) -> minOf(
                            sdSegment(px, py, cx + 7.2, cy + 5.8, cx + 4.0, cy + 9.0) - sw * 0.78,
                            sdSegment(px, py, cx + 4.0, cy + 9.0, cx - 0.5, cy + 9.0) - sw * 0.78,
                            sdCircle(px, py, cx - 1.2, cy + 9.0, 1.55)
                    ), fg);
                }
                break;
            case "no_sim":
            case "sim_off": {
                double[][] sim = new double[][]{
                        {cx - 5.5, cy - 8.5}, {cx + 1.8, cy - 8.5}, {cx + 6.5, cy - 3.8},
                        {cx + 6.5, cy + 8.5}, {cx - 5.5, cy + 8.5}
                };
                drawGlyph(cv, sub, (px, py) -> Math.abs(sdPoly(px, py, sim)) - sw * 0.92, fg);
                cv.paintFn((px, py) -> covAa(sdSegment(px, py, cx - 8.0, cy - 6.5, cx + 8.0, cy + 6.5) - (sw + 1.1), 0.22),
                        new int[]{0, 0, 0, 255}, true);
                drawGlyph(cv, sub, (px, py) -> sdSegment(px, py, cx - 7.6, cy - 6.2, cx + 7.6, cy + 6.2) - sw * 0.95, fg);
                break;
            }
            case "wifi_6":
                drawGlyph(cv, sub, (px, py) -> minOf(
                        Math.abs(sdCircle(px, py, cx, cy + 2.8, 5.2)) - sw,
                        sdSegment(px, py, cx - 5.1, cy + 2.0, cx - 3.2, cy - 6.0) - sw,
                        sdSegment(px, py, cx - 3.2, cy - 6.0, cx + 4.2, cy - 6.5) - sw
                ), fg);
                break;
            case "hd":
                drawGlyph(cv, sub, (px, py) -> minOf(
                        sdSegment(px, py, cx - 7.5, cy - 5.0, cx - 7.5, cy + 5.0) - sw * 0.85,
                        sdSegment(px, py, cx - 2.0, cy - 5.0, cx - 2.0, cy + 5.0) - sw * 0.85,
                        sdSegment(px, py, cx - 7.5, cy, cx - 2.0, cy) - sw * 0.85,
                        sdSegment(px, py, cx + 1.6, cy - 5.0, cx + 1.6, cy + 5.0) - sw * 0.85,
                        sdSegment(px, py, cx + 1.6, cy - 5.0, cx + 4.0, cy - 5.0) - sw * 0.85,
                        sdSegment(px, py, cx + 1.6, cy + 5.0, cx + 4.0, cy + 5.0) - sw * 0.85,
                        px >= cx + 4.0 ? Math.abs(Math.hypot(px - (cx + 4.0), py - cy) - 5.0) - sw * 0.85 : 1e9
                ), fg);
                break;
            case "volte":
                drawGlyph(cv, sub, (px, py) -> minOf(
                        sdSegment(px, py, cx - 8.2, cy - 4.5, cx - 4.8, cy + 4.5) - sw * 0.82,
                        sdSegment(px, py, cx - 1.4, cy - 4.5, cx - 4.8, cy + 4.5) - sw * 0.82,
                        Math.abs(sdRoundBox(px, py, cx + 1.0, cy - 4.2, cx + 8.6, cy + 4.2, 3.6)) - sw * 0.78
                ), fg);
                break;
            default:
                drawGlyph(cv, sub, (px, py) -> sdCircle(px, py, cx, cy, 6.0), fg);
                break;
        }
        return cv.toPng();
    }

    private static byte[] renderSimBadge(String digit, String glyph, String style, int w, int h) {
        String fam = styleFamily(style);
        String sub = subStyle(style);
        int[] fg = fgColor(false);
        Canvas cv = new Canvas(w, h);
        double cx = 14.0, cy = 15.0;
        double sw = strokeW(fam, sub);
        if ("no_sim".equals(glyph)) {
            if ("pixel".equals(fam)) {
                cv.paintPixelGrid(PX_GLYPHS.get("no_sim"), 2, 4, 2, fg, null);
            } else {
                double[][] sim = new double[][]{{cx - 5.2, cy - 8.0}, {cx + 1.6, cy - 8.0}, {cx + 6.0, cy - 3.6}, {cx + 6.0, cy + 8.0}, {cx - 5.2, cy + 8.0}};
                cv.paintFn((px, py) -> covAa(Math.abs(sdPoly(px, py, sim)) - sw * 0.88, 0.22), fg, false);
                cv.paintFn((px, py) -> covAa(sdSegment(px, py, cx - 7.0, cy - 6.0, cx + 7.0, cy + 6.0) - (sw + 1.0), 0.22),
                        new int[]{0, 0, 0, 255}, true);
                cv.paintFn((px, py) -> covAa(sdSegment(px, py, cx - 6.6, cy - 5.7, cx + 6.6, cy + 5.7) - sw * 0.9, 0.22), fg, false);
            }
        } else if ("sim_off".equals(glyph)) {
            if ("pixel".equals(fam)) {
                cv.paintPixelGrid(PX_GLYPHS.get("sim_off"), 2, 4, 2, fg, null);
            } else {
                double[][] sim = new double[][]{{cx - 5.2, cy - 8.0}, {cx + 1.6, cy - 8.0}, {cx + 6.0, cy - 3.6}, {cx + 6.0, cy + 8.0}, {cx - 5.2, cy + 8.0}};
                cv.paintFn((px, py) -> covAa(Math.abs(sdPoly(px, py, sim)) - sw * 0.88, 0.22), fg, false);
                cv.paintFn((px, py) -> covAa(Math.min(
                        sdSegment(px, py, cx - 2.6, cy - 2.6, cx + 2.8, cy + 2.8) - sw * 0.82,
                        sdSegment(px, py, cx - 2.6, cy + 2.8, cx + 2.8, cy - 2.6) - sw * 0.82
                ), 0.22), fg, false);
            }
        } else {
            if ("pixel".equals(fam)) {
                cv.paintPixelGrid(PX_GLYPHS.get("airplane"), 2, 4, 2, fg, null);
            } else {
                double[][] plane = new double[][]{
                        {cx, cy - 8.2}, {cx + 1.8, cy - 6.0}, {cx + 1.8, cy - 1.8}, {cx + 8.2, cy + 2.0},
                        {cx + 8.2, cy + 3.8}, {cx + 1.8, cy + 1.8}, {cx + 1.8, cy + 5.5}, {cx + 4.0, cy + 7.2},
                        {cx + 4.0, cy + 8.4}, {cx, cy + 7.3}, {cx - 4.0, cy + 8.4}, {cx - 4.0, cy + 7.2},
                        {cx - 1.8, cy + 5.5}, {cx - 1.8, cy + 1.8}, {cx - 8.2, cy + 3.8}, {cx - 8.2, cy + 2.0},
                        {cx - 1.8, cy - 1.8}, {cx - 1.8, cy - 6.0}
                };
                cv.paintFn((px, py) -> covAa(sdPoly(px, py, plane), 0.22), fg, false);
            }
        }
        double dx = 29.0, dy = 20.0;
        if ("1".equals(digit)) {
            cv.paintFn((px, py) -> covAa(Math.min(
                    sdSegment(px, py, dx, dy - 4.2, dx, dy + 4.2) - 1.05,
                    sdSegment(px, py, dx - 2.2, dy - 2.2, dx, dy - 4.2) - 0.95
            ), 0.22), fg, false);
        } else if ("2".equals(digit)) {
            cv.paintFn((px, py) -> covAa(minOf(
                    sdSegment(px, py, dx - 2.5, dy - 3.6, dx + 2.2, dy - 3.6) - 0.95,
                    sdSegment(px, py, dx + 2.2, dy - 3.6, dx + 2.2, dy - 0.2) - 0.95,
                    sdSegment(px, py, dx + 2.2, dy - 0.2, dx - 2.5, dy + 4.0) - 0.95,
                    sdSegment(px, py, dx - 2.5, dy + 4.0, dx + 2.5, dy + 4.0) - 0.95
            ), 0.22), fg, false);
        }
        return cv.toPng();
    }

    static LinkedHashMap<String, byte[]> renderVivoStatusBarIcons(ThemeArchive.FullThemeMeta m) {
        String style = m.style != null ? m.style : "toast";
        String tpl = m.textPrimaryLight != null ? m.textPrimaryLight : "#FF261E18";
        LinkedHashMap<String, byte[]> out = new LinkedHashMap<>();

        String[][] kinds = new String[][]{
                {"vivo_battery_20_", "normal"},
                {"vivo_battery_charge_20_", "charge"},
                {"vivo_battery_engine_charge_20_", "engine"},
                {"vivo_battery_flash_charge_20_", "flash"},
                {"vivo_battery_percent_in_20_", "percent_in"},
                {"vivo_battery_percent_in_charge_20_", "percent_in_charge"},
                {"vivo_save_mode_battery_20_", "save"},
                {"vivo_save_mode_battery_charge_20_", "save_charge"}
        };
        for (int lvl = 0; lvl < 20; lvl++) {
            String tag = lvl < 10 ? "0" + lvl : Integer.toString(lvl);
            for (String[] kd : kinds) {
                out.put(kd[0] + tag + "_color.png", renderBattery(lvl, false, kd[1], style, tpl));
                out.put(kd[0] + tag + "_white.png", renderBattery(lvl, true, kd[1], style, tpl));
            }
        }

        for (int lvl = 0; lvl < 4; lvl++) {
            out.put("vivo_wifi_signal_" + lvl + ".png", renderWifi(lvl, style, false, false, false, 42, BAR_H));
            out.put("vivo_double_wifi_signal_" + lvl + ".png", renderWifi(lvl, style, false, true, false, 42, BAR_H));
        }
        out.put("vivo_wifi_unavailable.png", renderWifi(2, style, false, false, true, 42, BAR_H));
        out.put("vivo_wifi_activity_in.png", renderWifiActivity("in", style, false, 24, BAR_H));
        out.put("vivo_wifi_activity_out.png", renderWifiActivity("out", style, false, 24, BAR_H));
        out.put("vivo_wifi_activity_inout.png", renderWifiActivity("inout", style, false, 24, BAR_H));
        out.put("vivo_wifi_6_white.png", renderCompanion("wifi_6", style, false, 30, BAR_H));
        out.put("vivo_wifi_hotspot_white.png", renderCompanion("hotspot", style, false, 30, BAR_H));

        for (int lvl = 0; lvl < 5; lvl++) {
            out.put("vivo_signal_strength_" + lvl + ".png", renderSignal(lvl, style, false, 4, false, 36, BAR_H));
            out.put("vivo_signal_strength_" + lvl + "_combine.png", renderSignal(lvl, style, false, 4, true, 36, BAR_H));
        }
        out.put("vivo_signal_no_sim.png", renderSimBadge("", "no_sim", style, 36, BAR_H));
        out.put("vivo_signal_no_sim1.png", renderSimBadge("1", "no_sim", style, 36, BAR_H));
        out.put("vivo_signal_no_sim2.png", renderSimBadge("2", "no_sim", style, 36, BAR_H));
        out.put("vivo_stat_sys_no_sim.png", renderCompanion("no_sim", style, false, 30, BAR_H));
        out.put("vivo_signal_sim_off.png", renderSimBadge("", "sim_off", style, 36, BAR_H));
        out.put("vivo_signal_sim1_off.png", renderSimBadge("1", "sim_off", style, 36, BAR_H));
        out.put("vivo_signal_sim2_off.png", renderSimBadge("2", "sim_off", style, 36, BAR_H));
        out.put("vivo_signal_flightmode.png", renderSimBadge("", "flightmode", style, 36, BAR_H));
        out.put("vivo_signal_flightmode_sim1.png", renderSimBadge("1", "flightmode", style, 36, BAR_H));
        out.put("vivo_signal_flightmode_sim2.png", renderSimBadge("2", "flightmode", style, 36, BAR_H));

        byte[] alarmW = renderCompanion("alarm", style, false, 30, BAR_H);
        out.put("vivo_alarm_white.png", alarmW);
        out.put("stat_sys_alarm.png", alarmW);
        out.put("vivo_bluetooth_white.png", renderCompanion("bluetooth", style, false, 18, BAR_H));
        byte[] btConnW = renderCompanion("bt_connected", style, false, 18, BAR_H);
        out.put("vivo_bluetooth_connected_white.png", btConnW);
        out.put("vivo_bluetooth_connected_dark.png", renderCompanion("bt_connected", style, true, 18, BAR_H));
        out.put("stat_sys_data_bluetooth_connected.png", btConnW);
        out.put("stat_sys_ringer_silent.png", renderCompanion("silent", style, false, 30, BAR_H));
        out.put("stat_sys_ringer_vibrate.png", renderCompanion("vibrate", style, false, 30, BAR_H));
        out.put("stat_sys_dnd.png", renderCompanion("dnd", style, false, 30, BAR_H));
        byte[] vpnW = renderCompanion("vpn", style, false, 30, BAR_H);
        out.put("vivo_vpn_white.png", vpnW);
        out.put("stat_sys_vpn_ic.png", vpnW);
        out.put("stat_sys_hotspot.png", renderCompanion("hotspot", style, false, 30, BAR_H));
        byte[] airW = renderCompanion("airplane", style, false, 30, BAR_H);
        out.put("vivo_stat_sys_airplane_mode.png", airW);
        out.put("stat_sys_airplane_mode.png", airW);
        byte[] hsW = renderCompanion("headset", style, false, 30, BAR_H);
        byte[] hsmW = renderCompanion("headset_mic", style, false, 30, BAR_H);
        out.put("vivo_headset_with_mic_white.png", hsmW);
        out.put("vivo_headset_without_mic_white.png", hsW);
        out.put("stat_sys_headset.png", hsW);
        out.put("stat_sys_headset_mic.png", hsmW);
        out.put("vivo_hd_white.png", renderCompanion("hd", style, false, 30, BAR_H));
        out.put("vivo_volte.png", renderCompanion("volte", style, false, 30, BAR_H));
        return out;
    }

    static LinkedHashMap<String, byte[]> renderHonorStatusBarIcons(ThemeArchive.FullThemeMeta m) {
        String style = m.style != null ? m.style : "toast";
        String tpl = m.textPrimaryLight != null ? m.textPrimaryLight : "#FF261E18";
        String prefix = "res/drawable-xxhdpi/";
        LinkedHashMap<String, byte[]> out = new LinkedHashMap<>();
        for (int lvl = 0; lvl < 5; lvl++) {
            byte[] wf = renderWifi(lvl, style, false, false, false, 42, BAR_H);
            out.put(prefix + "stat_sys_wifi_signal_" + lvl + ".png", wf);
            out.put(prefix + "stat_sys_wifi6_signal_" + lvl + ".png", wf);
        }
        for (int lvl = 0; lvl < 6; lvl++) {
            out.put(prefix + "stat_sys_signal_five_" + lvl + ".png", renderSignal(lvl, style, false, 5, false, 36, BAR_H));
        }
        out.put(prefix + "ic_statusbar_battery.png", renderBattery(14, true, "normal", style, tpl));
        out.put(prefix + "ic_statusbar_battery_charge.png", renderBattery(14, true, "charge", style, tpl));
        out.put(prefix + "ic_statusbar_battery_supercharge.png", renderBattery(14, true, "flash", style, tpl));
        out.put(prefix + "ic_statusbar_battery_powersaving.png", renderBattery(14, true, "save", style, tpl));
        out.put(prefix + "stat_sys_alarm.png", renderCompanion("alarm", style, false, 30, BAR_H));
        out.put(prefix + "stat_sys_ringer_silent.png", renderCompanion("silent", style, false, 30, BAR_H));
        out.put(prefix + "stat_sys_ringer_vibrate.png", renderCompanion("vibrate", style, false, 30, BAR_H));
        out.put(prefix + "ic_statusbar_nodistub.png", renderCompanion("dnd", style, false, 30, BAR_H));
        out.put(prefix + "stat_sys_data_bluetooth.png", renderCompanion("bluetooth", style, false, 18, BAR_H));
        out.put(prefix + "stat_sys_data_bluetooth_connected.png", renderCompanion("bt_connected", style, false, 18, BAR_H));
        out.put(prefix + "stat_sys_vpn_ic.png", renderCompanion("vpn", style, false, 30, BAR_H));
        out.put(prefix + "stat_sys_hotspot.png", renderCompanion("hotspot", style, false, 30, BAR_H));
        out.put(prefix + "stat_sys_signal_flightmode.png", renderCompanion("airplane", style, false, 30, BAR_H));
        out.put(prefix + "stat_sys_no_sim.png", renderCompanion("no_sim", style, false, 30, BAR_H));
        return out;
    }

    static LinkedHashMap<String, byte[]> renderGenericStatusBarIcons(ThemeArchive.FullThemeMeta m) {
        String style = m.style != null ? m.style : "toast";
        String tpl = m.textPrimaryLight != null ? m.textPrimaryLight : "#FF261E18";
        LinkedHashMap<String, byte[]> out = new LinkedHashMap<>();
        for (int lvl = 0; lvl < 5; lvl++) {
            out.put("stat_sys_signal_" + lvl + ".png", renderSignal(lvl, style, false, 4, false, 36, BAR_H));
            out.put("stat_sys_wifi_signal_" + lvl + ".png", renderWifi(lvl, style, false, false, false, 42, BAR_H));
        }
        out.put("stat_sys_battery_bg.png", renderBattery(14, true, "normal", style, tpl));
        out.put("stat_sys_alarm.png", renderCompanion("alarm", style, false, 30, BAR_H));
        out.put("stat_sys_ringer_silent.png", renderCompanion("silent", style, false, 30, BAR_H));
        out.put("stat_sys_ringer_vibrate.png", renderCompanion("vibrate", style, false, 30, BAR_H));
        out.put("stat_sys_data_bluetooth.png", renderCompanion("bluetooth", style, false, 18, BAR_H));
        out.put("stat_sys_data_bluetooth_connected.png", renderCompanion("bt_connected", style, false, 18, BAR_H));
        out.put("stat_sys_dnd.png", renderCompanion("dnd", style, false, 30, BAR_H));
        out.put("stat_sys_vpn_ic.png", renderCompanion("vpn", style, false, 30, BAR_H));
        out.put("stat_sys_hotspot.png", renderCompanion("hotspot", style, false, 30, BAR_H));
        out.put("stat_sys_airplane_mode.png", renderCompanion("airplane", style, false, 30, BAR_H));
        out.put("stat_sys_headset.png", renderCompanion("headset", style, false, 30, BAR_H));
        out.put("stat_sys_headset_mic.png", renderCompanion("headset_mic", style, false, 30, BAR_H));
        out.put("stat_sys_no_sim.png", renderCompanion("no_sim", style, false, 30, BAR_H));
        return out;
    }
}
