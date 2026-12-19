package local.powerwatch;

/**
 * Decides when to push Wi-Fi back on. No Android here, so test/CoreTest.java runs it on a PC.
 * Android reconnects by itself as a rule; this is for when it doesn't. The router can be without power for
 * hours, so the pushes get rarer with time.
 */
final class WifiCore {
    static final long FIRST = 60_000, AGAIN = 60_000, RESTART_FIRST = 5 * 60_000, RESTART_AGAIN = 15 * 60_000;

    enum Action { NONE, ENABLE, RECONNECT, RESTART }

    private long lostAt = -1, pushedAt, restartedAt;

    /** [works] is whether Wi-Fi is connected and the router answers, [enabled] whether Wi-Fi is switched on. */
    Action step(long now, boolean works, boolean enabled) {
        if (works) { lostAt = -1; return Action.NONE; }
        if (lostAt < 0) { lostAt = pushedAt = restartedAt = now; return Action.NONE; }
        if (now - lostAt < FIRST || now - pushedAt < AGAIN) return Action.NONE;
        pushedAt = now;
        if (!enabled) return Action.ENABLE;
        if (now - restartedAt < (restartedAt == lostAt ? RESTART_FIRST : RESTART_AGAIN)) return Action.RECONNECT;
        restartedAt = now;
        return Action.RESTART;
    }

    /** How long Wi-Fi has been gone, or 0. */
    long gone(long now) { return lostAt < 0 ? 0 : now - lostAt; }
}
