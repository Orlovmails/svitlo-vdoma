package local.powerwatch;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the schedules that operators publish as pictures: by the colour of the cells, and the digits by samples. A picture that
 * isn't laid out as expected fails. After ukraine-energy-monitor (MIT, see THIRD_PARTY.md).
 */
final class Pics {
    static final class Pic {
        final int w, h;
        /** Rows of 0xRRGGBB, with white behind what is transparent. */
        final int[] px;
        Pic(int w, int h, int[] px) { this.w = w; this.h = h; this.px = px; }
        int at(int x, int y) { return px[y * w + x] & 0xFFFFFF; }
        int grey(int x, int y) { return Pics.grey(px[y * w + x]); }
    }

    /** The day, when the picture itself says it, and the outages of the 12 groups in minutes; null for one that can't be read. */
    static final class Table {
        final String date; final List<List<int[]>> off;
        Table(String date, List<List<int[]>> off) { this.date = date; this.off = off; }
    }

    private static int grey(int c) { return ((c >> 16 & 255) * 19595 + (c >> 8 & 255) * 38470 + (c & 255) * 7471 + 0x8000) >> 16; }
    private static boolean near(int a, int b, int by) {
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) <= by && Math.abs((a >> 8 & 255) - (b >> 8 & 255)) <= by && Math.abs((a & 255) - (b & 255)) <= by;
    }

    private interface Flag { boolean at(int i); }

    /** [start, end) of every run of true ones. */
    private static List<int[]> runs(int from, int to, Flag f) {
        List<int[]> l = new ArrayList<>();
        int start = -1;
        for (int i = from; i <= to; i++) {
            boolean on = i < to && f.at(i);
            if (on && start < 0) start = i;
            else if (!on && start >= 0) { l.add(new int[] {start, i}); start = -1; }
        }
        return l;
    }

    private static void even(List<int[]> spans, int smallest, int by) throws IOException {
        int min = Integer.MAX_VALUE, max = 0;
        for (int[] s : spans) { min = Math.min(min, s[1] - s[0]); max = Math.max(max, s[1] - s[0]); }
        if (min < smallest || max - min > by) throw new IOException("an uneven table");
    }

    /** The colour of at least [share] of the box, or -1. */
    private static int fill(Pic p, int x0, int y0, int x1, int y1, double share) {
        int c = -1, n = 0, same = 0;
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) { int v = p.at(x, y); if (n == 0) { c = v; n = 1; } else n += v == c ? 1 : -1; }
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) if (p.at(x, y) == c) same++;
        return c >= 0 && same >= share * (x1 - x0) * (y1 - y0) ? c : -1;
    }

    /** Minutes from half hours: 1 is without power, -1 unreadable. */
    private static List<int[]> halves(int[] s) {
        List<int[]> off = new ArrayList<>();
        for (int i = 0; i < s.length; i++) {
            if (s[i] < 0) return null;
            if (s[i] == 1) off.add(new int[] {i * 30, i * 30 + 30});
        }
        return off;
    }

    // ---- Volyn: two grids, 00-12 and 12-24, 24 half hours each.

    private static final int V_ON = 0xB9C8D7, V_OFF = 0x446E9B;

    static Table volyn(Pic p) throws IOException {
        if (p.w != 1750 || p.h != 2250) throw new IOException("a picture of another size");
        int[] counts = new int[p.w];
        int most = 0;
        for (int x = 0; x < p.w; x++) { for (int y = 0; y < p.h; y++) if (p.grey(x, y) < 236) counts[x]++; most = Math.max(most, counts[x]); }
        int half = most / 2;
        List<int[]> cols = runs(0, p.w, x -> counts[x] > half);
        if (cols.size() != 26) throw new IOException("the table has other columns");
        int label = cols.get(1)[0] + 3;
        List<int[]> times = cols.subList(2, 26);
        even(times, 30, 4);
        List<int[]> bands = runs(0, p.h, y -> {
            if (p.grey(label, y) >= 236) return false;
            for (int[] c : times) if (p.grey(c[0] + 3, y) >= 236) return false;
            return true;
        });
        if (bands.size() != 26) throw new IOException("the table has other rows");
        int[][] s = new int[12][48];
        for (int g = 0; g < 2; g++) {
            int[] head = bands.get(g * 13);
            List<int[]> rows = bands.subList(g * 13 + 1, g * 13 + 13);
            even(rows, 30, 4);
            for (int[] c : times) if (!near(p.at(c[0] + 3, (head[0] + head[1]) / 2), V_OFF, 24)) throw new IOException("the table has other colours");
            for (int r = 0; r < 12; r++) {
                int[] y = rows.get(r);
                if (!near(p.at(label, (y[0] + y[1]) / 2), V_ON, 24)) throw new IOException("the table has other colours");
                for (int i = 0; i < 24; i++) {
                    int c = fill(p, times.get(i)[0] + 6, y[0] + 6, times.get(i)[1] - 6, y[1] - 6, 0.9);
                    s[r][g * 24 + i] = c < 0 ? -1 : near(c, V_ON, 24) ? 0 : near(c, V_OFF, 24) ? 1 : -1;
                }
            }
        }
        List<List<int[]>> off = new ArrayList<>();
        for (int[] r : s) off.add(halves(r));
        return new Table("", off);
    }

    // ---- Zakarpattia: one grid, a colour for each queue, the day in the title.

    private static List<int[]> between(List<int[]> lines) {
        List<int[]> l = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) if (lines.get(i)[0] - lines.get(i - 1)[1] >= 8) l.add(new int[] {lines.get(i - 1)[1], lines.get(i)[0]});
        return l;
    }

    static Table zakarpattia(Pic p) throws IOException {
        if (p.w < 1000 || p.w > 3000 || p.h < 260 || p.h > 1000) throw new IOException("a picture of another size");
        List<int[]> cols = between(runs(0, p.w, x -> { int n = 0; for (int y = 0; y < p.h; y++) if (p.grey(x, y) < 64) n++; return n > 0.6 * p.h; }));
        if (cols.size() != 26) throw new IOException("the table has other columns");
        int[] label = cols.get(1);
        List<int[]> hours = cols.subList(2, 26);
        even(hours, 20, Math.max(3, (hours.get(0)[1] - hours.get(0)[0]) / 10));
        int left = hours.get(0)[0], right = hours.get(23)[1];
        List<int[]> bands = between(runs(0, p.h, y -> { int n = 0; for (int x = left; x < right; x++) if (p.grey(x, y) < 64) n++; return n > 0.6 * (right - left); }));
        List<int[]> rows = new ArrayList<>();
        List<Integer> colours = new ArrayList<>();
        int first = -1;
        for (int i = 0; i < bands.size(); i++) {
            int[] b = bands.get(i);
            int c = fill(p, label[0] + 3, b[0] + 3, label[1] - 3, b[1] - 3, 0.6);
            if (c < 0 || near(c, 0xFFFFFF, 24)) continue;
            if (first < 0) first = i;
            rows.add(b);
            colours.add(c);
        }
        if (rows.size() != 12 || first < 2 || bands.get(first + 11) != rows.get(11)) throw new IOException("the table has other rows");
        even(rows, 10, Math.max(3, (rows.get(0)[1] - rows.get(0)[0]) / 10));
        for (int i = 0; i < 12; i++) for (int k = i + 1; k < 12; k++) if (near(colours.get(i), colours.get(k), 24) != (i / 2 == k / 2)) throw new IOException("the table has other colours");
        List<List<int[]>> off = new ArrayList<>();
        for (int r = 0; r < 12; r++) {
            int[] s = new int[48], y = rows.get(r);
            for (int i = 0; i < 48; i++) {
                int[] h = hours.get(i / 2);
                int mid = (h[0] + h[1]) / 2, c = fill(p, (i % 2 == 0 ? h[0] : mid) + 3, y[0] + 3, (i % 2 == 0 ? mid : h[1]) - 3, y[1] - 3, 0.9);
                s[i] = c < 0 ? -1 : near(c, 0xFFFFFF, 24) ? 0 : near(c, colours.get(r), 24) ? 1 : -1;
            }
            off.add(halves(s));
        }
        return new Table(title(p, bands.get(first - 2), bands.get(first - 1), hours), off);
    }

    /** Grey values by rows. */
    private static final class Glyph {
        final int w, h; final int[][] v;
        Glyph(int[][] v) { this.v = v; h = v.length; w = v[0].length; }
        Glyph cut(int x0, int x1) { int[][] c = new int[h][]; for (int y = 0; y < h; y++) c[y] = Arrays.copyOfRange(v[y], x0, x1); return new Glyph(c); }
    }

    private static List<Glyph> glyphs(int[][] g) {
        List<Glyph> l = new ArrayList<>();
        for (int[] x : runs(0, g[0].length, x -> { for (int[] r : g) if (r[x] < 160) return true; return false; })) {
            int top = -1, bottom = 0;
            for (int y = 0; y < g.length; y++) for (int i = x[0]; i < x[1]; i++) if (g[y][i] < 160) { if (top < 0) top = y; bottom = y + 1; }
            l.add(new Glyph(Arrays.copyOfRange(g, top, bottom)).cut(x[0], x[1]));
        }
        return l;
    }

    /** Two digits that touch, cut where there is the least ink. */
    private static List<Glyph> split(List<Glyph> in, int width) {
        List<Glyph> l = new ArrayList<>();
        for (Glyph g : in) {
            if (g.w < 1.7 * width || g.w > 2.4 * width) { l.add(g); continue; }
            int cut = 0, least = Integer.MAX_VALUE;
            for (int x = g.w / 3; x < g.w - g.w / 3; x++) { int n = 0; for (int[] r : g.v) if (r[x] < 160) n++; if (n < least) { least = n; cut = x; } }
            l.add(g.cut(0, cut));
            l.add(g.cut(cut, g.w));
        }
        return l;
    }

    private static final int UP = 3;

    /** Ink as light on black with a pixel around, three times as large. */
    private static double[][] large(Glyph g) {
        int w = g.w + 2, h = g.h + 2;
        double[][] o = new double[h * UP][w * UP];
        for (int y = 0; y < h * UP; y++) for (int x = 0; x < w * UP; x++) {
            double cy = (y + 0.5) / UP - 0.5, cx = (x + 0.5) / UP - 0.5;
            int y0 = (int) Math.floor(cy), x0 = (int) Math.floor(cx);
            double fy = cy - y0, fx = cx - x0;
            o[y][x] = (ink(g, x0, y0) * (1 - fx) + ink(g, x0 + 1, y0) * fx) * (1 - fy) + (ink(g, x0, y0 + 1) * (1 - fx) + ink(g, x0 + 1, y0 + 1) * fx) * fy;
        }
        return o;
    }
    private static int ink(Glyph g, int x, int y) { return x < 1 || y < 1 || x > g.w || y > g.h ? 0 : 255 - g.v[y - 1][x - 1]; }

    /** The share of the ink that differs at the best alignment, within a pixel. */
    private static double distance(double[][] a, double[][] b) {
        if (Math.abs(a.length - b.length) > UP || Math.abs(a[0].length - b[0].length) > UP) return 1;
        double ink = 1, best = 1;
        for (double[] r : a) for (double v : r) ink += v;
        for (double[] r : b) for (double v : r) ink += v;
        for (int dy = -UP; dy <= UP; dy++) for (int dx = -UP; dx <= UP; dx++) {
            double d = 0;
            for (int y = -UP; y < Math.max(a.length, b.length) + UP; y++) for (int x = -UP; x < Math.max(a[0].length, b[0].length) + UP; x++) d += Math.abs(get(a, y, x) - get(b, y - dy, x - dx));
            best = Math.min(best, d / ink);
        }
        return best;
    }
    private static double get(double[][] a, int y, int x) { return y < 0 || x < 0 || y >= a.length || x >= a[0].length ? 0 : a[y][x]; }

    /** The day in the title, with the digits of the header's "00:00", "01:00" and so on as samples. */
    private static String title(Pic p, int[] title, int[] head, List<int[]> hours) throws IOException {
        Map<Character, List<double[][]>> samples = new TreeMap<>();
        Glyph size = null;
        for (int h = 0; h < 24; h++) {
            int x0 = hours.get(h)[0] + 1, x1 = (hours.get(h)[0] + hours.get(h)[1]) / 2 - 1, y0 = head[0] + 1, y1 = head[1] - 1;
            // The labels read upwards: turned clockwise.
            int[][] g = new int[x1 - x0][y1 - y0];
            for (int y = 0; y < x1 - x0; y++) for (int x = 0; x < y1 - y0; x++) g[y][x] = p.grey(x0 + y, y1 - 1 - x);
            List<Glyph> l = glyphs(g);
            if (l.size() < 4) continue;
            if (size == null) size = l.get(l.size() - 1);
            l = split(l, size.w);
            if (l.size() != 5 || l.get(2).h > size.h * 0.9) continue;
            String text = h / 10 + "" + h % 10 + ":00";
            for (int i = 0; i < 5; i++) {
                if (i == 2) continue;
                List<double[][]> found = samples.get(text.charAt(i));
                if (found == null) samples.put(text.charAt(i), found = new ArrayList<>());
                if (found.size() < 4) found.add(large(l.get(i)));
            }
        }
        if (size == null || samples.size() != 10) throw new IOException("the header can't be read");
        int x0 = hours.get(0)[0], x1 = hours.get(23)[1];
        int[][] g = new int[title[1] - title[0] - 2][x1 - x0];
        for (int y = 0; y < g.length; y++) for (int x = 0; x < x1 - x0; x++) g[y][x] = p.grey(x0 + x, title[0] + 1 + y);
        List<Glyph> l = split(glyphs(g), size.w);
        StringBuilder kinds = new StringBuilder();
        for (Glyph x : l) kinds.append(Math.abs(x.h - size.h) <= 1 && x.w <= 1.4 * size.w ? 'd' : x.w <= size.w / 2.0 && x.h <= size.h / 3.0 ? '.' : '?');
        int at = kinds.indexOf("dd.dd.dddd");
        if (at < 0 || kinds.indexOf("dd.dd.dddd", at + 1) >= 0) throw new IOException("no date in the title");
        StringBuilder t = new StringBuilder();
        for (int i = at; i < at + 10; i++) {
            if (i == at + 2 || i == at + 5) continue;
            double[][] x = large(l.get(i));
            double best = 1, second = 1;
            char digit = '?';
            for (Map.Entry<Character, List<double[][]>> e : samples.entrySet()) {
                double d = 1;
                for (double[][] s : e.getValue()) d = Math.min(d, distance(x, s));
                if (d < best) { second = best; best = d; digit = e.getKey(); } else second = Math.min(second, d);
            }
            if (best > 0.08 || second - best < 0.05) throw new IOException("the date in the title can't be read");
            t.append(digit);
        }
        String date = Sources.date(t.substring(4), t.substring(2, 4), t.substring(0, 2));
        if (date.isEmpty()) throw new IOException("no such day in the title");
        return date;
    }

    // ---- Sumy: a row for each group with the hours as text in boxes.

    private static final int S_GREY = 0xF1F1F1, S_YELLOW = 0xFFF9CD;

    private static int darkest(int c) { return Math.min(c >> 16 & 255, Math.min(c >> 8 & 255, c & 255)); }

    static Table sumy(Pic p) throws IOException {
        if (p.w < 780 || (p.w - 780) % 272 != 0 || p.w > 1868 || p.h < 1300 || p.h >= 1900) throw new IOException("a picture of another size");
        List<int[]> lines = inner(runs(0, p.h, y -> { int n = 0; for (int x = 45; x < p.w - 45; x++) if (darkest(p.at(x, y)) >= 90) n++; return n >= 0.9 * (p.w - 90); }), p.h);
        if (lines.size() != 14) throw new IOException("the table has other rows");
        int top = lines.get(0)[1] + 2, bottom = lines.get(13)[0] - 2;
        List<int[]> down = inner(runs(0, p.w, x -> { int n = 0; for (int y = top; y < bottom; y++) if (darkest(p.at(x, y)) >= 90) n++; return n >= 0.9 * (bottom - top); }), p.w);
        if (down.size() != 3) throw new IOException("the table has other columns");
        int left = down.get(0)[0], sep = down.get(1)[1], right = down.get(2)[0], head = lines.get(1)[0] - lines.get(0)[1];
        if (left >= 60 || down.get(1)[0] <= 150 || down.get(1)[0] >= 230 || right <= p.w - 60 || head < 50 || head > 75) throw new IOException("the table has another shape");
        Matcher d = Pattern.compile("(\\d\\d)\\.(\\d\\d)\\.(\\d{4})").matcher(read(white(p, 140, 660, 40, lines.get(0)[0] - 8), "header"));
        String date = d.find() ? Sources.date(d.group(3), d.group(2), d.group(1)) : "";
        if (date.isEmpty()) throw new IOException("no date in the title");
        List<List<int[]>> off = new ArrayList<>();
        for (int i = 0; i < 12; i++) off.add(row(p, left, sep, right, lines.get(i + 1)[1], lines.get(i + 2)[0], Sources.SIX[i]));
        return new Table(date, off);
    }

    private static List<int[]> inner(List<int[]> l, int size) {
        List<int[]> o = new ArrayList<>();
        for (int[] r : l) if (r[0] > 0 && r[1] < size) o.add(r);
        return o;
    }

    private interface Ink { boolean at(int x, int y); }

    /** A character: its width, then bits by rows, bit x being pixel x. Null when the line has too many. */
    private static List<long[]> chars(int x0, int x1, int y0, int y1, Ink ink) {
        int[] line = null;
        for (int[] r : runs(y0, y1, y -> { for (int x = x0; x < x1; x++) if (ink.at(x, y)) return true; return false; })) if (line == null || r[1] - r[0] > line[1] - line[0]) line = r;
        if (line == null) return null;
        int top = line[0], bottom = line[1];
        List<long[]> l = new ArrayList<>();
        for (int[] c : runs(x0, x1, x -> { for (int y = top; y < bottom; y++) if (ink.at(x, y)) return true; return false; })) {
            long[] g = new long[bottom - top + 1];
            g[0] = c[1] - c[0];
            for (int y = top; y < bottom; y++) for (int x = c[0]; x < Math.min(c[1], c[0] + 60); x++) if (ink.at(x, y)) g[y - top + 1] |= 1L << (x - c[0]);
            l.add(g);
            if (l.size() > 24) return null;
        }
        return l;
    }

    private static List<long[]> white(Pic p, int x0, int x1, int y0, int y1) { return chars(x0, x1, y0, y1, (x, y) -> darkest(p.at(x, y)) >= 160); }

    private static String read(List<long[]> l, String font) {
        StringBuilder b = new StringBuilder();
        if (l != null) for (long[] g : l) b.append(match(g, font));
        return b.toString();
    }

    private static char match(long[] g, String font) {
        boolean shifts = font.equals("header") || font.equals("label");
        int ink = 0;
        for (int i = 1; i < g.length; i++) ink += Long.bitCount(g[i]);
        Map<Character, Integer> best = new TreeMap<>();
        for (SumyFont.Sample t : SumyFont.samples(font)) {
            if (Math.abs(t.rows[0] - g[0]) > 2 || Math.abs(t.rows.length - g.length) > (shifts ? 1 : 0)) continue;
            int d = apart(g, t.rows, shifts ? 1 : 0);
            Integer was = best.get(t.c);
            if (was == null || d < was) best.put(t.c, d);
        }
        char c = '?';
        int first = Integer.MAX_VALUE, second = Integer.MAX_VALUE;
        for (Map.Entry<Character, Integer> e : best.entrySet()) {
            int d = e.getValue();
            if (d < first) { second = first; first = d; c = e.getKey(); } else second = Math.min(second, d);
        }
        return first > Math.max(3, ink / 3) || second != Integer.MAX_VALUE && second < 2 * first + 8 ? '?' : c;
    }

    private static int apart(long[] a, long[] b, int shift) {
        int best = Integer.MAX_VALUE, ha = a.length - 1, hb = b.length - 1;
        for (int dy = -shift; dy <= shift; dy++) for (int dx = -1; dx <= 1; dx++) {
            int n = 0;
            for (int y = Math.min(0, dy); y < Math.max(ha, hb - dy); y++) {
                long u = y >= 0 && y < ha ? a[y + 1] : 0, v = y + dy >= 0 && y + dy < hb ? b[y + dy + 1] : 0;
                n += Long.bitCount(u << Math.max(dx, 0) ^ v << Math.max(-dx, 0));
            }
            best = Math.min(best, n);
        }
        return best;
    }

    private static final Pattern S_TIME = Pattern.compile("(\\d\\d):(\\d\\d)-(\\d\\d):(\\d\\d)"), S_LENGTH = Pattern.compile("(\\d{1,2})год\\.(\\d\\d)хв\\.");

    /** The outages of a row, or null if anything in it isn't as it should be. */
    private static List<int[]> row(Pic p, int left, int sep, int right, int y0, int y1, String group) {
        int height = y1 - y0;
        boolean dash = height >= 80 && height <= 100, box = height >= 115 && height <= 140;
        if (!dash && !box || !read(white(p, left + 4, sep - 4, y0 + 4, Math.min(y1, y0 + 80) - 4), "label").equals(group)) return null;
        List<int[]> boxes = boxes(p, sep, right, y0, y1);
        if (boxes == null) return null;
        List<int[]> off = new ArrayList<>();
        if (boxes.isEmpty()) return dash && dash(p, sep, y0) ? off : null;
        if (!box || another(p, sep, right, y0, y1, boxes.size())) return null;
        int last = 0;
        for (int[] b : boxes) {
            int[] t = hours(p, b);
            if (t == null || t[0] < last) return null;
            last = t[1];
            off.add(t);
        }
        return off;
    }

    /** x0, y0, x1, y1 and the colour of every box, 238 by 109 pixels one each 272; null when something box-coloured isn't one. */
    private static List<int[]> boxes(Pic p, int sep, int right, int y0, int y1) {
        int from = sep + 1, to = right - 1;
        TreeMap<Integer, Integer> starts = new TreeMap<>();
        for (int y = y0 + 2; y < y1 - 2; y += 3) for (int colour : new int[] {S_GREY, S_YELLOW}) {
            int row = y;
            for (int[] r : runs(from, to, x -> near(p.at(x, row), colour, 3))) {
                if (r[1] - r[0] < 120) continue;
                if (!starts.containsKey(r[0])) starts.put(r[0], colour);
                if (r[1] - r[0] < 235) starts.put(r[0], -1);
            }
        }
        List<int[]> l = new ArrayList<>();
        for (Map.Entry<Integer, Integer> e : starts.entrySet()) {
            int x = e.getKey(), colour = e.getValue();
            boolean inside = false;
            for (int[] b : l) inside |= b[0] <= x && x < b[2];
            if (inside) continue;
            if (colour < 0) return null;
            int[] span = null;
            for (int[] r : runs(y0, y1, y -> near(p.at(x + 12, y), colour, 3))) {
                if (r[1] - r[0] <= 20) continue;
                if (span != null) return null;
                span = r;
            }
            if (span == null) return null;
            int end = x + 1;
            while (end < to && near(p.at(end, (span[0] + span[1]) / 2), colour, 3)) end++;
            l.add(new int[] {x, span[0], end, span[1], colour});
        }
        for (int i = 0; i < l.size(); i++) {
            int[] b = l.get(i);
            int w = b[2] - b[0], h = b[3] - b[1];
            if (Math.abs(b[0] - sep - 10 - i * 272) > 3 || w < 235 || w > 241 || h < 104 || h > 114) return null;
        }
        return l.size() > 6 ? null : l;
    }

    /** Whether an even patch, a box of a colour that isn't known, follows the last box. */
    private static boolean another(Pic p, int sep, int right, int y0, int y1, int count) {
        int x = sep + 10 + count * 272, y = y0 + (y1 - y0 - 104) / 2, first = -1;
        if (x + 241 >= right) return false;
        int[] lo = {255, 255, 255}, hi = {0, 0, 0};
        for (int dx : new int[] {12, 120, 226}) for (int dy : new int[] {6, 58, 100}) {
            int c = p.at(x + dx, y + dy);
            if (first < 0) first = c;
            for (int i = 0; i < 3; i++) { int v = c >> (16 - 8 * i) & 255; lo[i] = Math.min(lo[i], v); hi[i] = Math.max(hi[i], v); }
        }
        for (int i = 0; i < 3; i++) if (hi[i] - lo[i] > 8) return false;
        return (first >> 16 & 255) >= 80 || grey(first) >= 60;
    }

    /** The "\u2014" of a row without outages. */
    private static boolean dash(Pic p, int sep, int y0) {
        for (int y = y0 + 15; y < y0 + 60; y++) {
            int most = 0, row = y;
            for (int[] r : runs(sep + 4, sep + 60, x -> p.grey(x, row) - p.grey(x, row - 3) >= 30)) most = Math.max(most, r[1] - r[0]);
            if (most >= 20 && most <= 40) return true;
        }
        return false;
    }

    /** The interval in a box, when the length written under it agrees. */
    private static int[] hours(Pic p, int[] b) {
        int x0 = b[0] + 12, y0 = b[1] + 4, x1 = b[2] - 12, y1 = b[3] - 4, fill = grey(b[4]);
        List<int[]> lines = runs(y0, y1, y -> { for (int x = x0; x < x1; x++) if (p.grey(x, y) <= fill - 40) return true; return false; });
        if (lines.size() != 2) return null;
        String[] text = new String[2];
        for (int i = 0; i < 2; i++) {
            int[] l = lines.get(i);
            if (l[1] - l[0] < 18 || l[1] - l[0] > 30) return null;
            int level = i == 0 ? fill / 2 : (fill + 102) / 2;
            text[i] = read(chars(x0, x1, Math.max(y0, l[0] - 1), Math.min(y1, l[1] + 1), (x, y) -> p.grey(x, y) <= level), i == 0 ? "time" : "length");
        }
        Matcher t = S_TIME.matcher(text[0]), n = S_LENGTH.matcher(text[1]);
        if (!t.matches() || !n.matches()) return null;
        int h1 = Integer.parseInt(t.group(1)), m1 = Integer.parseInt(t.group(2)), h2 = Integer.parseInt(t.group(3)), m2 = Integer.parseInt(t.group(4));
        int from = h1 * 60 + m1, to = h2 * 60 + m2;
        if (to == 0) to = 1440;
        if (m1 > 59 || m2 > 59 || from >= to || to > 1440 || to - from != Integer.parseInt(n.group(1)) * 60 + Integer.parseInt(n.group(2))) return null;
        return new int[] {from, to};
    }
}
