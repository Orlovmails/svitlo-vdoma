package local.powerwatch;

import android.content.Context;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/** The outage schedule of the group that was chosen. The last one is kept, so it also works while the site doesn't answer. */
final class Plan {
    /** The site isn't asked more often than this, nor after a failure than [RETRY]. */
    private static final long FRESH = 180_000, RETRY = 60_000, REGROUP = 86_400_000, SPARE = 3 * 3_600_000L;

    private final Context c;
    private final Store s;
    private long tried;

    Plan(Context c, Store s) { this.c = c; this.s = s; update(s); }

    static boolean set(Store s) { return !group(s).isEmpty(); }
    static String group(Store s) { return s.p.getString("group", ""); }
    private static List<PlanCore.Day> days(Store s) { return PlanCore.decode(s.p.getString("days", "")); }

    /** [path] leads to the address in the operator's directory, empty when the group was picked from the list; [place] is how to show it. */
    static void set(Store s, String operator, List<String> path, String place, String group) {
        s.p.edit().putString("op", operator).putString("path", android.text.TextUtils.join("|", path)).putString("place", place).putString("group", group)
            .putLong("groupAt", System.currentTimeMillis()).remove("days").remove("daysAt").remove("said").remove("moved").remove("mainAt").commit();
    }

    static void clear(Store s) {
        s.p.edit().remove("op").remove("path").remove("place").remove("group").remove("groupAt").remove("days").remove("daysAt").remove("said").remove("moved").remove("mainAt").commit();
    }

    /** Before 2.0 there was only Kyiv. */
    private static void update(Store s) {
        if (s.p.contains("op") || !s.p.contains("house")) return;
        s.p.edit().putString("op", "dtek-kem").putString("path", s.p.getLong("street", 0) + "|" + s.p.getLong("house", 0))
            .putString("place", s.p.getString("address", "")).remove("street").remove("house").remove("address").commit();
    }

    static Sources.Web web(Context c) { return new Http(c.getResources().openRawResource(R.raw.roots)); }

    // ---- The schedule.

    /** Asks the site unless it has just been asked. Blocks; a failure leaves what there was. */
    synchronized void refresh() {
        long now = System.currentTimeMillis(), up = android.os.SystemClock.elapsedRealtime();
        if (!set(s) || s.p.contains("daysAt") && tried != 0 && up - tried < RETRY) return;
        if (Math.abs(now - s.p.getLong("daysAt", 0)) < FRESH) return;
        tried = up;
        String op = s.p.getString("op", ""), path = s.p.getString("path", ""), group = group(s);
        try {
            Sources.Web web = web(c);
            // A house can be moved to another group.
            if (!path.isEmpty() && Math.abs(now - s.p.getLong("groupAt", 0)) > REGROUP) {
                String g = "";
                try { g = Places.group(op, Arrays.asList(path.split("\\|")), web); } catch (IOException e) { android.util.Log.w("PowerWatch", "address: " + e); }
                if (!same(op, path, group)) return;
                if (!g.isEmpty() && !g.equals(group)) {
                    s.log(now, c.getString(R.string.log_group, group, g));
                    s.p.edit().putString("group", g).putString("moved", c.getString(R.string.log_group, group, g)).remove("days").commit();
                    group = g;
                }
                s.p.edit().putLong("groupAt", now).commit();
            }
            Sources.Out out = Sources.read(op, group, path, now, web);
            TreeMap<String, PlanCore.Day> days = out.groups.get(group);
            if (days == null && !out.groups.isEmpty()) throw new IOException("no group " + group);
            // Another one may have been chosen meanwhile.
            if (!same(op, path, group)) return;
            List<PlanCore.Day> fresh = days == null ? new ArrayList<>() : new ArrayList<>(days.values());
            List<PlanCore.Day> had = days(s);
            if (!out.spare) s.p.edit().putLong("mainAt", now).commit();
            else if (Math.abs(now - s.p.getLong("mainAt", 0)) < SPARE) {
                // The spare source can lag behind, so for a while it only adds days: an old version must not look like a change.
                for (int i = fresh.size() - 1; i >= 0; i--) if (PlanCore.day(had, fresh.get(i).from) != null) fresh.remove(i);
                if (fresh.isEmpty()) return;
            }
            s.p.edit().putString("days", PlanCore.encode(PlanCore.merge(had, fresh, now))).putLong("daysAt", now).commit();
        } catch (IOException | RuntimeException e) { android.util.Log.w("PowerWatch", "schedule: " + e); }
    }

    private boolean same(String op, String path, String group) {
        return op.equals(s.p.getString("op", "")) && path.equals(s.p.getString("path", "")) && group.equals(group(s));
    }

    /**
     * How to begin the message about a new day or a change in the schedule, or null when there is nothing new. Each is returned once.
     * What there was when the schedule was chosen isn't news, only tomorrow is.
     */
    synchronized String news() {
        List<PlanCore.Day> days = days(s);
        if (!set(s) || days.isEmpty()) return null;
        long now = System.currentTimeMillis();
        String moved = s.p.getString("moved", "");
        List<PlanCore.Day> said;
        if (s.p.contains("said")) said = PlanCore.decode(s.p.getString("said", ""));
        else {
            PlanCore.Day today = PlanCore.day(days, now);
            said = today == null ? new ArrayList<>() : PlanCore.near(java.util.Collections.singletonList(today), now);
        }
        PlanCore.News n = PlanCore.news(days, said, now);
        List<PlanCore.Day> near = PlanCore.near(days, now);
        boolean first = !s.p.contains("said"), tell = n != PlanCore.News.NONE || !moved.isEmpty() && !near.isEmpty();
        if (first || tell) s.p.edit().putString("said", PlanCore.encode(PlanCore.merge(said, near, now))).commit();
        if (!tell) return null;
        s.p.edit().remove("moved").commit();
        if (!moved.isEmpty()) return moved;
        switch (n) {
            case EMERGENCY: return c.getString(R.string.news_emergency);
            case OVER: return c.getString(R.string.news_over);
            case CHANGED: return c.getString(R.string.news_changed);
            default: return "";
        }
    }

