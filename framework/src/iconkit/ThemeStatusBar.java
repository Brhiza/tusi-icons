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

    private static final Set<String> SOFT_STYLES = Set.of("sugar", "kcute", "plush", "sticker", "nook", "irasutoya");
    private static final Set<String> PIXEL_STYLES = Set.of("voxel", "clearvoxel", "dotmatrix", "win95", "mac84", "crossstitch", "perler");
    private static final Set<String> BRAUN_STYLES = Set.of("braun");
    private static final Set<String> DECO_STYLES = Set.of("line", "origami", "sketch", "blackgold", "push", "doodle", "stainedglass");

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
            int[][] ts = new int[][]{{0, 7}, {0, 8}, {0, 9}, {1, 9}, {2, 9}};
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
        m.put("location", new String[]{
                "...........", "...#####...", "..#######..", ".###...###.", ".###...###.",
                "..#######..", "...#####...", "....###....", ".....#.....", "...........",
                "..........."
        });
        m.put("vowifi", new String[]{
                "...........", "...#####...", ".##.....##.", "....###....", ".....#.....",
                "...........", ".#...#.###.", ".#...#.#.#.", "..#.#..#.#.", "...#...###.",
                "..........."
        });
        return m;
    }

    public static int[] batterySize(String kind) {
        if ("percent_in".equals(kind) || "percent_in_charge".equals(kind)) return new int[]{64, BAR_H};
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
        boolean isRightBolt = "percent_in_charge".equals(kind);
        double ratio = clamp01((level + 1) / 20.0);
        Canvas cv = new Canvas(sz[0], sz[1]);

        boolean isDotmatrix = "dotmatrix".equals(subStyle(style));
        int bodyX0, bodyX1, nubX0, nubX1;
        if (isPercentIn) {
            bodyX0 = 1; bodyX1 = 49; nubX0 = 50; nubX1 = 52;
            if (isRightBolt) {
                String[] miniBolt = new String[]{"...##", "..##.", ".##..", "#####", "..##.", ".##..", "#...."};
                cv.paintPixelGrid(miniBolt, 54, 8, 2, boltCol, null);
            }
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
        boolean isRightBolt = "percent_in_charge".equals(kind);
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
        if (isPercentIn) {
            bx0 = 1.5; bx1 = 48.5; nubX0 = 49.5; nubX1 = 49.5 + nubW;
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

        if (isRightBolt) {
            double[][] miniPoly = boltPoly(58.0, 15.0, 0.74, 0.72);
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
                    double dLeft = sdSegmentButt(px, py, cx, cy - rArc, cx - rArc * 0.66, cy - rArc * 0.46, thick * 0.96);
                    double dRight = sdSegmentButt(px, py, cx, cy - rArc, cx + rArc * 0.66, cy - rArc * 0.46, thick * 0.96);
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
                    sdRoundBox(px, py, 2.0, 19.0, 4.4, 26.5, 1.0),
                    sdRoundBox(px, py, 5.8, 22.0, 8.2, 26.5, 1.0)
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
        boolean drawOut = !"in".equals(mode);
        boolean drawIn = !"out".equals(mode);
        if ("pixel".equals(fam)) {
            if (drawOut) {
                cv.paintPixelGrid(new String[]{
                        "...#...", "..###..", ".#####.", "#######"
                }, 33, 17, 1, fg, null);
            }
            if (drawIn) {
                cv.paintPixelGrid(new String[]{
                        "#######", ".#####.", "..###..", "...#..."
                }, 33, 24, 1, fg, null);
            }
            return cv.toPng();
        }
        double r;
        double[][] outPts;
        double[][] inPts;
        if ("soft".equals(fam)) {
            r = 0.65;
            outPts = new double[][]{{36.0, 16.5}, {38.8, 20.6}, {33.2, 20.6}};
            inPts = new double[][]{{36.0, 28.5}, {38.8, 24.4}, {33.2, 24.4}};
        } else {
            r = "sleek".equals(fam) ? 0.25 : 0.0;
            outPts = new double[][]{{36.0, 15.8}, {39.5, 21.0}, {32.5, 21.0}};
            inPts = new double[][]{{36.0, 29.2}, {39.5, 24.0}, {32.5, 24.0}};
        }
        if (drawOut) {
            cv.paintFn((px, py) -> covAa(sdPoly(px, py, outPts) - r, 0.22), fg, false);
        }
        if (drawIn) {
            cv.paintFn((px, py) -> covAa(sdPoly(px, py, inPts) - r, 0.22), fg, false);
        }
        return cv.toPng();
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
            case "location": {
                double[][] pinTri = new double[][]{{cx - 6.6, cy + 0.4}, {cx + 6.6, cy + 0.4}, {cx, cy + 9.2}};
                drawGlyph(cv, sub, (px, py) -> Math.min(
                        sdCircle(px, py, cx, cy - 2.2, 6.8),
                        sdPoly(px, py, pinTri)
                ), fg);
                cv.paintFn((px, py) -> covAa(sdCircle(px, py, cx, cy - 2.2, 2.7), 0.22),
                        new int[]{0, 0, 0, 255}, true);
                break;
            }
            case "vowifi":
                drawGlyph(cv, sub, (px, py) -> minOf(
                        sdRingArc(px, py, cx, cy - 1.5, 6.8, sw * 0.78, 0.85, false),
                        sdRingArc(px, py, cx, cy - 1.5, 3.6, sw * 0.78, 0.85, false),
                        sdSegment(px, py, cx - 7.8, cy + 1.0, cx - 4.8, cy + 8.2) - sw * 0.78,
                        sdSegment(px, py, cx - 1.8, cy + 1.0, cx - 4.8, cy + 8.2) - sw * 0.78,
                        Math.abs(sdRoundBox(px, py, cx + 0.8, cy + 1.4, cx + 7.8, cy + 8.2, 3.2)) - sw * 0.75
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
            byte[] wfSingle = renderWifi(lvl, style, false, false, false, 42, BAR_H);
            byte[] wfDouble = renderWifi(lvl, style, false, true, false, 42, BAR_H);
            out.put("vivo_wifi_signal_" + lvl + ".png", wfSingle);
            out.put("vivo_double_wifi_signal_" + lvl + ".png", wfDouble);
            out.put("vivo_deputy_wifi_signal_" + lvl + ".png", wfSingle);
            out.put("vivo_triple_wifi_signal_" + lvl + ".png", wfDouble);
        }
        byte[] wfUnavail = renderWifi(2, style, false, false, true, 42, BAR_H);
        out.put("vivo_wifi_unavailable.png", wfUnavail);
        out.put("vivo_unavailable_wifi_signal.png", wfUnavail);
        out.put("vivo_wifi_activity_in.png", renderWifiActivity("in", style, false, 42, BAR_H));
        out.put("vivo_wifi_activity_out.png", renderWifiActivity("out", style, false, 42, BAR_H));
        out.put("vivo_wifi_activity_inout.png", renderWifiActivity("inout", style, false, 42, BAR_H));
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
        out.put("vivo_vowifi_white.png", renderCompanion("vowifi", style, false, 30, BAR_H));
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
            out.put(prefix + "stat_sys_wifi7_signal_" + lvl + ".png", wf);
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
        out.put("stat_sys_location.png", renderCompanion("location", style, false, 30, BAR_H));
        return out;
    }

    // -----------------------------------------------------------------------
    // Xiaomi HyperOS 3–4 (v17) Status-Bar Renderer (60px icons, 105x75 batteries)
    // -----------------------------------------------------------------------

    private static final int MI_SCALE = 2;
    private static final int[] MI_WHITE = new int[]{255, 255, 255};
    private static final int[] MI_BLACK = new int[]{0, 0, 0};

    private static double miBoxSdf(String fam, String sub, double px, double py,
                                   double x0, double y0, double x1, double y1, double r) {
        double d;
        if ("deco".equals(fam)) {
            d = sdChamferBox(px, py, x0, y0, x1, y1, r);
        } else if ("braun".equals(fam)) {
            d = sdRoundBox(px, py, x0, y0, x1, y1, Math.min(r, 4.5));
        } else if ("pixel".equals(fam)) {
            d = sdRoundBox(px, py, x0, y0, x1, y1, Math.min(r, 3.0));
        } else if ("soft".equals(fam)) {
            double maxR = Math.min((x1 - x0) * 0.48, (y1 - y0) * 0.48);
            d = sdRoundBox(px, py, x0, y0, x1, y1, Math.min(r * 1.28, maxR));
        } else {
            d = sdRoundBox(px, py, x0, y0, x1, y1, r);
        }
        if ("sketch".equals(sub)) {
            d += sketchWobble(px, py, 0.4);
        }
        return d;
    }

    private static double[] miSampleSdf(int w, int h, SdfFn fn, String fam, double q,
                                        double bx0, double by0, double bx1, double by1) {
        double[] mask = new double[w * h];
        int x0 = Math.max(0, (int) Math.floor(bx0) - 1);
        int y0 = Math.max(0, (int) Math.floor(by0) - 1);
        int x1 = Math.min(w, (int) Math.ceil(bx1) + 1);
        int y1 = Math.min(h, (int) Math.ceil(by1) + 1);
        boolean isPx = "pixel".equals(fam);
        double invS = 1.0 / MI_SCALE;
        double invN = 1.0 / (MI_SCALE * MI_SCALE);
        for (int y = y0; y < y1; y++) {
            int row = y * w;
            for (int x = x0; x < x1; x++) {
                double acc = 0.0;
                for (int dy = 0; dy < MI_SCALE; dy++) {
                    double py = y + (dy + 0.5) * invS;
                    for (int dx = 0; dx < MI_SCALE; dx++) {
                        double px = x + (dx + 0.5) * invS;
                        if (isPx) {
                            double qx = Math.floor(px / q) * q + q * 0.5;
                            double qy = Math.floor(py / q) * q + q * 0.5;
                            acc += fn.eval(qx, qy) <= 0.0 ? 1.0 : 0.0;
                        } else {
                            acc += covAa(fn.eval(px, py), 0.40);
                        }
                    }
                }
                double v = acc * invN;
                if (v > 1e-5) {
                    mask[row + x] = v >= 1.0 ? 1.0 : v;
                }
            }
        }
        return mask;
    }

    private static double[] miMaskSub(double[] base, double[] cut) {
        double[] out = new double[base.length];
        for (int i = 0; i < base.length; i++) {
            out[i] = base[i] * (1.0 - cut[i]);
        }
        return out;
    }

    private static double[] miMaskUnion(double[] a, double[] b) {
        double[] out = new double[a.length];
        for (int i = 0; i < a.length; i++) {
            double va = a[i];
            out[i] = va + b[i] * (1.0 - va);
        }
        return out;
    }

    private static byte[] miEncodeMono(int w, int h, double[] mask, int[] rgb, int maxA) {
        byte rr = (byte) rgb[0];
        byte gg = (byte) rgb[1];
        byte bb = (byte) rgb[2];
        byte[] raw = new byte[h * (1 + w * 4)];
        double fa = (double) maxA;
        for (int y = 0; y < h; y++) {
            int outRow = y * (1 + w * 4) + 1;
            int srcRow = y * w;
            for (int x = 0; x < w; x++) {
                double v = mask[srcRow + x];
                if (v > 1e-5) {
                    int a = (int) Math.floor(v * fa + 0.5);
                    if (a > 0) {
                        if (a > 255) a = 255;
                        int off = outRow + x * 4;
                        raw[off] = rr;
                        raw[off + 1] = gg;
                        raw[off + 2] = bb;
                        raw[off + 3] = (byte) a;
                    }
                }
            }
        }
        return ThemeFullPack.encodeRgbaPng(w, h, raw);
    }

    private static byte[] miEncodeTwoTone(int w, int h, double[] hi, double[] lo,
                                          int[] rgb, int hiA, int loA) {
        byte rr = (byte) rgb[0];
        byte gg = (byte) rgb[1];
        byte bb = (byte) rgb[2];
        byte[] raw = new byte[h * (1 + w * 4)];
        double fhi = (double) hiA;
        double flo = (double) loA;
        for (int y = 0; y < h; y++) {
            int outRow = y * (1 + w * 4) + 1;
            int srcRow = y * w;
            for (int x = 0; x < w; x++) {
                double hv = hi[srcRow + x];
                double lv = lo[srcRow + x];
                if (hv > 1e-5 || lv > 1e-5) {
                    double eff = hv * fhi + lv * flo * (1.0 - hv);
                    int a = (int) Math.floor(eff + 0.5);
                    if (a > 0) {
                        if (a > 255) a = 255;
                        int off = outRow + x * 4;
                        raw[off] = rr;
                        raw[off + 1] = gg;
                        raw[off + 2] = bb;
                        raw[off + 3] = (byte) a;
                    }
                }
            }
        }
        return ThemeFullPack.encodeRgbaPng(w, h, raw);
    }

    private static void miPutTriMono(LinkedHashMap<String, byte[]> out, String stem,
                                     int w, int h, double[] mask, boolean isBattery,
                                     int whiteA, int darkA, int tintA) {
        String darkSuf = isBattery ? "_dark" : "_darkmode";
        out.put(stem + ".png", miEncodeMono(w, h, mask, MI_WHITE, whiteA));
        out.put(stem + darkSuf + ".png", miEncodeMono(w, h, mask, MI_BLACK, darkA));
        out.put(stem + "_tint.png", miEncodeMono(w, h, mask, MI_BLACK, tintA));
    }

    private static void miPutTriMono(LinkedHashMap<String, byte[]> out, String stem,
                                     int w, int h, double[] mask, boolean isBattery) {
        if (isBattery) {
            miPutTriMono(out, stem, w, h, mask, true, 230, 191, 255);
        } else {
            miPutTriMono(out, stem, w, h, mask, false, 255, 153, 255);
        }
    }

    private static void miPutTriTwo(LinkedHashMap<String, byte[]> out, String stem,
                                    int w, int h, double[] hi, double[] lo) {
        out.put(stem + ".png", miEncodeTwoTone(w, h, hi, lo, MI_WHITE, 255, 92));
        out.put(stem + "_darkmode.png", miEncodeTwoTone(w, h, hi, lo, MI_BLACK, 153, 76));
        out.put(stem + "_tint.png", miEncodeTwoTone(w, h, hi, lo, MI_BLACK, 255, 102));
    }

    private static double miBoltSingleSdf(double px, double py, double cx, double cy, double sx, double sy) {
        return sdPoly(px, py, boltPoly(cx, cy, sx, sy));
    }

    private static double miBoltDoubleSdf(double px, double py, double cx, double cy, double sx, double sy) {
        double[][] p1 = new double[][]{
                {cx + 2.6 * sx, cy - 10.2 * sy},
                {cx - 5.4 * sx, cy - 0.6 * sy},
                {cx - 0.6 * sx, cy - 0.6 * sy},
                {cx - 2.6 * sx, cy + 4.0 * sy},
                {cx + 4.4 * sx, cy - 4.4 * sy},
                {cx + 0.0 * sx, cy - 4.4 * sy}
        };
        double[][] p2 = new double[][]{
                {cx + 2.6 * sx, cy - 4.0 * sy},
                {cx - 4.4 * sx, cy + 4.4 * sy},
                {cx + 0.0 * sx, cy + 4.4 * sy},
                {cx - 2.6 * sx, cy + 10.2 * sy},
                {cx + 5.4 * sx, cy + 0.6 * sy},
                {cx + 0.6 * sx, cy + 0.6 * sy}
        };
        return Math.min(sdPoly(px, py, p1), sdPoly(px, py, p2));
    }

    private static double miPerfChevronsSdf(double px, double py, double cx, double cy, double hw, double t) {
        double y1 = cy - 3.6;
        double y2 = cy + 3.6;
        return minOf(
                sdSegment(px, py, cx - hw, y1 + 2.8, cx, y1 - 2.2) - t,
                sdSegment(px, py, cx, y1 - 2.2, cx + hw, y1 + 2.8) - t,
                sdSegment(px, py, cx - hw, y2 + 2.8, cx, y2 - 2.2) - t,
                sdSegment(px, py, cx, y2 - 2.2, cx + hw, y2 + 2.8) - t
        );
    }

    private static double miCharH(double px, double py, double x0, double y0, double x1, double y1, double ht) {
        double ym = (y0 + y1) * 0.5;
        return minOf(
                sdSegment(px, py, x0, y0, x0, y1) - ht,
                sdSegment(px, py, x1, y0, x1, y1) - ht,
                sdSegment(px, py, x0, ym, x1, ym) - ht
        );
    }

    private static double miCharD(double px, double py, double x0, double y0, double x1, double y1, double ht) {
        double ym = (y0 + y1) * 0.5;
        double r = (y1 - y0) * 0.5;
        double xc = Math.max(x0, x1 - r);
        double dArc = px >= xc ? Math.abs(Math.hypot(px - xc, py - ym) - r) - ht : 1e9;
        return minOf(
                sdSegment(px, py, x0, y0, x0, y1) - ht,
                sdSegment(px, py, x0, y0, xc, y0) - ht,
                sdSegment(px, py, x0, y1, xc, y1) - ht,
                dArc
        );
    }

    private static double miCharV(double px, double py, double x0, double y0, double x1, double y1, double ht) {
        double xm = (x0 + x1) * 0.5;
        return Math.min(
                sdSegment(px, py, x0, y0, xm, y1) - ht,
                sdSegment(px, py, x1, y0, xm, y1) - ht
        );
    }

    private static double miCharP(double px, double py, double x0, double y0, double x1, double y1, double ht) {
        double ym = y0 + (y1 - y0) * 0.54;
        double r = (ym - y0) * 0.5;
        double yc = (y0 + ym) * 0.5;
        double xc = Math.max(x0, x1 - r);
        double dArc = px >= xc ? Math.abs(Math.hypot(px - xc, py - yc) - r) - ht : 1e9;
        return minOf(
                sdSegment(px, py, x0, y0, x0, y1) - ht,
                sdSegment(px, py, x0, y0, xc, y0) - ht,
                sdSegment(px, py, x0, ym, xc, ym) - ht,
                dArc
        );
    }

    private static double miCharN(double px, double py, double x0, double y0, double x1, double y1, double ht) {
        return minOf(
                sdSegment(px, py, x0, y0, x0, y1) - ht,
                sdSegment(px, py, x0, y0, x1, y1) - ht,
                sdSegment(px, py, x1, y0, x1, y1) - ht
        );
    }

    private static double miCharO(double px, double py, double x0, double y0, double x1, double y1, double ht) {
        double r = Math.min((x1 - x0) * 0.45, (y1 - y0) * 0.45);
        return Math.abs(sdRoundBox(px, py, x0, y0, x1, y1, r)) - ht;
    }

    private static double miChar5(double px, double py, double x0, double y0, double x1, double y1, double ht) {
        double ym = y0 + (y1 - y0) * 0.46;
        double r = (y1 - ym) * 0.5;
        double yc = (ym + y1) * 0.5;
        double xc = Math.max(x0, x1 - r);
        double dArc = px >= xc ? Math.abs(Math.hypot(px - xc, py - yc) - r) - ht : 1e9;
        return minOf(
                sdSegment(px, py, x0, y0, x1, y0) - ht,
                sdSegment(px, py, x0, y0, x0, ym) - ht,
                sdSegment(px, py, x0, ym, xc, ym) - ht,
                sdSegment(px, py, x0, y1, xc, y1) - ht,
                dArc
        );
    }

    private static double miCharG(double px, double py, double x0, double y0, double x1, double y1, double ht) {
        double xm = (x0 + x1) * 0.5;
        double ym = (y0 + y1) * 0.5;
        double r = Math.min((x1 - x0) * 0.46, (y1 - y0) * 0.46);
        double dRing = Math.abs(sdRoundBox(px, py, x0, y0, x1, y1, r)) - ht;
        if (px > xm + 0.4 && py > y0 + 2.2 && py < ym - 0.2) {
            dRing = 1e9;
        }
        return minOf(
                dRing,
                sdSegment(px, py, xm + 0.4, ym + 0.5, x1, ym + 0.5) - ht,
                sdSegment(px, py, x1, ym + 0.5, x1, y1 - 1.6) - ht
        );
    }

    private static double miCharPlus(double px, double py, double cx, double cy, double arm, double ht) {
        return Math.min(
                sdSegment(px, py, cx - arm, cy, cx + arm, cy) - ht,
                sdSegment(px, py, cx, cy - arm, cx, cy + arm) - ht
        );
    }

    private static int[][] miBatteryPalette(String sub) {
        if ("braun".equals(sub)) {
            return new int[][]{{216, 98, 36}, {220, 62, 46}, {236, 152, 24}, {54, 128, 232}};
        }
        if ("blackgold".equals(sub)) {
            return new int[][]{{214, 180, 108}, {242, 68, 56}, {236, 160, 42}, {76, 146, 244}};
        }
        return new int[][]{{29, 205, 58}, {250, 56, 46}, {255, 159, 4}, {51, 130, 255}};
    }

    private static void emitXiaomiBatteries(LinkedHashMap<String, byte[]> out, String fam, String sub) {
        int bw = 105, bh = 75;
        int[][] pal = miBatteryPalette(sub);
        int[] colChg = pal[0], colLow = pal[1], colSave = pal[2], colPerf = pal[3];
        final double bodyR = !"braun".equals(fam) ? 11.5 : 4.5;
        final double progR = !"braun".equals(fam) ? 5.5 : 2.0;
        final double sw = "soft".equals(fam) ? 4.8 : ("line".equals(sub) ? 3.8 : 4.3);
        final double nubR = ("braun".equals(fam) || "deco".equals(fam) || "pixel".equals(fam)) ? 1.2 : 2.6;

        // A. HyperOS 3–4 Hollow Battery (digits inside, 105x75 + 30x75 bolts)
        double[] hollowRadMask = miSampleSdf(
                bw, bh, (px, py) -> miBoxSdf(fam, sub, px, py, 9.0, 14.5, 95.5, 60.5, bodyR),
                fam, 3.0, 2.0, 8.0, 98.0, 64.0
        );
        out.put("hollow_battery_meter_radius.png", miEncodeMono(bw, bh, hollowRadMask, MI_WHITE, 255));

        double[] hollowNormMask = miSampleSdf(
                bw, bh, (px, py) -> Math.min(
                        miBoxSdf(fam, sub, px, py, 9.0, 14.5, 87.5, 60.5, bodyR),
                        miBoxSdf(fam, sub, px, py, 89.8, 29.5, 95.5, 45.5, nubR)
                ),
                fam, 3.0, 2.0, 8.0, 98.0, 64.0
        );
        double[] hollowNotchCut = miSampleSdf(
                bw, bh, (px, py) -> sdRoundBox(px, py, 6.0, 10.0, 26.5, 31.0, 6.0),
                fam, 3.0, 5.0, 9.0, 28.0, 33.0
        );
        double[] hollowPerfChev = miSampleSdf(
                bw, bh, (px, py) -> miPerfChevronsSdf(px, py, 16.5, 21.5, 4.4, 1.65),
                fam, 3.0, 9.0, 12.0, 25.0, 31.0
        );
        double[] hollowPerfMask = miMaskUnion(miMaskSub(hollowNormMask, hollowNotchCut), hollowPerfChev);

        miPutTriMono(out, "hollow_battery_meter_normal", bw, bh, hollowNormMask, true, 92, 76, 102);
        miPutTriMono(out, "hollow_battery_meter_performance", bw, bh, hollowPerfMask, true, 92, 76, 102);

        miPutTriMono(out, "hollow_battery_meter_progress_normal", bw, bh, hollowNormMask, true, 230, 191, 255);
        out.put("hollow_battery_meter_progress_charging.png", miEncodeMono(bw, bh, hollowNormMask, colChg, 255));
        out.put("hollow_battery_meter_progress_low.png", miEncodeMono(bw, bh, hollowNormMask, colLow, 255));
        out.put("hollow_battery_meter_progress_power_save.png", miEncodeMono(bw, bh, hollowNormMask, colSave, 255));
        out.put("hollow_battery_meter_progress_performance.png", miEncodeMono(bw, bh, hollowPerfMask, colPerf, 255));
        out.put("hollow_battery_meter_progress_performance_tint.png", miEncodeMono(bw, bh, hollowPerfMask, MI_BLACK, 255));
        out.put("hollow_battery_meter_progress_performance_charging.png", miEncodeMono(bw, bh, hollowPerfMask, colChg, 255));

        double[] hchgMask = miSampleSdf(
                30, bh, (px, py) -> miBoltSingleSdf(px, py, 13.0, 37.5, 2.35, 2.40),
                fam, 2.0, 0.0, 14.0, 28.0, 61.0
        );
        double[] hqchgMask = miSampleSdf(
                30, bh, (px, py) -> miBoltDoubleSdf(px, py, 12.5, 37.5, 2.10, 2.05),
                fam, 2.0, 0.0, 14.0, 28.0, 61.0
        );
        miPutTriMono(out, "hollow_battery_meter_charging", 30, bh, hchgMask, true);
        miPutTriMono(out, "hollow_battery_meter_quick_charging", 30, bh, hqchgMask, true);

        // B. Classic Battery (digits outside / graphical, 105x75)
        final double inR = Math.max(2.0, bodyR - sw);
        double[] bgNorm = miSampleSdf(
                bw, bh, (px, py) -> {
                    double dOut = miBoxSdf(fam, sub, px, py, 9.5, 15.5, 88.5, 59.5, bodyR);
                    double dIn = miBoxSdf(fam, sub, px, py, 9.5 + sw, 15.5 + sw, 88.5 - sw, 59.5 - sw, inR);
                    double dRing = Math.max(dOut, -dIn);
                    double dNub = miBoxSdf(fam, sub, px, py, 90.2, 29.5, 95.5, 45.5, nubR);
                    return Math.min(dRing, dNub);
                },
                fam, 3.0, 2.0, 8.0, 98.0, 64.0
        );

        double[] cBolt1 = miSampleSdf(
                bw, bh, (px, py) -> miBoltSingleSdf(px, py, 49.0, 37.5, 2.35, 2.45),
                fam, 2.0, 30.0, 10.0, 68.0, 65.0
        );
        double[] cBolt1Cut = miSampleSdf(
                bw, bh, (px, py) -> miBoltSingleSdf(px, py, 49.0, 37.5, 2.35, 2.45) - 3.6,
                fam, 2.0, 30.0, 10.0, 68.0, 65.0
        );
        double[] cBolt2 = miSampleSdf(
                bw, bh, (px, py) -> miBoltDoubleSdf(px, py, 49.0, 37.5, 2.15, 2.15),
                fam, 2.0, 30.0, 10.0, 68.0, 65.0
        );
        double[] cBolt2Cut = miSampleSdf(
                bw, bh, (px, py) -> miBoltDoubleSdf(px, py, 49.0, 37.5, 2.15, 2.15) - 3.6,
                fam, 2.0, 30.0, 10.0, 68.0, 65.0
        );

        double[] bgChg = miMaskUnion(miMaskSub(bgNorm, cBolt1Cut), cBolt1);
        double[] bgQchg = miMaskUnion(miMaskSub(bgNorm, cBolt2Cut), cBolt2);

        double[] perfCut = miSampleSdf(
                bw, bh, (px, py) -> sdRoundBox(px, py, 2.0, 7.0, 24.5, 29.5, 5.0),
                fam, 3.0, 2.0, 7.0, 26.0, 31.0
        );
        double[] perfChev = miSampleSdf(
                bw, bh, (px, py) -> miPerfChevronsSdf(px, py, 13.0, 19.5, 4.8, 1.75),
                fam, 3.0, 3.0, 8.0, 23.0, 30.0
        );
        double[] bgPerf = miMaskUnion(miMaskSub(bgNorm, perfCut), perfChev);
        double[] bgPerfChg = miMaskUnion(miMaskSub(bgPerf, cBolt1Cut), cBolt1);
        double[] bgPerfQchg = miMaskUnion(miMaskSub(bgPerf, cBolt2Cut), cBolt2);

        miPutTriMono(out, "battery_meter_bg", bw, bh, bgNorm, true);
        miPutTriMono(out, "battery_meter_bg_charge", bw, bh, bgChg, true);
        miPutTriMono(out, "battery_meter_bg_quick_charge", bw, bh, bgQchg, true);
        miPutTriMono(out, "battery_meter_bg_performance", bw, bh, bgPerf, true);
        miPutTriMono(out, "battery_meter_bg_performance_charge", bw, bh, bgPerfChg, true);
        miPutTriMono(out, "battery_meter_bg_performance_quick_charge", bw, bh, bgPerfQchg, true);

        double[] progFull = miSampleSdf(
                bw, bh, (px, py) -> miBoxSdf(fam, sub, px, py, 18.0, 24.0, 80.5, 51.0, progR),
                fam, 3.0, 16.0, 22.0, 83.0, 53.0
        );
        double[] progChg = miMaskSub(progFull, cBolt1Cut);
        double[] progQchg = miMaskSub(progFull, cBolt2Cut);

        out.put("battery_meter_progress_radius.png", miEncodeMono(bw, bh, progFull, MI_WHITE, 255));
        out.put("battery_meter_progress_normal.png", miEncodeMono(bw, bh, progFull, MI_WHITE, 230));
        out.put("battery_meter_progress_normal_dark.png", miEncodeMono(bw, bh, progFull, MI_BLACK, 191));
        out.put("battery_meter_progress_low.png", miEncodeMono(bw, bh, progFull, colLow, 255));
        out.put("battery_meter_progress_power_save.png", miEncodeMono(bw, bh, progFull, colSave, 255));

        out.put("battery_meter_progress_charging.png", miEncodeMono(bw, bh, progChg, colChg, 255));
        out.put("battery_meter_progress_charging_tint.png", miEncodeMono(bw, bh, progChg, MI_BLACK, 255));
        out.put("battery_meter_progress_quick_charging.png", miEncodeMono(bw, bh, progQchg, colChg, 255));
        out.put("battery_meter_progress_quick_charging_tint.png", miEncodeMono(bw, bh, progQchg, MI_BLACK, 255));

        out.put("battery_meter_progress_performance.png", miEncodeMono(bw, bh, progFull, colPerf, 255));
        out.put("battery_meter_progress_performance_tint.png", miEncodeMono(bw, bh, progFull, MI_BLACK, 255));
        out.put("battery_meter_progress_performance_charging.png", miEncodeMono(bw, bh, progChg, colChg, 255));
        out.put("battery_meter_progress_performance_charging_tint.png", miEncodeMono(bw, bh, progChg, MI_BLACK, 255));
        out.put("battery_meter_progress_performance_quick_charging.png", miEncodeMono(bw, bh, progQchg, colChg, 255));
        out.put("battery_meter_progress_performance_quick_charging_tint.png", miEncodeMono(bw, bh, progQchg, MI_BLACK, 255));
    }

    private static void emitXiaomiWifi(LinkedHashMap<String, byte[]> out, String fam, String sub) {
        int w = 60, h = 60;
        final double cx = 30.0, cy = 44.5;
        final double thick, dotR, halfAng;
        final boolean butt;
        if ("soft".equals(fam)) {
            thick = 3.0; dotR = 4.7; halfAng = 0.74; butt = false;
        } else if ("braun".equals(fam)) {
            thick = 2.35; dotR = 3.9; halfAng = 0.78; butt = true;
        } else if ("deco".equals(fam)) {
            thick = "line".equals(sub) ? 2.05 : 2.45;
            dotR = 3.8; halfAng = 0.76;
            butt = "origami".equals(sub) || "blackgold".equals(sub);
        } else {
            thick = 2.55; dotR = 4.1; halfAng = 0.76; butt = false;
        }
        double[] radii = new double[]{11.5, 20.2, 29.0};

        double[] dotM = miSampleSdf(w, h, (px, py) -> {
            if ("braun".equals(fam)) {
                return sdRoundBox(px, py, cx - dotR, cy - dotR, cx + dotR, cy + dotR, 1.0);
            }
            if ("deco".equals(fam) && ("origami".equals(sub) || "blackgold".equals(sub))) {
                return sdChamferBox(px, py, cx - dotR, cy - dotR, cx + dotR, cy + dotR, 2.4);
            }
            return sdCircle(px, py, cx, cy, dotR);
        }, fam, 3.0, 22.0, 36.0, 38.0, 52.0);

        double[][] allParts = new double[4][];
        allParts[0] = dotM;
        for (int i = 0; i < 3; i++) {
            final double rArc = radii[i];
            allParts[i + 1] = miSampleSdf(w, h, (px, py) -> {
                double d;
                if ("origami".equals(sub)) {
                    if (cy - py < -1.0) return 1e9;
                    d = Math.min(
                            sdSegmentButt(px, py, cx, cy - rArc, cx - rArc * 0.66, cy - rArc * 0.46, thick * 0.96),
                            sdSegmentButt(px, py, cx, cy - rArc, cx + rArc * 0.66, cy - rArc * 0.46, thick * 0.96)
                    );
                } else {
                    d = sdRingArc(px, py, cx, cy, rArc, thick, halfAng, butt);
                }
                if ("sketch".equals(sub)) {
                    d += sketchWobble(px, py, rArc);
                }
                return d;
            }, fam, 3.0, 3.0, 10.0, 57.0, 50.0);
        }

        final double xcx = 46.0, xcy = 41.5, xr = 5.6;
        double[] xCut = miSampleSdf(w, h, (px, py) -> Math.min(
                sdSegment(px, py, xcx - xr, xcy - xr, xcx + xr, xcy + xr) - 4.4,
                sdSegment(px, py, xcx - xr, xcy + xr, xcx + xr, xcy - xr) - 4.4
        ), fam, 2.0, 35.0, 30.0, 58.0, 53.0);
        double[] xGlyph = miSampleSdf(w, h, (px, py) -> Math.min(
                sdSegment(px, py, xcx - xr, xcy - xr, xcx + xr, xcy + xr) - 2.1,
                sdSegment(px, py, xcx - xr, xcy + xr, xcx + xr, xcy - xr) - 2.1
        ), fam, 2.0, 37.0, 32.0, 56.0, 51.0);

        for (int lvl = 0; lvl < 4; lvl++) {
            double[] hi = new double[w * h];
            double[] lo = new double[w * h];
            int activeCnt = lvl == 0 ? 0 : (lvl + 1);
            for (int idx = 0; idx < 4; idx++) {
                if (idx < activeCnt) {
                    hi = miMaskUnion(hi, allParts[idx]);
                } else {
                    lo = miMaskUnion(lo, allParts[idx]);
                }
            }
            miPutTriTwo(out, "stat_sys_wifi_signal_" + lvl, w, h, hi, lo);
            double[] uHi = miMaskUnion(miMaskSub(hi, xCut), xGlyph);
            double[] uLo = miMaskSub(lo, xCut);
            miPutTriTwo(out, "stat_sys_wifi_signal_unavailable_" + lvl, w, h, uHi, uLo);
        }

        // Personal hotspot (57x60)
        int apW = 57;
        final double rRing = 10.6;
        final double htRing = !"soft".equals(fam) ? 2.15 : 2.55;
        double[] ring1 = miSampleSdf(apW, h, (px, py) -> Math.abs(sdCircle(px, py, 21.0, 34.5, rRing)) - htRing,
                fam, 3.0, 6.0, 19.0, 36.0, 49.0);
        double[] ring2 = miSampleSdf(apW, h, (px, py) -> Math.abs(sdCircle(px, py, 36.0, 25.5, rRing)) - htRing,
                fam, 3.0, 21.0, 10.0, 51.0, 40.0);
        double[] cut1 = miSampleSdf(apW, h, (px, py) -> sdCircle(px, py, 25.8, 25.0, 3.6),
                fam, 3.0, 20.0, 19.0, 32.0, 31.0);
        double[] cut2 = miSampleSdf(apW, h, (px, py) -> sdCircle(px, py, 31.2, 35.0, 3.6),
                fam, 3.0, 25.0, 29.0, 37.0, 41.0);
        double[] apMask = miMaskUnion(miMaskSub(ring1, cut1), miMaskSub(ring2, cut2));
        miPutTriMono(out, "stat_sys_wifi_ap_on", apW, h, apMask, false);

        // Wi-Fi traffic arrows (18x60)
        int aw = 18;
        double[][] upPts = new double[][]{{9.0, 33.2}, {14.2, 39.2}, {3.8, 39.2}};
        double[][] dnPts = new double[][]{{9.0, 48.8}, {14.2, 42.8}, {3.8, 42.8}};
        final double trR = "soft".equals(fam) ? 0.65 : ("sleek".equals(fam) ? 0.30 : 0.0);
        double[] upM = miSampleSdf(aw, h, (px, py) -> sdPoly(px, py, upPts) - trR, fam, 2.0, 2.0, 32.0, 16.0, 41.0);
        double[] dnM = miSampleSdf(aw, h, (px, py) -> sdPoly(px, py, dnPts) - trR, fam, 2.0, 2.0, 41.0, 16.0, 50.0);
        miPutTriTwo(out, "stat_sys_wifi_in", aw, h, dnM, upM);
        miPutTriTwo(out, "stat_sys_wifi_out", aw, h, upM, dnM);
        miPutTriTwo(out, "stat_sys_wifi_inout", aw, h, miMaskUnion(upM, dnM), new double[aw * h]);
    }

    private static void emitXiaomiSignalAndComm(LinkedHashMap<String, byte[]> out, String fam, String sub) {
        int h = 60;
        int swBar = 61;
        double barW, gap;
        double[] heights;
        if ("soft".equals(fam)) {
            barW = 8.4; gap = 4.0; heights = new double[]{14.0, 22.0, 30.0, 38.0};
        } else if ("braun".equals(fam)) {
            barW = 7.4; gap = 4.8; heights = new double[]{12.0, 20.5, 29.0, 37.5};
        } else {
            barW = 7.8; gap = 4.6; heights = new double[]{13.0, 21.0, 29.5, 37.5};
        }
        double totalW = 4 * barW + 3 * gap;
        double xStart = (swBar - totalW) * 0.5;
        final double yBot = 48.5;

        double[][] barMs = new double[4][];
        for (int idx = 0; idx < 4; idx++) {
            final double x0 = xStart + idx * (barW + gap);
            final double x1 = x0 + barW;
            final double y0 = yBot - heights[idx];
            final double rBar = barW * ("soft".equals(fam) ? 0.48 : 0.44);
            final int bi = idx;
            barMs[idx] = miSampleSdf(swBar, h, (px, py) -> {
                double d;
                if ("deco".equals(fam) && "line".equals(sub)) {
                    d = Math.max(
                            sdRoundBox(px, py, x0, y0, x1, yBot, 2.8),
                            -sdRoundBox(px, py, x0 + 2.0, y0 + 2.0, x1 - 2.0, yBot - 2.0, 1.0)
                    );
                } else if ("deco".equals(fam) && "origami".equals(sub)) {
                    d = sdChamferBox(px, py, x0, y0, x1, yBot, 2.8);
                } else {
                    d = miBoxSdf(fam, sub, px, py, x0, y0, x1, yBot, rBar);
                }
                if ("sketch".equals(sub)) {
                    d += sketchWobble(px, py, bi * 1.1);
                }
                return d;
            }, fam, 3.0, x0 - 2.0, y0 - 2.0, x1 + 2.0, yBot + 2.0);
        }

        double[] allBars = new double[swBar * h];
        for (double[] bm : barMs) {
            allBars = miMaskUnion(allBars, bm);
        }

        for (int lvl = 0; lvl < 5; lvl++) {
            double[] hi = new double[swBar * h];
            double[] lo = new double[swBar * h];
            for (int idx = 0; idx < 4; idx++) {
                if (idx < lvl) {
                    hi = miMaskUnion(hi, barMs[idx]);
                } else {
                    lo = miMaskUnion(lo, barMs[idx]);
                }
            }
            miPutTriTwo(out, "stat_sys_signal_" + lvl, swBar, h, hi, lo);
        }

        // stat_sys_signal_null: 4 dim bars + top-left X
        final double nx = 16.5, ny = 16.0, nr = 6.2;
        double[] nullX = miSampleSdf(swBar, h, (px, py) -> Math.min(
                sdSegment(px, py, nx - nr, ny - nr, nx + nr, ny + nr) - 2.15,
                sdSegment(px, py, nx - nr, ny + nr, nx + nr, ny - nr) - 2.15
        ), fam, 2.0, 6.0, 6.0, 27.0, 27.0);
        miPutTriTwo(out, "stat_sys_signal_null", swBar, h, nullX, allBars);

        // stat_sys_signal_satellite_null (HyperOS 3–4 new): 4 dim bars + bottom-right cutout X
        final double sx = 43.0, sy = 39.5, sr = 6.2;
        double[] satCut = miSampleSdf(swBar, h, (px, py) -> Math.min(
                sdSegment(px, py, sx - sr, sy - sr, sx + sr, sy + sr) - 4.4,
                sdSegment(px, py, sx - sr, sy + sr, sx + sr, sy - sr) - 4.4
        ), fam, 2.0, 31.0, 28.0, 56.0, 51.0);
        double[] satX = miSampleSdf(swBar, h, (px, py) -> Math.min(
                sdSegment(px, py, sx - sr, sy - sr, sx + sr, sy + sr) - 2.15,
                sdSegment(px, py, sx - sr, sy + sr, sx + sr, sy - sr) - 2.15
        ), fam, 2.0, 33.0, 30.0, 54.0, 49.0);
        miPutTriTwo(out, "stat_sys_signal_satellite_null", swBar, h, satX, miMaskSub(allBars, satCut));

        // stat_sys_satellite_connected / disconnected (70x60)
        int satW = 70;
        double[] satM = miSampleSdf(satW, h, (px, py) -> {
            double u = (px - 21.0) * INV_SQRT2 + (py - 18.0) * INV_SQRT2;
            double v = -(px - 21.0) * INV_SQRT2 + (py - 18.0) * INV_SQRT2;
            return minOf(
                    sdRoundBox(u, v, -3.4, -5.2, 3.4, 5.2, 2.2),
                    sdRoundBox(u, v, -14.2, -3.4, -5.4, 3.4, 1.4),
                    sdRoundBox(u, v, 5.4, -3.4, 14.2, 3.4, 1.4),
                    sdSegment(u, v, -5.6, 0.0, 5.6, 0.0) - 1.3,
                    sdCircle(u, v, 0.0, 7.6, 2.2)
            );
        }, fam, 2.0, 4.0, 2.0, 40.0, 34.0);
        miPutTriMono(out, "stat_sys_satellite_connected", satW, h, satM, false);
        miPutTriMono(out, "stat_sys_satellite_disconnected", satW, h, satM, false, 92, 76, 102);

        // stat_sys_signal_vonr_vo5g (54x60, HyperOS 3–4 new)
        int voW = 54;
        double[] voBadge = miSampleSdf(voW, h, (px, py) -> miBoxSdf(fam, sub, px, py, 7.0, 10.0, 47.0, 50.0, 8.5),
                fam, 3.0, 5.0, 8.0, 49.0, 52.0);
        double[] voTxt = miSampleSdf(voW, h, (px, py) -> minOf(
                miCharV(px, py, 14.0, 15.0, 24.5, 27.5, 1.75),
                miCharO(px, py, 28.5, 18.0, 39.0, 27.5, 1.75),
                miChar5(px, py, 14.5, 32.0, 24.5, 44.5, 1.75),
                miCharG(px, py, 28.0, 32.0, 39.5, 44.5, 1.75)
        ), fam, 2.0, 11.0, 12.0, 43.0, 48.0);
        miPutTriMono(out, "stat_sys_signal_vonr_vo5g", voW, h, miMaskSub(voBadge, voTxt), false);

        // stat_sys_signal_vonr_hd_plus (75x60, HyperOS 3–4 new)
        int hdpW = 75;
        double[] hdpBadge = miSampleSdf(hdpW, h, (px, py) -> miBoxSdf(fam, sub, px, py, 7.0, 11.5, 68.0, 48.5, 10.0),
                fam, 3.0, 5.0, 9.0, 70.0, 51.0);
        double[] hdpTxt = miSampleSdf(hdpW, h, (px, py) -> minOf(
                miCharH(px, py, 15.5, 21.0, 27.5, 39.0, 2.05),
                miCharD(px, py, 33.0, 21.0, 45.5, 39.0, 2.05),
                miCharPlus(px, py, 56.5, 30.0, 6.2, 2.05)
        ), fam, 2.0, 12.0, 18.0, 65.0, 42.0);
        miPutTriMono(out, "stat_sys_signal_vonr_hd_plus", hdpW, h, miMaskSub(hdpBadge, hdpTxt), false);

        // stat_sys_speech_hd (57x60)
        int shdW = 57;
        double[] shdM = miSampleSdf(shdW, h, (px, py) -> minOf(
                sdRingArc(px, py, 28.5, 28.0, 15.0, 2.6, 1.08, false),
                miCharH(px, py, 11.5, 31.0, 24.5, 48.0, 2.2),
                miCharD(px, py, 31.0, 31.0, 44.5, 48.0, 2.2)
        ), fam, 2.0, 7.0, 9.0, 50.0, 51.0);
        miPutTriMono(out, "stat_sys_speech_hd", shdW, h, shdM, false);

        // stat_sys_vpn (75x60)
        int vpnW = 75;
        double[] vpnBadge = miSampleSdf(vpnW, h, (px, py) -> miBoxSdf(fam, sub, px, py, 7.0, 12.0, 68.0, 48.0, 10.0),
                fam, 3.0, 5.0, 10.0, 70.0, 50.0);
        double[] vpnTxt = miSampleSdf(vpnW, h, (px, py) -> minOf(
                miCharV(px, py, 14.5, 21.5, 26.5, 38.5, 1.95),
                miCharP(px, py, 32.0, 21.5, 43.0, 38.5, 1.95),
                miCharN(px, py, 48.5, 21.5, 59.5, 38.5, 1.95)
        ), fam, 2.0, 11.0, 18.0, 64.0, 42.0);
        miPutTriMono(out, "stat_sys_vpn", vpnW, h, miMaskSub(vpnBadge, vpnTxt), false);

        // stat_sys_signal_flightmode (63x60)
        int airW = 63;
        double acx = 31.5, acy = 30.0;
        double[][] plane = new double[][]{
                {acx, acy - 18.5}, {acx + 4.0, acy - 13.5}, {acx + 4.0, acy - 4.0}, {acx + 18.5, acy + 4.5},
                {acx + 18.5, acy + 8.5}, {acx + 4.0, acy + 4.0}, {acx + 4.0, acy + 12.2}, {acx + 9.2, acy + 15.8},
                {acx + 9.2, acy + 18.6}, {acx, acy + 16.2}, {acx - 9.2, acy + 18.6}, {acx - 9.2, acy + 15.8},
                {acx - 4.0, acy + 12.2}, {acx - 4.0, acy + 4.0}, {acx - 18.5, acy + 8.5}, {acx - 18.5, acy + 4.5},
                {acx - 4.0, acy - 4.0}, {acx - 4.0, acy - 13.5}
        };
        double[] airM = miSampleSdf(airW, h, (px, py) -> sdPoly(px, py, plane), fam, 3.0, 9.0, 9.0, 54.0, 51.0);
        miPutTriMono(out, "stat_sys_signal_flightmode", airW, h, airM, false);

        // stat_sys_no_sim (61x60)
        int nsW = 61;
        double[][] simPoly = new double[][]{
                {13.0, 11.5}, {38.0, 11.5}, {49.0, 22.5}, {49.0, 48.5}, {13.0, 48.5}
        };
        double[] simBody = miSampleSdf(nsW, h, (px, py) -> sdPoly(px, py, simPoly) - 2.2, fam, 3.0, 9.0, 9.0, 53.0, 52.0);
        double[] simX = miSampleSdf(nsW, h, (px, py) -> Math.min(
                sdSegment(px, py, 23.0, 24.0, 38.0, 39.0) - 2.2,
                sdSegment(px, py, 23.0, 39.0, 38.0, 24.0) - 2.2
        ), fam, 2.0, 19.0, 20.0, 42.0, 43.0);
        miPutTriMono(out, "stat_sys_no_sim", nsW, h, miMaskSub(simBody, simX), false);
    }

    private static double miBtSdf(double px, double py, double cx, double sw, String sub) {
        double cy = 30.0;
        double bw = 10.5;
        double d = minOf(
                sdSegment(px, py, cx - 1.0, cy - 18.0, cx - 1.0, cy + 18.0) - sw,
                sdSegment(px, py, cx - 1.0, cy - 18.0, cx + bw, cy - 8.4) - sw,
                sdSegment(px, py, cx + bw, cy - 8.4, cx - bw + 1.0, cy + 8.6) - sw,
                sdSegment(px, py, cx - 1.0, cy + 18.0, cx + bw, cy + 8.4) - sw,
                sdSegment(px, py, cx + bw, cy + 8.4, cx - bw + 1.0, cy - 8.6) - sw
        );
        return "sketch".equals(sub) ? d + sketchWobble(px, py, 0.7) : d;
    }

    private static void emitXiaomiCompanions(LinkedHashMap<String, byte[]> out, String fam, String sub) {
        int h = 60;
        final double sw = "soft".equals(fam) ? 2.45 : ("line".equals(sub) ? 1.85 : 2.15);

        // Bluetooth (45x60) & Connected (48x60)
        double[] btM = miSampleSdf(45, h, (px, py) -> miBtSdf(px, py, 22.5, sw, sub),
                fam, 3.0, 6.0, 8.0, 39.0, 52.0);
        miPutTriMono(out, "stat_sys_data_bluetooth", 45, h, btM, false);

        double[] btcM = miSampleSdf(48, h, (px, py) -> minOf(
                miBtSdf(px, py, 24.0, sw, sub),
                sdCircle(px, py, 7.5, 30.0, 3.0),
                sdCircle(px, py, 40.5, 30.0, 3.0)
        ), fam, 3.0, 3.0, 8.0, 45.0, 52.0);
        miPutTriMono(out, "stat_sys_data_bluetooth_connected", 48, h, btcM, false);

        // Quiet mode / DND (48x60)
        double[] moonM = miSampleSdf(48, h, (px, py) -> Math.max(
                sdCircle(px, py, 24.5, 30.5, 17.5),
                -sdCircle(px, py, 33.0, 22.0, 14.8)
        ), fam, 3.0, 5.0, 10.0, 44.0, 50.0);
        miPutTriMono(out, "stat_sys_quiet_mode", 48, h, moonM, false);

        // Alarm (54x60)
        final double acx = 27.0, acy = 31.5;
        double[] alarmM = miSampleSdf(54, h, (px, py) -> {
            double ring = ("origami".equals(sub) || "blackgold".equals(sub))
                    ? Math.abs(sdChamferBox(px, py, acx - 15.0, acy - 15.0, acx + 15.0, acy + 15.0, 7.5)) - sw
                    : Math.abs(sdCircle(px, py, acx, acy, 15.0)) - sw;
            return minOf(
                    ring,
                    sdSegment(px, py, acx, acy, acx, acy - 8.0) - sw * 0.9,
                    sdSegment(px, py, acx, acy, acx + 6.5, acy + 3.5) - sw * 0.9,
                    sdSegment(px, py, acx - 15.5, acy - 11.0, acx - 9.0, acy - 16.5) - sw,
                    sdSegment(px, py, acx + 15.5, acy - 11.0, acx + 9.0, acy - 16.5) - sw,
                    sdSegment(px, py, acx - 11.0, acy + 14.0, acx - 14.0, acy + 17.5) - sw * 0.9,
                    sdSegment(px, py, acx + 11.0, acy + 14.0, acx + 14.0, acy + 17.5) - sw * 0.9
            );
        }, fam, 3.0, 6.0, 8.0, 48.0, 52.0);
        miPutTriMono(out, "stat_sys_alarm", 54, h, alarmM, false);

        // Ringer silent (51x60)
        final double scx = 25.5, scy = 30.0;
        double[][] bellPoly = new double[][]{
                {scx, scy - 15.5}, {scx + 10.2, scy - 7.0}, {scx + 12.6, scy + 8.5}, {scx + 15.5, scy + 11.5},
                {scx - 15.5, scy + 11.5}, {scx - 12.6, scy + 8.5}, {scx - 10.2, scy - 7.0}
        };
        double[] bellM = miSampleSdf(51, h, (px, py) -> Math.min(
                "origami".equals(sub) ? sdPoly(px, py, bellPoly) : Math.abs(sdPoly(px, py, bellPoly)) - sw,
                sdCircle(px, py, scx, scy + 14.8, 3.8)
        ), fam, 3.0, 6.0, 8.0, 45.0, 52.0);
        double[] slashCut = miSampleSdf(51, h, (px, py) ->
                sdSegment(px, py, scx - 16.5, scy - 15.5, scx + 16.5, scy + 15.5) - (sw + 2.6),
                fam, 3.0, 5.0, 8.0, 46.0, 52.0);
        double[] slashM = miSampleSdf(51, h, (px, py) ->
                sdSegment(px, py, scx - 16.0, scy - 15.0, scx + 16.0, scy + 15.0) - sw,
                fam, 3.0, 5.0, 8.0, 46.0, 52.0);
        miPutTriMono(out, "stat_sys_ringer_silent", 51, h, miMaskUnion(miMaskSub(bellM, slashCut), slashM), false);

        // Ringer vibrate (63x60)
        final double vcx = 31.5, vcy = 30.0;
        double[] vibM = miSampleSdf(63, h, (px, py) -> minOf(
                Math.max(miBoxSdf(fam, sub, px, py, vcx - 9.5, vcy - 16.0, vcx + 9.5, vcy + 16.0, 3.6),
                        -miBoxSdf(fam, sub, px, py, vcx - 5.5, vcy - 12.0, vcx + 5.5, vcy + 12.0, 1.5)),
                sdSegment(px, py, vcx - 15.5, vcy - 8.5, vcx - 18.5, vcy - 2.8) - sw * 0.9,
                sdSegment(px, py, vcx - 18.5, vcy - 2.8, vcx - 15.5, vcy + 2.8) - sw * 0.9,
                sdSegment(px, py, vcx - 15.5, vcy + 2.8, vcx - 18.5, vcy + 8.5) - sw * 0.9,
                sdSegment(px, py, vcx + 15.5, vcy - 8.5, vcx + 18.5, vcy - 2.8) - sw * 0.9,
                sdSegment(px, py, vcx + 18.5, vcy - 2.8, vcx + 15.5, vcy + 2.8) - sw * 0.9,
                sdSegment(px, py, vcx + 15.5, vcy + 2.8, vcx + 18.5, vcy + 8.5) - sw * 0.9
        ), fam, 3.0, 8.0, 9.0, 55.0, 51.0);
        miPutTriMono(out, "stat_sys_ringer_vibrate", 63, h, vibM, false);

        // GPS pin (48x60)
        double[][] pinTri = new double[][]{{10.5, 29.0}, {37.5, 29.0}, {24.0, 50.5}};
        double[] gpsBody = miSampleSdf(48, h, (px, py) -> Math.min(
                sdCircle(px, py, 24.0, 23.5, 14.2),
                sdPoly(px, py, pinTri)
        ), fam, 3.0, 7.0, 7.0, 41.0, 53.0);
        double[] gpsHole = miSampleSdf(48, h, (px, py) -> sdCircle(px, py, 24.0, 23.5, 5.6),
                fam, 3.0, 16.0, 15.0, 32.0, 32.0);
        miPutTriMono(out, "stat_sys_gps_on", 48, h, miMaskSub(gpsBody, gpsHole), false);

        // Wired headset (without mic & with mic, 54x60)
        final double hcx = 27.0, hcy = 29.0;
        double[] hsBase = miSampleSdf(54, h, (px, py) -> minOf(
                sdRingArc(px, py, hcx, hcy, 15.2, sw, 1.57, false),
                miBoxSdf(fam, sub, px, py, hcx - 18.2, hcy - 0.5, hcx - 10.6, hcy + 13.5, 3.6),
                miBoxSdf(fam, sub, px, py, hcx + 10.6, hcy - 0.5, hcx + 18.2, hcy + 13.5, 3.6)
        ), fam, 3.0, 6.0, 9.0, 48.0, 48.0);
        double[] hsMic = miSampleSdf(54, h, (px, py) -> minOf(
                sdSegment(px, py, hcx + 14.4, hcy + 12.5, hcx + 8.0, hcy + 19.5) - sw * 0.85,
                sdSegment(px, py, hcx + 8.0, hcy + 19.5, hcx - 1.0, hcy + 19.5) - sw * 0.85,
                sdCircle(px, py, hcx - 2.2, hcy + 19.5, 3.0)
        ), fam, 3.0, 18.0, 36.0, 46.0, 54.0);
        miPutTriMono(out, "stat_sys_headset_without_mic", 54, h, hsBase, false);
        miPutTriMono(out, "stat_sys_headset", 54, h, miMaskUnion(hsBase, hsMic), false);

        // Wireless TWS earbuds pair (63x60)
        double[] twsM = miSampleSdf(63, h, (px, py) -> minOf(
                sdCircle(px, py, 19.0, 22.0, 8.8),
                miBoxSdf(fam, sub, px, py, 21.5, 22.0, 28.0, 48.0, 3.2),
                sdCircle(px, py, 44.0, 22.0, 8.8),
                miBoxSdf(fam, sub, px, py, 35.0, 22.0, 41.5, 48.0, 3.2)
        ), fam, 3.0, 7.0, 10.0, 56.0, 51.0);
        double[] twsCut = miSampleSdf(63, h, (px, py) -> Math.min(
                sdCircle(px, py, 16.0, 22.0, 2.8),
                sdCircle(px, py, 47.0, 22.0, 2.8)
        ), fam, 3.0, 10.0, 16.0, 53.0, 28.0);
        miPutTriMono(out, "stat_sys_wireless_headset", 63, h, miMaskSub(twsM, twsCut), false);
    }

    /**
     * Xiaomi HyperOS 3–4 (v17) full status-bar suite (166 PNGs, bare filenames).
     *
     * Callers place the same map into both {@code res/drawable-xxhdpi/} and
     * {@code nightmode/res/drawable-xxhdpi/} because HyperOS switches light/dark/tinted
     * status-bar states via filename suffixes ({@code ""} / {@code _darkmode} / {@code _tint}
     * for {@code stat_sys_*}; {@code ""} / {@code _dark} / {@code _tint} for batteries).
     */
    public static LinkedHashMap<String, byte[]> renderXiaomiStatusBarIcons(ThemeArchive.FullThemeMeta m) {
        String style = (m != null && m.style != null && !m.style.trim().isEmpty()) ? m.style : "toast";
        String fam = styleFamily(style);
        String sub = subStyle(style);
        LinkedHashMap<String, byte[]> out = new LinkedHashMap<>();
        emitXiaomiBatteries(out, fam, sub);
        emitXiaomiWifi(out, fam, sub);
        emitXiaomiSignalAndComm(out, fam, sub);
        emitXiaomiCompanions(out, fam, sub);
        return out;
    }
}
