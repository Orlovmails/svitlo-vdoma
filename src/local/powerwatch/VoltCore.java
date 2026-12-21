package local.powerwatch;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Watches the mains voltage, read about once a minute, and says when it has been wrong long enough and when it is
 * right again. No Android here, so test/CoreTest.java runs it on a PC. Times are wall clock milliseconds.
 */
final class VoltCore {
    /** Out of 230 V ± 10 % for 15 minutes; dangerous for 2; back between 210 and 250 for 10. */
    static final double LOW = 207, HIGH = 253, DANGER_LOW = 190, DANGER_HIGH = 260, OK_LOW = 210, OK_HIGH = 250;
    static final long WINDOW = 15 * 60_000, DANGER_AFTER = 2 * 60_000, CALM_AFTER = 10 * 60_000;
    /** How far back readings are kept beyond the window; for a span, a tenth of it may be missing. */
    private static final long SLACK = 60_000, EVERY = 2 * 60_000;

    enum Level { NORMAL, LOW, HIGH, DANGER_LOW, DANGER_HIGH }

    static final class Alarm {
        /** For a raise, the new level; for the end, the worst level there was. */
        final Level level;
        final boolean over;
        /** The voltage to name, the lowest and highest in the window, and the worst of the whole time. */
        final double volts, min, max, worst;
        /** When it began, and for the end how long it lasted. */
        final long since, lasted;
        Alarm(Level level, boolean over, double volts, double min, double max, double worst, long since, long lasted) {
            this.level = level; this.over = over; this.volts = volts; this.min = min; this.max = max; this.worst = worst; this.since = since; this.lasted = lasted;
        }
    }

    private final List<double[]> samples = new ArrayList<>();
    /** The level now, the worst level of this time, when it began and the worst voltage. */
    Level level = Level.NORMAL, top = Level.NORMAL;
    long since;
    double worst;

    static Level of(double v) {
        return v < DANGER_LOW ? Level.DANGER_LOW : v > DANGER_HIGH ? Level.DANGER_HIGH : v < LOW ? Level.LOW : v > HIGH ? Level.HIGH : Level.NORMAL;
    }
    private static boolean low(Level l) { return l == Level.LOW || l == Level.DANGER_LOW; }

    /** No light or no plug: the readings start over, and whatever was wrong is forgotten without a word. */
    void reset() { samples.clear(); level = top = Level.NORMAL; since = 0; worst = 0; }

    /** A reading [v] at [t]; an alarm to send, or null. */
    Alarm add(long t, double v) {
        samples.add(new double[] {t, v});
        while (!samples.isEmpty() && samples.get(0)[0] < t - WINDOW - SLACK) samples.remove(0);
        if (level != Level.NORMAL) worst = low(top) ? Math.min(worst, v) : Math.max(worst, v);
        long dl = run(t, Level.DANGER_LOW, DANGER_AFTER), dh = run(t, Level.DANGER_HIGH, DANGER_AFTER);
        if ((dl > 0 && level != Level.DANGER_LOW) || (dh > 0 && level != Level.DANGER_HIGH)) {
            Level n = dl > 0 ? Level.DANGER_LOW : Level.DANGER_HIGH;
            if (level == Level.NORMAL || low(level) != low(n)) { since = dl > 0 ? dl : dh; worst = v; }
            level = top = n;
            return new Alarm(n, false, average(dl > 0 ? dl : dh), 0, 0, worst, since, 0);
        }
        if (level == Level.NORMAL) {
            long l = run(t, Level.LOW, WINDOW), h = run(t, Level.HIGH, WINDOW);
            if (l == 0 && h == 0) return null;
            level = top = l > 0 ? Level.LOW : Level.HIGH;
            since = l > 0 ? l : h;
            double[] mm = range(since);
            worst = l > 0 ? mm[0] : mm[1];
            return new Alarm(level, false, average(since), mm[0], mm[1], worst, since, 0);
        }
        long calm = calm(t);
        if (calm == 0) {
            // From dangerous back to merely wrong: no message, the level follows.
            if (level == Level.DANGER_LOW && v >= DANGER_LOW) level = Level.LOW;
            if (level == Level.DANGER_HIGH && v <= DANGER_HIGH) level = Level.HIGH;
            return null;
        }
        Alarm a = new Alarm(top, true, average(calm), 0, 0, worst, since, calm - since);
        level = top = Level.NORMAL;
        return a;
    }

    /**
     * When the readings have been at [want] (or worse in the same direction) without a break for [span]: the first
     * of them. 0 when not so long. Too few readings in the span (missed minutes) don't count either.
     */
    private long run(long t, Level want, long span) {
        long first = 0;
        int n = 0;
        for (int i = samples.size() - 1; i >= 0; i--) {
            Level l = of(samples.get(i)[1]);
            boolean ok = want == Level.LOW ? low(l) : want == Level.HIGH ? l == Level.HIGH || l == Level.DANGER_HIGH : l == want;
            if (!ok) break;
            first = (long) samples.get(i)[0]; n++;
        }
        return n > 0 && t - first >= span - span / 10 && n >= span / EVERY ? first : 0;
    }

    /** The first reading of an unbroken run between 210 and 250 V of 10 minutes, or 0. */
    private long calm(long t) {
        long first = 0;
        int n = 0;
        for (int i = samples.size() - 1; i >= 0; i--) {
            double v = samples.get(i)[1];
            if (v < OK_LOW || v > OK_HIGH) break;
            first = (long) samples.get(i)[0]; n++;
        }
        return n > 0 && t - first >= CALM_AFTER - CALM_AFTER / 10 && n >= CALM_AFTER / EVERY ? first : 0;
    }

    private double average(long from) {
        double s = 0; int n = 0;
        for (double[] x : samples) if (x[0] >= from) { s += x[1]; n++; }
        return n == 0 ? 0 : s / n;
    }

    private double[] range(long from) {
        double lo = Double.MAX_VALUE, hi = 0;
        for (double[] x : samples) if (x[0] >= from) { lo = Math.min(lo, x[1]); hi = Math.max(hi, x[1]); }
        return new double[] {lo, hi};
    }

    /** For a restart of the app: the level, the worst level, since when and the worst voltage. */
    String save() { return String.format(Locale.ROOT, "%s %s %d %.1f", level, top, since, worst); }
    void load(String s) {
        String[] p = s.trim().split(" ");
        if (p.length != 4) return;
        try { level = Level.valueOf(p[0]); top = Level.valueOf(p[1]); since = Long.parseLong(p[2]); worst = Double.parseDouble(p[3]); }
        catch (RuntimeException e) { reset(); }
    }
}
