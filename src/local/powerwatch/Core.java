package local.powerwatch;

/**
 * Decides when the mains went out and came back. No Android here, so test/CoreTest.java runs it on a PC.
 * A charger connected to a wall socket means the mains is on, whether or not the battery is taking any current.
 * Times are milliseconds since boot, so a clock set late does not matter; the caller turns them into dates.
 */
final class Core {
    static final long LOST_AFTER = 20_000, BACK_AFTER = 10_000;
    static final int MISSES = 3, ANSWERS = 2;

    /** FAULT: the charger is gone but the smart plug answers, so the mains is on; FIXED: the charger is back. */
    enum Kind { LOST, BACK, FAULT, FIXED }

    static final class Event {
        final Kind kind; final long at;
        Event(Kind kind, long at) { this.kind = kind; this.at = at; }
    }

    /** Whether the mains is on, as last reported. */
    boolean on;
    /** The bot's own charger fails: until it is back, the plug tells whether the mains is on. */
    boolean fault;
    private int misses, answers;
    private long firstMiss, firstAnswer;
    /** The last moment the watch was paused, or 0. */
    private long held;

    Core(boolean on) { this.on = on; }
    Core(boolean on, boolean fault) { this.on = on; this.fault = fault; }

    /** Called instead of [step] while paused: nothing is reported, and a check that was under way starts over. */
    void hold(long now) { held = now; misses = answers = 0; }

    /**
     * Whether a pause set to end at [until] still holds. 0 is no pause, Long.MAX_VALUE is one without an end.
     * One that would last longer than [longest] means the clock was set back, so it no longer counts.
     */
    static boolean paused(long until, long now, long longest) {
        return until == Long.MAX_VALUE || until > now && until - now <= longest;
    }

    /**
     * Called every few seconds. [since] is when the charger was connected or disconnected. [computer] is whether the
     * power comes from a computer's USB port: a laptop has a battery of its own, so there only the smart plug counts.
     * [plug] is whether the plug answers, or null when that can't be known.
     */
    Event step(long now, boolean charger, long since, boolean computer, Boolean plug) {
        if (charger && computer) return byPlug(now, plug);
        if (fault) {
            if (!charger) return byPlug(now, plug);
            misses = answers = 0;
            if (now - Math.max(since, held) < BACK_AFTER) return null;
            fault = false;
            if (on) return new Event(Kind.FIXED, since);
            on = true;
            return new Event(Kind.BACK, since);
        }
        misses = answers = 0;
        // After a pause the wait starts anew: there is time to put the charger back.
        if (charger == on || now - Math.max(since, held) < (charger ? BACK_AFTER : held > 0 && since <= held ? LOST_AFTER * 3 : LOST_AFTER)) return null;
        if (!charger && Boolean.TRUE.equals(plug)) { fault = true; return new Event(Kind.FAULT, since); }
        on = charger;
        return new Event(on ? Kind.BACK : Kind.LOST, since);
    }

    private Event byPlug(long now, Boolean plug) {
        if (plug == null || plug == on) { misses = answers = 0; return null; }
        if (on) {
            if (misses++ == 0) firstMiss = now;
            if (misses < MISSES) return null;
            on = false; misses = 0;
            return new Event(Kind.LOST, firstMiss);
        }
        if (answers++ == 0) firstAnswer = now;
        if (answers < ANSWERS) return null;
        on = true; answers = 0;
        return new Event(Kind.BACK, firstAnswer);
    }

    /** How long the spans cover of [from, to), overlaps counted once. */
    static long covered(java.util.List<long[]> spans, long from, long to) {
        java.util.List<long[]> l = new java.util.ArrayList<>();
        for (long[] x : spans) if (Math.min(x[1], to) > Math.max(x[0], from)) l.add(new long[] {Math.max(x[0], from), Math.min(x[1], to)});
        java.util.Collections.sort(l, (x, y) -> Long.compare(x[0], y[0]));   // List.sort needs Android 7
        long sum = 0, end = from;
        for (long[] x : l) { if (x[1] > end) { sum += x[1] - Math.max(x[0], end); end = x[1]; } }
        return sum;
    }

    /**
     * A day so far, from [from] to [to]: how many outages began in it, how long the light was off, and how long nobody
     * watched ([gaps]: pauses, the bot switched off) apart from the time it was off.
     */
    static long[] day(java.util.List<long[]> off, java.util.List<long[]> gaps, long from, long to) {
        long n = 0;
        for (long[] x : off) if (x[0] >= from && x[0] < to) n++;
        java.util.List<long[]> all = new java.util.ArrayList<>(off);
        all.addAll(gaps);
        long dark = covered(off, from, to);
        return new long[] {n, dark, covered(all, from, to) - dark};
    }

    /** "4:33" style parts of a duration: days, hours, minutes, seconds. */
    static long[] parts(long ms) {
        long s = Math.max(0, ms) / 1000;
        return new long[] {s / 86400, s / 3600 % 24, s / 60 % 60, s % 60};
    }

    /** An IPv4 address or host name safe to hand to ping, or null. */
    static String cleanHost(String s) {
        s = s.trim();
        return s.matches("[A-Za-z0-9]([A-Za-z0-9.-]{0,252}[A-Za-z0-9])?") ? s : null;
    }

    static boolean validToken(String s) { return s.matches("[0-9]{5,20}:[A-Za-z0-9_-]{20,100}"); }
}
