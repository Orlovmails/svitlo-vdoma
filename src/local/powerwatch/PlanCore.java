package local.powerwatch;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** The published outage schedule, and what it says about an outage. No Android here, see test/CoreTest.java. */
final class PlanCore {
    /** The light may go out this much before its hour and still be the planned outage. */
    static final long EARLY = 3_600_000;
    static final TimeZone KYIV = TimeZone.getTimeZone("Europe/Kiev");

    /** One calendar day. Without [known] its hours can't be told; [emergency] is when that is because of emergency outages. */
    static final class Day {
        final long from, to; final boolean known, emergency;
        final List<long[]> off = new ArrayList<>();
        Day(long from, long to, boolean known, boolean emergency) { this.from = from; this.to = to; this.known = known; this.emergency = emergency; }
    }

    enum Say { RETURNS, RETURNS_OPEN, UNPLANNED, NEXT, NO_MORE, EMERGENCY }

    /** [at] is the hour to name; [lasts] is for how long after it, or 0 when the schedule doesn't reach that far. */
    static final class Line {
        final Say say; final long at, lasts;
        Line(Say say, long at, long lasts) { this.say = say; this.at = at; this.lasts = lasts; }
    }

    /** A wall clock time in Kyiv; 1440 minutes is the next midnight. [date] is 2026-12-19, whatever follows. */
    static long at(String date, int minutes) {
        Calendar c = Calendar.getInstance(KYIV, Locale.US);
        c.clear();
        c.set(Integer.parseInt(date.substring(0, 4)), Integer.parseInt(date.substring(5, 7)) - 1, Integer.parseInt(date.substring(8, 10)), minutes / 60, minutes % 60);
        return c.getTimeInMillis();
    }

    /** [fresh] over [old]; days that ended over a day ago go. A day missing from [fresh] stays as it was. */
    static List<Day> merge(List<Day> old, List<Day> fresh, long now) {
        java.util.TreeMap<Long, Day> m = new java.util.TreeMap<>();
        for (Day d : old) m.put(d.from, d);
        for (Day d : fresh) m.put(d.from, d);
        List<Day> l = new ArrayList<>();
        for (Day d : m.values()) if (d.to > now - 86_400_000) l.add(d);
        return l;
    }

    /** Sorted, with those that touch or overlap made one. */
    static List<int[]> join(List<int[]> off) {
        List<int[]> in = new ArrayList<>(off), l = new ArrayList<>();
        java.util.Collections.sort(in, (a, b) -> Integer.compare(a[0], b[0]));
        for (int[] o : in) {
            int[] last = l.isEmpty() ? null : l.get(l.size() - 1);
            if (last != null && o[0] <= last[1]) last[1] = Math.max(last[1], o[1]); else l.add(o.clone());
        }
        return l;
    }

    static Day day(List<Day> days, long at) {
        for (Day d : days) if (d.from <= at && at < d.to) return d;
        return null;
    }

    /** Until when the schedule is known without a gap, counting from [at]; 0 when it isn't known even then. */
    static long horizon(List<Day> days, long at) {
        long end = 0;
        for (Day d = day(days, at); d != null && d.known; d = day(days, end)) end = d.to;
        return end;
    }

    /** Outages that end after [at], up to [horizon]. One across midnight is one. */
    private static List<long[]> outages(List<Day> days, long at, long horizon) {
        List<long[]> l = new ArrayList<>();
        for (Day d : days) {
            if (!d.known || d.to > horizon) continue;
            for (long[] o : d.off) {
                long[] last = l.isEmpty() ? null : l.get(l.size() - 1);
                if (last != null && o[0] <= last[1]) last[1] = Math.max(last[1], o[1]);
                else if (o[1] > o[0]) l.add(o.clone());
            }
        }
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i)[1] <= at) l.remove(i);
        return l;
    }

    /** What to add to the message about the light going out or coming back at [at]; null when there is no schedule. */
    static Line line(List<Day> days, boolean lost, long at) {
        long horizon = horizon(days, at);
        if (horizon == 0) {
            Day d = day(days, at);
            return d != null && d.emergency ? new Line(Say.EMERGENCY, 0, 0) : null;
        }
        List<long[]> off = outages(days, at, horizon);
        if (lost) {
            if (off.isEmpty() || off.get(0)[0] > at + EARLY) return new Line(Say.UNPLANNED, 0, 0);
            long end = off.get(0)[1];
            if (end == horizon) return new Line(Say.RETURNS_OPEN, end, 0);
            return new Line(Say.RETURNS, end, off.size() > 1 ? off.get(1)[0] - end : 0);
        }
        for (long[] o : off) if (o[0] > at) return new Line(Say.NEXT, o[0], o[1] != horizon ? o[1] - o[0] : 0);
        return new Line(Say.NO_MORE, horizon, 0);
    }

    /** Which form a noun takes after [n] in Ukrainian and Russian: 0 for 1, 1 for 2 to 4, 2 for the rest. */
    static int plural(long n) {
        long ten = n % 10, hundred = n % 100;
        if (hundred >= 11 && hundred <= 14) return 2;
        return ten == 1 ? 0 : ten >= 2 && ten <= 4 ? 1 : 2;
    }

    /** In one line: Android's settings file adds spaces after a line break. */
    static String encode(List<Day> days) {
        StringBuilder b = new StringBuilder();
        for (Day d : days) {
            b.append(d.from).append(' ').append(d.to).append(' ').append(d.known ? "known" : d.emergency ? "emergency" : "unknown");
            for (long[] o : d.off) b.append(' ').append(o[0]).append('-').append(o[1]);
            b.append(';');
        }
        return b.toString();
    }

    static List<Day> decode(String s) {
        List<Day> l = new ArrayList<>();
        try {
            for (String line : s.split("[;\n]")) {
                line = line.trim();
                if (line.isEmpty()) continue;
                String[] p = line.split(" ");
                Day d = new Day(Long.parseLong(p[0]), Long.parseLong(p[1]), p[2].equals("known"), p[2].equals("emergency"));
                for (int i = 3; i < p.length; i++) {
                    String[] o = p[i].split("-");
                    d.off.add(new long[] {Long.parseLong(o[0]), Long.parseLong(o[1])});
                }
                l.add(d);
            }
        } catch (RuntimeException e) { return new ArrayList<>(); }
        return l;
    }

    /** "10-А" and "10 а" are the same house. */
    static String compact(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}/]+", ""); }
}
