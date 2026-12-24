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
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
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
    /** Used on the sender thread only. */
    private final VoltCore volt = new VoltCore();
    private Bot bot;
    /** One question to Telegram at a time, however slow the network. */
    private final java.util.concurrent.atomic.AtomicBoolean asking = new java.util.concurrent.atomic.AtomicBoolean();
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
        bot = new Bot(this, store);
        boot = Store.bootId();
        boolean sameBoot = boot.equals(store.p.getString("boot", "")), was = store.p.getBoolean("charger", true);
        armed = store.p.contains("on");
        charger = plugged();
        core = new Core(store.p.getBoolean("on", true), store.p.getBoolean("fault", false));
        volt.load(store.p.getString("volt", ""));
        // The bot was off: for the day's numbers that time is unknown.
        long seen0 = store.p.getLong("seen", 0), wall = System.currentTimeMillis();
        if (seen0 > 0 && wall - seen0 > 120_000) store.span("gaps", seen0, wall);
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

    private Intent batteryIntent() { return registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); }
    private boolean plugged() { Intent b = batteryIntent(); return b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0; }
    /** Powered by a computer rather than a wall charger, with a plug to ask instead. */
    private boolean computer() {
        Intent b = batteryIntent();
        return b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) == BatteryManager.BATTERY_PLUGGED_USB && !store.plug().isEmpty();
    }
    private int level() { Intent b = batteryIntent(); return b == null ? -1 : b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); }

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
        listen();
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
            if (!store.p.contains("pauseFrom")) store.p.edit().putLong("pauseFrom", System.currentTimeMillis()).commit();
            core.hold(SystemClock.elapsedRealtime());
            if (ticks % 6 == 0) { save(); synchronized (this) { remember(); } }
            show();
            return;
        }
        if (store.p.contains("pauseFrom")) {
            store.span("gaps", store.p.getLong("pauseFrom", 0), System.currentTimeMillis());
            store.p.edit().remove("pauseFrom").commit();
        }
        daily();
        if (ticks % 2 == 0 && store.p.contains("voltFor") && !sender.isShutdown()) sender.execute(this::addVolt);
        if (ticks % 30 == 0 && !sender.isShutdown()) sender.execute(this::push);
        if (ticks % 6 == 3 && store.ha() && !sender.isShutdown()) sender.execute(this::watchVolt);
        boolean pc = in && computer();
        if (!in || pc || ticks % 6 == 1 || ask) { ask = false; plug = Net.plug(this, store.plug()); }
        Core.Event e = core.step(SystemClock.elapsedRealtime(), in, at, pc, plug);
        if (e != null) report(e);
        else if (ticks % 6 == 0) { save(); synchronized (this) { remember(); } }
        warnLow(in);
        show();
    }

    /** The person's messages to the bot: twice a minute, and at every step while a text waits for its button. */
    private void listen() {
        if (store.admin() == 0 || ticks % 3 != 0 && !bot.waiting() || sender.isShutdown() || !asking.compareAndSet(false, true)) return;
        sender.execute(() -> {
            try { bot.poll(); } catch (RuntimeException e) { android.util.Log.w("PowerWatch", "bot", e); }
            finally { asking.set(false); }
        });
    }

    boolean light() { return core.on; }

    /** To the chat as it is, without the battery. */
    void post(String text) { store.enqueue(text, ""); sendSoon(0); }

    private void keepWifi() {
        long gone = wifi.step(store.keepWifi());
        if (gone >= WifiCore.FIRST) store.log(System.currentTimeMillis(), getString(R.string.log_wifi, time(System.currentTimeMillis()), duration(gone)));
    }

    private void save() {
        long now = System.currentTimeMillis();
        SharedPreferences.Editor e = store.p.edit().putBoolean("on", core.on).putBoolean("fault", core.fault).putLong("seen", now);
        if (!store.p.contains("watchFrom")) e.putLong("watchFrom", now);
        e.commit();
    }

    private void report(Core.Event e) {
        long at = System.currentTimeMillis() - (SystemClock.elapsedRealtime() - e.at);
        String text;
        if (e.kind == Core.Kind.FAULT || e.kind == Core.Kind.FIXED) {
            text = getString(e.kind == Core.Kind.FAULT ? R.string.msg_fault : R.string.msg_fixed);
            if (e.kind == Core.Kind.FAULT) warned = 100;
            seenBefore = 0; approxBack = false;
            save();
            store.log(at, text + "\n" + battery());
            if (store.ready()) { store.enqueue(getString(R.string.msg_admin) + "\n" + text, battery()); sendSoon(0); }
            if (!sender.isShutdown()) sender.execute(this::push);
            return;
        }
        if (e.kind == Core.Kind.LOST) {
            boolean approx = seenBefore > 0;
            if (approx) at = seenBefore;
            long ha = approx ? haTime(true, seenBefore - 120_000) : 0;
            if (ha > 0) { at = ha; approx = false; }
            store.p.edit().putLong("lost", at).putBoolean("lostApprox", approx).commit();
            text = getString(ha > 0 ? R.string.msg_lost_ha : approx ? R.string.msg_lost_approx : R.string.msg_lost, time(at));
            long back = store.p.getLong("back", 0);
            if (back > 0 && at > back) text += "\n" + getString(R.string.msg_was_on, (store.p.getBoolean("backMin", false) ? getString(R.string.over) + " " : approx || store.p.getBoolean("backApprox", false) ? "≈ " : "") + duration(at - back));
            warned = 100;
        } else {
            long lost = store.p.getLong("lost", 0);
            boolean approx = approxBack;
            long ha = approx && lost > 0 ? haTime(false, lost) : 0;
            if (ha > 0 && ha <= System.currentTimeMillis()) { at = ha; approx = false; } else ha = 0;
            text = getString(ha > 0 ? R.string.msg_back_ha : approx ? R.string.msg_back_approx : R.string.msg_back, time(at));
            if (lost > 0 && at > lost) {
                text += "\n" + getString(R.string.msg_was_off, (approx || store.p.getBoolean("lostApprox", false) ? "≈ " : "") + duration(at - lost));
                store.span("offs", lost, at);
            }
            store.p.edit().putLong("back", at).putBoolean("backApprox", approx).putBoolean("backMin", false).commit();
        }
        seenBefore = 0; approxBack = false;
        save();
        String tail = battery();
        store.log(at, text + "\n" + tail);
        if (store.ready()) { store.enqueue(text, tail, e.kind == Core.Kind.LOST, at); sendSoon(0); }
        if (!sender.isShutdown()) sender.execute(this::push);
    }

    /**
     * After the bot was off: when Home Assistant saw the plug lose its power ([toOff]) or get it back, after [after].
     * Right after a boot Wi-Fi may still be coming, so it asks for up to a minute. 0 when it can't say.
     */
    private long haTime(boolean toOff, long after) {
        if (!store.ha()) return 0;
        for (int i = 0; i < 6; i++) {
            try { return Ha.change(this, store, toOff, after); }
            catch (java.io.IOException | RuntimeException e) { SystemClock.sleep(10_000); }
        }
        return 0;
    }

    /** The voltage line, if the plug has reported it since [since]; else null. */
    private String volt(long since) {
        if (!store.ha() || store.haVolt().isEmpty()) return null;
        double[] r;
        try { r = Ha.voltage(this, store); } catch (java.io.IOException | RuntimeException e) { return null; }
        if (r == null || r[1] < since - 60_000) return null;
        int b = HaCore.band(r[0]);
        return getString(R.string.msg_volt, (int) Math.round(r[0]), new SimpleDateFormat("HH:mm", Locale.US).format(new Date((long) r[1])))
            + (b < 0 ? getString(R.string.volt_low) : b > 0 ? getString(R.string.volt_high) : "");
    }

    /** A message about the light coming back waits for the voltage: added to it once the plug reports, for 5 minutes. */
    private void addVolt() {
        String w = store.p.getString("voltFor", "");
        if (w.isEmpty()) return;
        try {
            JSONObject o = new JSONObject(w);
            long event = o.getLong("event");
            String line = volt(event);
            if (line != null) Telegram.edit(store, o.getLong("id"), o.getString("text") + "\n" + getString(R.string.sep) + "\n" + line);
            else if (System.currentTimeMillis() < event + 300_000) return;
        } catch (org.json.JSONException | Telegram.Failed | RuntimeException e) {
            android.util.Log.w("PowerWatch", "voltage: " + e);
            // Telegram didn't take it: one more try while there is time.
            try { if (System.currentTimeMillis() < new JSONObject(w).optLong("event") + 300_000) return; } catch (org.json.JSONException x) { /* given up */ }
        }
        store.p.edit().remove("voltFor").commit();
    }

    /** Once a minute while the light is on: the voltage, and a message when it has been wrong long enough or is right again. */
    private void watchVolt() {
        if (!core.on || store.pause() != 0 || store.haVolt().isEmpty()) { forgetVolt(); return; }
        double[] r;
        try { r = Ha.voltage(this, store); } catch (java.io.IOException | RuntimeException e) { return; }
        if (r == null) { forgetVolt(); return; }
        long now = System.currentTimeMillis(), day = PlanCore.midnight(now);
        SharedPreferences.Editor e = store.p.edit();
        boolean same = store.p.getLong("vDay", 0) == day;
        if (!same && store.p.contains("vDay"))
            e.putLong("vDay0", store.p.getLong("vDay", 0)).putFloat("vMin0", store.p.getFloat("vMin", 0)).putFloat("vMax0", store.p.getFloat("vMax", 0));
        e.putLong("vDay", day).putFloat("vMin", (float) Math.min(r[0], same ? store.p.getFloat("vMin", 1000) : 1000))
            .putFloat("vMax", (float) Math.max(r[0], same ? store.p.getFloat("vMax", 0) : 0));
        VoltCore.Level was = volt.level;
        VoltCore.Alarm a = volt.add(now, r[0]);
        e.putString("volt", volt.save()).commit();
        if (a != null) tell(voltText(a));
        if (a != null || was != volt.level) push();
    }

    private void forgetVolt() {
        if (volt.level == VoltCore.Level.NORMAL) { volt.reset(); return; }
        volt.reset();
        store.p.edit().putString("volt", volt.save()).commit();
    }

    private String voltText(VoltCore.Alarm a) {
        int v = (int) Math.round(a.volts), worst = (int) Math.round(a.worst);
        String since = new SimpleDateFormat("HH:mm", Locale.US).format(new Date(a.since));
        boolean low = a.level == VoltCore.Level.LOW || a.level == VoltCore.Level.DANGER_LOW;
        if (a.over) {
            int was = a.level == VoltCore.Level.LOW ? R.string.v_was_low : a.level == VoltCore.Level.HIGH ? R.string.v_was_high
                : a.level == VoltCore.Level.DANGER_LOW ? R.string.v_was_dlow : R.string.v_was_dhigh;
            return getString(R.string.v_ok, v) + "\n" + getString(was, hm(a.lasted / 60_000), worst);
        }
        if (a.level == VoltCore.Level.LOW || a.level == VoltCore.Level.HIGH)
            return getString(low ? R.string.v_low : R.string.v_high) + "\n" + getString(low ? R.string.v_window_low : R.string.v_window_high, v, (int) Math.round(a.min), (int) Math.round(a.max))
                + "\n" + getString(R.string.v_since, since);
        return getString(low ? R.string.v_danger_low : R.string.v_danger_high, v) + "\n" + getString(R.string.v_since, since) + "\n" + getString(R.string.v_advice);
    }

    /** The two lines about the bot's battery, as they are now. */
    private String battery() {
        return getString(R.string.msg_charge, level()) + "\n" + getString(statusText());
    }

    private int statusText() {
        Intent b = batteryIntent();
        int s = b == null ? 0 : b.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
        return core.fault && !plugged() ? R.string.msg_fault_status
            : s == BatteryManager.BATTERY_STATUS_CHARGING ? R.string.msg_charging : s == BatteryManager.BATTERY_STATUS_FULL ? R.string.msg_full
            : plugged() ? R.string.msg_held : R.string.msg_not_charging;
    }

    private void warnLow(boolean in) {
        int l = level();
        if (in || core.on && !core.fault || l < 0) return;
        for (int at : new int[] {20, 10}) if (l <= at && warned > at) {
            warned = at;
            if (l > at - 10) tell(core.fault ? getString(R.string.msg_admin) + "\n" + getString(R.string.msg_low_fault) : getString(R.string.msg_low));
        }
    }

    private void tell(String text) {
        if (!store.ready()) return;
        store.enqueue(text, battery());
        sendSoon(0);
    }

    /**
     * Just after midnight, how the day went, without a sound. In a pause this waits for its end, and after a start
     * for the first minute, in which an outage or the light coming back while the bot was off is still found out.
     */
    private void daily() {
        long now = System.currentTimeMillis(), day = PlanCore.midnight(now), told = store.p.getLong("dayTold", 0);
        if (told == 0) { store.p.edit().putLong("dayTold", day).commit(); return; }
        if (day <= told || now - day < 30_000 || ticks < 7) return;
        store.p.edit().putLong("dayTold", day).commit();
        String text = summary(PlanCore.midnight(day - 1), day);
        if (text == null || !store.ready()) return;
        store.enqueueSilent(text, battery());
        sendSoon(0);
    }

    /** What the day was like by what the bot saw; null when it saw nothing of it. */
    private String summary(long from, long to) {
        long[] d = numbers(from, to);
        if (d[1] == 0 && d[3] == 0) return null;
        String t = getString(R.string.stat_head, DtekCore.show(from, "dd.MM"));
        if (d[2] == 0 && d[0] == 0 && d[1] == 0) t += "\n" + getString(R.string.stat_all_on);
        else if (d[2] == 0 && d[0] == 0 && d[3] == 0) t += "\n" + getString(R.string.stat_all_off);
        else {
            if (d[0] > 0) t += "\n" + getString(R.string.stat_count, d[0], getString(new int[] {R.string.stat_times1, R.string.stat_times2, R.string.stat_times5}[PlanCore.plural(d[0])]));
            if (d[1] > 0) t += "\n" + getString(R.string.stat_off, hm(d[1]));
            if (d[3] > 0) t += "\n" + getString(R.string.stat_on, hm(d[3]));
        }
        if (d[2] > 0) t += "\n" + getString(R.string.stat_unknown, hm(d[2]));
        // The new day's readings may have begun already; then the old ones are kept beside them.
        String k = store.p.getLong("vDay", 0) == from ? "" : store.p.getLong("vDay0", 0) == from ? "0" : null;
        if (k != null) t += "\n" + getString(R.string.stat_volt, Math.round(store.p.getFloat("vMin" + k, 0)), Math.round(store.p.getFloat("vMax" + k, 0)));
        return t;
    }

    /** From [from] to [to], at the latest now: how many outages began, then minutes without light, not watched, and with light. */
    private long[] numbers(long from, long to) {
        long now = System.currentTimeMillis();
        List<long[]> off = store.spans("offs"), gaps = store.spans("gaps");
        if (!core.on) off.add(new long[] {store.p.getLong("lost", now), now});
        long pf = store.p.getLong("pauseFrom", 0), wf = store.p.getLong("watchFrom", from);
        if (pf > 0) gaps.add(new long[] {pf, now});
        if (wf > from) gaps.add(new long[] {from, wf});
        long[] d = Core.day(off, gaps, from, to);
        long all = (to - from) / 60_000, dark = Math.round(d[1] / 60_000.0), unknown = Math.round(d[2] / 60_000.0);
        return new long[] {d[0], dark, unknown, Math.max(0, all - dark - unknown)};
    }

    /**
     * The bot's own state in Home Assistant: the light, the battery, the charger, today's hours without light and the
     * last change. On every event and every 5 minutes; Home Assistant forgets them when it restarts.
     */
    private void push() {
        if (!store.haSet() || !armed) return;
        try {
            long now = System.currentTimeMillis(), lost = store.p.getLong("lost", 0), back = store.p.getLong("back", 0), last = Math.max(lost, back);
            String n = getString(R.string.app) + ": ";
            Ha.put(this, store, "binary_sensor.svitlo_vdoma_svitlo", HaCore.state(core.on ? "on" : "off", "friendly_name", n + getString(R.string.ha_e_light),
                "device_class", "power", "paused", store.pause() != 0 ? "yes" : "no"));
            Ha.put(this, store, "sensor.svitlo_vdoma_zariad", HaCore.state(String.valueOf(level()), "friendly_name", n + getString(R.string.ha_e_battery),
                "device_class", "battery", "unit_of_measurement", "%", "state_class", "measurement"));
            String st = getString(statusText());
            Ha.put(this, store, "sensor.svitlo_vdoma_status", HaCore.state(st.substring(st.indexOf(':') + 1).trim(), "friendly_name", n + getString(R.string.ha_e_status), "icon", "mdi:battery-charging"));
            Ha.put(this, store, "sensor.svitlo_vdoma_bez_svitla_sohodni", HaCore.state(String.valueOf(numbers(PlanCore.midnight(now), now)[1]), "friendly_name", n + getString(R.string.ha_e_off),
                "device_class", "duration", "unit_of_measurement", "min", "state_class", "measurement"));
            if (last > 0) Ha.put(this, store, "sensor.svitlo_vdoma_ostannia_zmina", HaCore.state(HaCore.iso(last).replace("Z", "+00:00"), "friendly_name", n + getString(R.string.ha_e_change),
                "device_class", "timestamp", "event", getString(lost > back ? R.string.ha_lost : R.string.ha_back)));
            if (!store.haVolt().isEmpty()) {
                VoltCore.Level l = volt.level;
                int vs = !core.on || store.pause() != 0 ? R.string.ha_v_unknown : l == VoltCore.Level.LOW ? R.string.ha_v_low : l == VoltCore.Level.HIGH ? R.string.ha_v_high
                    : l == VoltCore.Level.DANGER_LOW ? R.string.ha_v_dlow : l == VoltCore.Level.DANGER_HIGH ? R.string.ha_v_dhigh : R.string.ha_v_normal;
                Ha.put(this, store, "sensor.svitlo_vdoma_napruga", HaCore.state(getString(vs), "friendly_name", n + getString(R.string.ha_e_volt), "icon", "mdi:sine-wave"));
            }
            if (store.p.contains("haError")) store.p.edit().remove("haError").commit();
        } catch (java.io.IOException | RuntimeException e) {
            store.p.edit().putString("haError", String.valueOf(e.getMessage())).commit();
        }
    }

    private String hm(long minutes) {
        long h = minutes / 60, m = minutes % 60;
        return h == 0 ? getString(R.string.plan_m, m) : m == 0 ? getString(R.string.stat_h, h) : getString(R.string.plan_hm, h, m);
    }

    private synchronized void sendSoon(long seconds) {
        if (sender.isShutdown()) return;
        if (nextSend != null) nextSend.cancel(false);
        nextSend = sender.schedule(this::send, seconds, TimeUnit.SECONDS);
    }

    private void send() {
        for (JSONObject o; store.ready() && (o = store.firstQueued()) != null; ) {
            boolean schedule = o.optBoolean("plan");
            String text = o.optString("text"), tail = o.optString("tail");
            if (schedule) {
                String sum = plan.message();
                // The schedule has been given up meanwhile.
                if (sum.isEmpty()) { store.dequeue(o); continue; }
                tail = battery();
                text = (text.isEmpty() ? getString(R.string.news_new) : text) + "\n\n" + sum;
            }
            if (o.has("event")) {
                refreshPlan();
                String line = plan.line(o.optBoolean("lost"), o.optLong("event"));
                if (line != null) text += "\n" + line;
            }
            if (!schedule && System.currentTimeMillis() - o.optLong("at") > 180_000) text += "\n" + getString(R.string.msg_late);
            if (!tail.isEmpty()) text += "\n" + getString(R.string.sep) + "\n" + tail;
            boolean back = o.has("event") && !o.optBoolean("lost");
            String line = back ? volt(o.optLong("event")) : null;
            if (line != null) text += "\n" + getString(R.string.sep) + "\n" + line;
            try {
                long id = Telegram.send(this, store, text, o.optBoolean("silent"));
                if (back && line == null && id != 0 && store.ha() && !store.haVolt().isEmpty() && System.currentTimeMillis() < o.optLong("event") + 300_000)
                    try { store.p.edit().putString("voltFor", new JSONObject().put("id", id).put("text", text).put("event", o.optLong("event")).toString()).commit(); }
                    catch (org.json.JSONException e) { throw new IllegalStateException(e); }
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
        if (core.fault && !charger) return getString(R.string.st_fault);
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
