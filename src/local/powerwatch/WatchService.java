package local.powerwatch;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** Watches the charger and the smart plug all the time, and sends what happened. */
public class WatchService extends Service {
    private static final int EVERY_S = 10, PLAN_EVERY_S = 600;
    static volatile WatchService current;

    private final ScheduledExecutorService watcher = Executors.newSingleThreadScheduledExecutor();
    private final ScheduledExecutorService sender = Executors.newSingleThreadScheduledExecutor();
    private final ScheduledExecutorService planner = Executors.newSingleThreadScheduledExecutor();
    private ScheduledFuture<?> nextSend;
    private PowerManager.WakeLock lock;
    private WifiKeeper wifi;
    private Store store;
    private Plan plan;
    private Core core;
    private String boot;
    // Set by the receiver at the very moment; read by the watcher.
    private boolean charger;
    private long since;
    /** False until the phone has been seen charging once: before that nothing can go out. */
    private volatile boolean armed;
    /** The phone was off when the mains went out: the last time it was seen on, or 0. */
    private long seenBefore;
    /** The phone has just booted on the charger, so when exactly the power came isn't known. */
    private boolean approxBack;
    private int ticks, warned = 100;
    private long backoff = 15;
    private volatile Boolean plug;
    private volatile boolean ask;
    private volatile String sendError = "";

    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (Intent.ACTION_POWER_CONNECTED.equals(a)) charger(true);
            else if (Intent.ACTION_POWER_DISCONNECTED.equals(a)) charger(false);
            else if (Intent.ACTION_SHUTDOWN.equals(a)) { store.p.edit().putLong("seen", System.currentTimeMillis()).commit(); return; }
            else { sendSoon(2); return; }
            show();
        }
    };

    static void start(Context c) {
        Intent i = new Intent(c, WatchService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        store = new Store(this);
        plan = new Plan(this, store);
        boot = Store.bootId();
        boolean sameBoot = boot.equals(store.p.getString("boot", "")), was = store.p.getBoolean("charger", true);
        armed = store.p.contains("on");
        charger = plugged();
        core = new Core(store.p.getBoolean("on", true));
        long now = SystemClock.elapsedRealtime();
        if (sameBoot) since = was == charger ? store.p.getLong("since", now) : now;
        else if (charger) { since = 0; approxBack = true; }
        else { since = now; seenBefore = store.p.getLong("seen", 0); }
        lock = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "powerwatch");
        lock.acquire();
        wifi = new WifiKeeper(this);
        IntentFilter f = new IntentFilter(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        f.addAction(Intent.ACTION_SHUTDOWN);
        f.addAction(ConnectivityManager.CONNECTIVITY_ACTION);
        registerReceiver(events, f);
        current = this;
        show();
        watcher.scheduleWithFixedDelay(() -> {
            try { tick(); } catch (RuntimeException e) { android.util.Log.w("PowerWatch", "tick", e); }
            try { keepWifi(); } catch (RuntimeException e) { android.util.Log.w("PowerWatch", "wifi", e); }
        }, 1, EVERY_S, TimeUnit.SECONDS);
        planner.scheduleWithFixedDelay(this::refreshPlan, 5, PLAN_EVERY_S, TimeUnit.SECONDS);
        sendSoon(5);
    }

    /** Android wants the notification again after every start. */
    @Override public int onStartCommand(Intent i, int flags, int id) { show(); return START_STICKY; }

    @Override public void onDestroy() {
        current = null;
        unregisterReceiver(events);
        watcher.shutdownNow();
        sender.shutdownNow();
        planner.shutdownNow();
        wifi.stop();
        lock.release();
    }

    private Intent battery() { return registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); }
    private boolean plugged() { Intent b = battery(); return b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0; }
    /** Powered by a computer rather than a wall charger, with a plug to ask instead. */
    private boolean computer() {
        Intent b = battery();
        return b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) == BatteryManager.BATTERY_PLUGGED_USB && !store.plug().isEmpty();
    }
    private int level() { Intent b = battery(); return b == null ? -1 : b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); }

    private synchronized void charger(boolean in) {
        if (in == charger) return;
        charger = in;
        since = SystemClock.elapsedRealtime();
        approxBack = false; seenBefore = 0;
        remember();
    }

    /** For a restart of the app within the same boot. */
    private void remember() { store.p.edit().putBoolean("charger", charger).putLong("since", since).putString("boot", boot).apply(); }

    private void tick() {
        boolean in; long at;
        synchronized (this) {
            // The broadcast comes first as a rule; this is for one that was missed.
            if (plugged() != charger && SystemClock.elapsedRealtime() - since > 5000) charger(!charger);
            in = charger; at = since;
        }
        ticks++;
        long seen = store.p.getLong("seen", 0);
        // After a flat battery the clock can start years back; wait for the network to set it.
        if (System.currentTimeMillis() < seen - 600_000 && SystemClock.elapsedRealtime() < 1_800_000) return;
        if (!armed) {
            if (!in) { show(); return; }
            armed = true;
            save();
        }
        // How long the light was on before the watch began isn't known, so count from here and say "over".
        if (core.on && !store.p.contains("back")) store.p.edit().putLong("back", System.currentTimeMillis()).putBoolean("backMin", true).commit();
        if (store.pause() != 0) {
            core.hold(SystemClock.elapsedRealtime());
            if (ticks % 6 == 0) { save(); synchronized (this) { remember(); } }
            show();
            return;
        }
        boolean pc = in && computer();
        if (!in || pc || ticks % 6 == 1 || ask) { ask = false; plug = Net.plug(this, store.plug()); }
        Core.Event e = core.step(SystemClock.elapsedRealtime(), in, at, pc, plug);
        if (e != null) report(e);
        else if (ticks % 6 == 0) { save(); synchronized (this) { remember(); } }
        warnLow(in);
        show();
    }

    private void keepWifi() {
        long gone = wifi.step(store.keepWifi());
        if (gone >= WifiCore.FIRST) store.log(System.currentTimeMillis(), getString(R.string.log_wifi, time(System.currentTimeMillis()), duration(gone)));
    }

    private void save() { store.p.edit().putBoolean("on", core.on).putLong("seen", System.currentTimeMillis()).commit(); }

    private void report(Core.Event e) {
        long at = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - e.at);
        String text;
        if (e.kind == Core.Kind.LOST) {
            boolean approx = seenBefore > 0;
            if (approx) at = seenBefore;
            store.p.edit().putLong("lost", at).putBoolean("lostApprox", approx).commit();
            text = getString(approx ? R.string.msg_lost_approx : R.string.msg_lost, time(at));
            long back = store.p.getLong("back", 0);
            if (back > 0 && at > back) text += "\n" + getString(R.string.msg_was_on, (store.p.getBoolean("backMin", false) ? getString(R.string.over) + " " : approx || store.p.getBoolean("backApprox", false) ? "≈ " : "") + duration(at - back));
            if (Boolean.TRUE.equals(plug)) text += "\n" + getString(R.string.msg_plug_alive);
            text += charge() + status();
            warned = 100;
        } else {
            long lost = store.p.getLong("lost", 0);
            boolean approx = approxBack;
            text = getString(approx ? R.string.msg_back_approx : R.string.msg_back, time(at));
            if (lost > 0 && at > lost) text += "\n" + getString(R.string.msg_was_off, (approx || store.p.getBoolean("lostApprox", false) ? "≈ " : "") + duration(at - lost));
            text += charge() + status();
            store.p.edit().putLong("back", at).putBoolean("backApprox", approx).putBoolean("backMin", false).commit();
        }
        seenBefore = 0; approxBack = false;
        store.log(at, text);
        if (store.ready()) { store.enqueue(text, e.kind == Core.Kind.LOST, at); sendSoon(0); }
        save();
    }

    private String charge() { return "\n" + getString(R.string.msg_charge, level()); }

    private String status() {
        Intent b = battery();
        int s = b == null ? 0 : b.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
        return "\n" + getString(s == BatteryManager.BATTERY_STATUS_CHARGING ? R.string.msg_charging : s == BatteryManager.BATTERY_STATUS_FULL ? R.string.msg_full : plugged() ? R.string.msg_held : R.string.msg_not_charging);
    }

    private void warnLow(boolean in) {
        int l = level();
        if (in || core.on || l < 0) return;
        for (int at : new int[] {20, 10}) if (l <= at && warned > at) { warned = at; if (l > at - 10) tell(getString(R.string.msg_low) + charge()); }
    }

    private void tell(String text) {
        if (!store.ready()) return;
        store.enqueue(text);
        sendSoon(0);
    }

    private synchronized void sendSoon(long seconds) {
        if (sender.isShutdown()) return;
        if (nextSend != null) nextSend.cancel(false);
        nextSend = sender.schedule(this::send, seconds, TimeUnit.SECONDS);
    }

    private void send() {
        for (JSONObject o; store.ready() && (o = store.firstQueued()) != null; ) {
            boolean schedule = o.optBoolean("plan");
            String text = o.optString("text");
            if (schedule) {
                String sum = plan.summary().replace("\n", "\n\n");
                // The schedule has been given up meanwhile.
                if (sum.isEmpty()) { store.dequeue(o); continue; }
                text = text.isEmpty() ? sum : text + "\n\n" + sum;
            }
            if (o.has("event")) {
                refreshPlan();
                String line = plan.line(o.optBoolean("lost"), o.optLong("event"));
                if (line != null) text += "\n" + line;
            }
            if (!schedule && System.currentTimeMillis() - o.optLong("at") > 180_000) text += "\n" + getString(R.string.msg_late);
            try {
                Telegram.send(this, store, text, schedule);
                store.dequeue(o);
                sendError = ""; backoff = 15;
            } catch (Telegram.Failed | RuntimeException e) {
                sendError = e instanceof Telegram.Failed ? e.getMessage() : e.getClass().getSimpleName();
                sendSoon(backoff);
                backoff = Math.min(30, backoff * 2);
                break;
            }
        }
        show();
    }

    private void refreshPlan() {
        try {
            plan.refresh();
            // In a pause the news waits for its end.
            String head = store.ready() && store.pause() == 0 ? plan.news() : null;
            if (head != null) { store.enqueuePlan(head); sendSoon(0); }
        } catch (RuntimeException e) { android.util.Log.w("PowerWatch", "schedule", e); }
    }

    String plan() { return plan.summary(); }

    /** The settings changed. */
    void recheck() {
        ask = true; plug = null;
        sendSoon(0);
        if (!planner.isShutdown()) planner.execute(this::refreshPlan);
    }

    /** Stops reporting until then (see Store.pause), or goes on when 0. */
    void pause(long until) {
        store.pause(until);
        show();
    }

    /** One line for the notification and the screen. */
    String state() {
        long until = store.pause();
        if (until == Long.MAX_VALUE) return getString(R.string.st_paused);
        if (until != 0) return getString(R.string.st_paused_until, new SimpleDateFormat("HH:mm", Locale.US).format(new Date(until)));
        if (!armed) return getString(R.string.st_wait);
        if (!core.on) return getString(R.string.st_off, time(store.p.getLong("lost", 0)));
        if (!charger) return getString(R.string.st_check);
        return getString(R.string.st_on);
    }

    String detail() {
        Boolean a = plug;
        String p = getString(store.plug().isEmpty() ? R.string.plug_none : a == null ? R.string.plug_unknown : a ? R.string.plug_yes : R.string.plug_no);
        if (!store.ready()) return p + " · " + getString(R.string.tg_none);
        int q = store.queued();
        return q == 0 ? p : p + " · " + getString(R.string.tg_waiting, q) + (sendError.isEmpty() ? "" : " (" + sendError + ")");
    }

    private void show() {
        if (current == null) return;
        startForeground(1, builder().setSmallIcon(R.drawable.ic_bulb).setColor(store.pause() != 0 ? 0xFF1976D2 : core.on ? 0xFFF9A825 : 0xFF546E7A)
            .setContentTitle(state()).setContentText(detail()).setShowWhen(false).setOngoing(true).setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE)).build());
    }

    @SuppressWarnings("deprecation")
    private Notification.Builder builder() {
        if (Build.VERSION.SDK_INT < 26) return new Notification.Builder(this);
        NotificationChannel n = new NotificationChannel("state", getString(R.string.channel), NotificationManager.IMPORTANCE_LOW);
        n.setShowBadge(false);
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(n);
        return new Notification.Builder(this, "state");
    }

    private static String time(long at) {
        SimpleDateFormat day = new SimpleDateFormat("yyyyMMdd", Locale.US);
        boolean today = day.format(new Date(at)).equals(day.format(new Date()));
        return new SimpleDateFormat(today ? "HH:mm:ss" : "dd.MM HH:mm:ss", Locale.US).format(new Date(at));
    }

    private String duration(long ms) {
        long[] t = Core.parts(ms);
        if (t[0] > 0) return getString(R.string.dur_d, t[0], t[1], t[2]);
        if (t[1] > 0) return getString(R.string.dur_h, t[1], t[2]);
        if (t[2] > 0) return getString(R.string.dur_m, t[2], t[3]);
        return getString(R.string.dur_s, t[3]);
    }
}
