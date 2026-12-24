package local.powerwatch;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads what DTEK's site says about one address, copied from there by a person: why there is no power, since when and
 * until when. Nothing is guessed: a time that can't be read is 0. No Android here, so test/CoreTest.java runs it on a PC.
 */
final class DtekCore {
    static final class Info {
        /** Why, as on the site; empty when it doesn't say. */
        final String reason;
        /** [emergency]: emergency outages; [noPlan]: the schedule isn't in force. */
        final boolean emergency, noPlan;
        final long from, to, updated;
        Info(String reason, boolean emergency, boolean noPlan, long from, long to, long updated) {
            this.reason = reason; this.emergency = emergency; this.noPlan = noPlan; this.from = from; this.to = to; this.updated = updated;
        }
    }

    private static final int F = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    /** Between a label and its time there may be a dash, a colon and "до", but no other words. */
    private static final String WHEN = "[\\s:\\-\\u2010-\\u2015]*(?:до\\s+)?(\\d{1,2}:\\d{2})[\\s,]+(\\d{1,2}\\.\\d{1,2}\\.\\d{4})(?!\\d)";
    private static final Pattern REASON = Pattern.compile("причина\\s*:\\s*(.+?)\\s*(?=\\n|час початку|орієнтовний час|дата оновлення|$)", F),
        FROM = Pattern.compile("час початку" + WHEN, F),
        TO = Pattern.compile("час відновлення(?:\\s+електроенергії)?" + WHEN, F),
        UPDATED = Pattern.compile("дата оновлення(?:\\s+інформації)?" + WHEN, F);

    /** What [text] says, or null when it doesn't say until when, or its times contradict each other. */
    static Info parse(String text) {
        String t = text.replaceAll("[\\u00a0\\u2007\\u202f\\t ]+", " ").replace("\r", "");
        long from = when(FROM, t), to = when(TO, t);
        if (to == 0 || from >= to) return null;
        Matcher m = REASON.matcher(t);
        String reason = m.find() ? m.group(1).trim() : "", low = t.toLowerCase(Locale.ROOT);
        if (reason.length() > 200) reason = reason.substring(0, 200).trim() + "\u2026";
        return new Info(reason, reason.toLowerCase(Locale.ROOT).contains("екстрен"),
            low.contains("без застосування графік") || low.matches("(?s).*графік[^.\\n]*не ді[ює].*"), from, to, when(UPDATED, t));
    }

    private static long when(Pattern p, String t) {
        Matcher m = p.matcher(t);
        if (!m.find()) return 0;
        SimpleDateFormat f = new SimpleDateFormat("H:mm d.M.yyyy", Locale.ROOT);
        f.setTimeZone(PlanCore.KYIV);
        f.setLenient(false);
        // The end of a day may be written as 24:00.
        boolean next = m.group(1).equals("24:00");
        try { return (next ? 86_400_000 : 0) + f.parse((next ? "0:00" : m.group(1)) + " " + m.group(2)).getTime(); } catch (ParseException e) { return 0; }
    }

    /** In Kyiv's time, by [pattern]. */
    static String show(long at, String pattern) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.ROOT);
        f.setTimeZone(PlanCore.KYIV);
        return f.format(new Date(at));
    }

    /** The same outage as the one told before, but with another time of return. */
    static boolean moved(long toldFrom, long toldTo, Info now) { return now.from != 0 && now.from == toldFrom && toldTo != 0 && now.to != toldTo; }
}