    /** The line for the message about the light going out or coming back at [at], or null. */
    String line(boolean lost, long at) {
        PlanCore.Line l = set(s) ? PlanCore.line(days(s), lost, at) : null;
        if (l == null) return null;
        switch (l.say) {
            case RETURNS: return c.getString(R.string.plan_returns, when(l.at)) + lasts(l.lasts);
            case RETURNS_OPEN: return c.getString(R.string.plan_returns_open, until(l.at));
            case UNPLANNED: return c.getString(R.string.plan_unplanned);
            case NEXT: return c.getString(R.string.plan_next, when(l.at)) + lasts(l.lasts);
            case NO_MORE: return c.getString(R.string.plan_no_more, until(l.at));
            default: return c.getString(R.string.plan_emergency);
        }
    }

    private String lasts(long ms) {
        if (ms <= 0) return "";
        long h = ms / 3_600_000, m = ms / 60_000 % 60;
        String t = h == 0 ? c.getString(R.string.plan_m, m) : m > 0 ? c.getString(R.string.plan_hm, h, m)
            : c.getString(new int[] {R.string.plan_h1, R.string.plan_h2, R.string.plan_h5}[PlanCore.plural(h)], h);
        return " " + c.getString(R.string.plan_lasts, t);
    }

    /** Midnight belongs to the day it ends. */
    private String when(long at) { return on(at, R.string.plan_at, R.string.plan_tomorrow, R.string.plan_date); }
    private String until(long at) { return on(at, R.string.till_today, R.string.till_tomorrow, R.string.till_date); }

    private String on(long at, int today, int tomorrow, int other) {
        String day = date(at - 1), now = date(System.currentTimeMillis()), next = date(System.currentTimeMillis() + 86_400_000);
        return c.getString(day.equals(now) ? today : day.equals(next) ? tomorrow : other, time(at), day);
    }

    /** "вул. Хрещатик, 22, черга 1.1" or "Львівобленерго, черга 1.1". */
    private String name(Store s) {
        Sources.Operator o = Sources.operator(s.p.getString("op", ""));
        String place = s.p.getString("place", "");
        return c.getString(R.string.got_group, !place.isEmpty() ? place : o == null ? "" : o.name, group(s));
    }

    /** For the screen: the group, today, tomorrow and when the site was last read. */
    String summary() {
        if (!set(s)) return "";
        List<PlanCore.Day> days = days(s);
        long now = System.currentTimeMillis(), at = s.p.getLong("daysAt", 0);
        PlanCore.Day today = PlanCore.day(days, now);
        String t = c.getString(R.string.sum_group, name(s)) + "\n" + c.getString(R.string.sum_today, hours(today)) + "\n"
            + c.getString(R.string.sum_tomorrow, hours(PlanCore.day(days, today != null ? today.to : now + 86_400_000)));
        return at == 0 ? t : t + "\n" + c.getString(R.string.sum_updated, (date(at).equals(date(now)) ? "" : date(at) + " ") + time(at));
    }

    /** For a message: the group, today and tomorrow with their dates, and when the site was last read. */
    String message() {
        if (!set(s)) return "";
        List<PlanCore.Day> days = days(s);
        long now = System.currentTimeMillis(), at = s.p.getLong("daysAt", 0);
        PlanCore.Day today = PlanCore.day(days, now);
        long next = today != null ? today.to : PlanCore.midnight(now) + 36 * 3_600_000L;
        String t = c.getString(R.string.sum_group, name(s))
            + "\n\n" + c.getString(R.string.day_today, date(now)) + "\n" + hours(today)
            + "\n\n" + c.getString(R.string.day_tomorrow, date(next)) + "\n" + hours(PlanCore.day(days, next));
        return at == 0 ? t : t + "\n\n" + c.getString(R.string.checked, date(at), time(at));
    }

    private String hours(PlanCore.Day d) {
        if (d == null) return c.getString(R.string.sum_none);
        if (!d.known) return c.getString(d.emergency ? R.string.sum_emergency : R.string.sum_unknown);
        if (d.off.isEmpty()) return c.getString(R.string.sum_no_outages);
        StringBuilder b = new StringBuilder();
        for (long[] o : d.off) b.append(b.length() == 0 ? "" : ", ").append(time(o[0])).append("\u2013").append(o[1] == d.to ? "24:00" : time(o[1]));
        return b.toString();
    }

    private static String time(long at) { return format("HH:mm", at); }
    private static String date(long at) { return format("dd.MM", at); }
    private static String format(String f, long at) {
        SimpleDateFormat x = new SimpleDateFormat(f, Locale.US);
        x.setTimeZone(PlanCore.KYIV);
        return x.format(new Date(at));
    }
}
