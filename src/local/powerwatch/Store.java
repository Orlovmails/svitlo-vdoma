package local.powerwatch;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;
import java.io.BufferedReader;
import java.io.FileReader;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Settings, the last known state, the log and the messages still to be sent. Survives a dead battery. */
final class Store {
    private static final int LOG_MAX = 200, QUEUE_MAX = 50;
    static final long PAUSE_MAX = 3 * 3_600_000L;
    /** The service and the screen each have a Store over the same preferences. */
    private static final Object LISTS = new Object();
    final SharedPreferences p;

    Store(Context c) { p = c.getSharedPreferences("watch", Context.MODE_PRIVATE); }

    String token() { return p.getString("token", ""); }
    String chat() { return p.getString("chat", ""); }
    String plug() { return p.getString("plug", ""); }
    String haUrl() { return p.getString("haUrl", ""); }
    String haToken() { return p.getString("haToken", ""); }
    /** The smart plug's switch in Home Assistant and its voltage sensor, empty when none. */
    String haPlug() { return p.getString("haPlug", ""); }
    String haVolt() { return p.getString("haVolt", ""); }
    /** Home Assistant can be asked: its address and token are set. */
    boolean haSet() { return HaCore.base(haUrl()) != null && !haToken().isEmpty(); }
    boolean ha() { return HaCore.base(haUrl()) != null && !haToken().isEmpty() && !haPlug().isEmpty(); }
    /** The person whose private messages the bot reads, 0 when nobody's. */
    long admin() { return p.getLong("admin", 0); }
    JSONArray chats() { return list("chats"); }
    boolean mobile() { return p.getBoolean("sim", false); }
    /** From Android 10 on an app may not switch Wi-Fi, so there it is left to Android. */
    static final boolean CAN_KEEP_WIFI = Build.VERSION.SDK_INT < 29;
    boolean keepWifi() { return CAN_KEEP_WIFI && p.getBoolean("keepWifi", true); }
    /** As chosen, else as the whole phone; Android before 10 has no such setting, and there it is dark. */
    boolean dark(Context c) {
        int night = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return p.getBoolean("dark", Build.VERSION.SDK_INT < 29 || night == Configuration.UI_MODE_NIGHT_YES);
    }
    /** When the pause ends by the clock, Long.MAX_VALUE when only by hand, 0 when there is none. */
    long pause() {
        long until = p.getLong("pause", 0);
        return Core.paused(until, System.currentTimeMillis(), PAUSE_MAX) ? until : 0;
    }
    void pause(long until) { p.edit().putLong("pause", until).commit(); }
    boolean ready() { return !token().isEmpty() && !chat().isEmpty(); }

    private JSONArray list(String key) {
        try { return new JSONArray(p.getString(key, "[]")); } catch (JSONException e) { return new JSONArray(); }
    }

    private void add(String key, JSONObject o, int max) {
        synchronized (LISTS) {
            JSONArray old = list(key), now = new JSONArray();
            for (int i = Math.max(0, old.length() - max + 1); i < old.length(); i++) now.put(old.opt(i));
            now.put(o);
            p.edit().putString(key, now.toString()).commit();
        }
    }

    void log(long at, String text) { add("log", item(at, text), LOG_MAX); }
    JSONArray log() { return list("log"); }

    /** [tail] goes below the line at the end: the bot's battery. */
    void enqueue(String text, String tail) {
        try { add("queue", item(System.currentTimeMillis(), text).put("tail", tail), QUEUE_MAX); }
        catch (JSONException e) { throw new IllegalStateException(e); }
    }
    void enqueueSilent(String text, String tail) {
        try { add("queue", item(System.currentTimeMillis(), text).put("tail", tail).put("silent", true), QUEUE_MAX); }
        catch (JSONException e) { throw new IllegalStateException(e); }
    }
    /** [lost] and [at] are for the line about the schedule, which is written when the message goes out. */
    void enqueue(String text, String tail, boolean lost, long at) {
        try { add("queue", item(System.currentTimeMillis(), text).put("tail", tail).put("lost", lost).put("event", at), QUEUE_MAX); }
        catch (JSONException e) { throw new IllegalStateException(e); }
    }

    /** Adds a time span to the list [key] ("offs": outages, "gaps": nobody watched); those over 3 days old go. */
    void span(String key, long from, long to) {
        if (to <= from) return;
        synchronized (LISTS) {
            JSONArray now = new JSONArray();
            for (long[] x : spans(key)) if (x[1] > to - 3 * 86_400_000L) now.put(x[0] + "-" + x[1]);
            now.put(from + "-" + to);
            p.edit().putString(key, now.toString()).commit();
        }
    }
    java.util.List<long[]> spans(String key) {
        java.util.List<long[]> l = new java.util.ArrayList<>();
        JSONArray a = list(key);
        for (int i = 0; i < a.length(); i++) {
            String[] x = a.optString(i).split("-");
            try { l.add(new long[] {Long.parseLong(x[0]), Long.parseLong(x[1])}); } catch (RuntimeException e) { /* a broken one is skipped */ }
        }
        return l;
    }

    /** A message with the schedule as it is when it goes out, after [head]. One that still waits is replaced. */
    void enqueuePlan(String head) {
        synchronized (LISTS) {
            JSONArray old = list("queue"), now = new JSONArray();
            for (int i = 0; i < old.length(); i++) {
                if (!old.optJSONObject(i).optBoolean("plan")) now.put(old.opt(i));
                else if (head.isEmpty()) head = old.optJSONObject(i).optString("text");
            }
            p.edit().putString("queue", now.toString()).commit();
            try { add("queue", item(System.currentTimeMillis(), head).put("plan", true), QUEUE_MAX); }
            catch (JSONException e) { throw new IllegalStateException(e); }
        }
    }
    int queued() { return list("queue").length(); }
    JSONObject firstQueued() { return list("queue").optJSONObject(0); }

    /** Drops [sent] if it is still the first one. */
    void dequeue(JSONObject sent) {
        synchronized (LISTS) {
            JSONArray old = list("queue"), now = new JSONArray();
            boolean first = old.length() > 0 && old.optJSONObject(0).toString().equals(sent.toString());
            for (int i = first ? 1 : 0; i < old.length(); i++) now.put(old.opt(i));
            p.edit().putString("queue", now.toString()).commit();
        }
    }

    private static JSONObject item(long at, String text) {
        try { return new JSONObject().put("at", at).put("text", text); } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    static String bootId() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/sys/kernel/random/boot_id"))) { return r.readLine(); }
        catch (Exception e) { return "?"; }
    }
}
