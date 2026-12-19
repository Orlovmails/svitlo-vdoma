package local.powerwatch;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.TypedArray;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private final Handler handler = new Handler();
    private Store store;
    private LinearLayout box;
    private TextView state, detail, plan, log;
    private EditText token, chat, plug;
    private CheckBox mobile, keepWifi;
    private Button pause, background;
    private final Runnable refresh = new Runnable() {
        @Override public void run() { draw(); handler.postDelayed(this, 2000); }
    };

    @Override protected void onCreate(Bundle b) {
        store = new Store(this);
        setTheme(store.dark(this) ? R.style.Dark : R.style.Light);
        super.onCreate(b);
        WatchService.start(this);
        if (b == null && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        int pad = dp(16);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);
        box.setFocusableInTouchMode(true);
        state = text("", 20);
        detail = text("", 14);
        plan = text("", 14);
        background = button(R.string.b_background, v -> startActivity(
            new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))));
        pause = button(R.string.b_pause, v -> pause());
        text(getString(R.string.f_plug), 14);
        plug = edit(store.plug(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, "192.168.1.20");
        text(getString(R.string.f_group), 14);
        button(R.string.b_group, v -> region());
        text(getString(R.string.f_token), 14);
        token = edit("", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, "");
        hint();
        text(getString(R.string.f_chat), 14);
        chat = edit(store.chat(), InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED, "");
        mobile = check(R.string.f_mobile, store.mobile());
        keepWifi = check(R.string.f_wifi, store.keepWifi());
        keepWifi.setVisibility(Store.CAN_KEEP_WIFI ? View.VISIBLE : View.GONE);
        check(R.string.f_dark, store.dark(this)).setOnCheckedChangeListener((v, on) -> {
            store.p.edit().putBoolean("dark", on).commit();
            recreate();
        });
        button(R.string.b_save, v -> { if (save()) toast(R.string.saved); });
        button(R.string.b_find, v -> { if (save()) find(); });
        button(R.string.b_test, v -> { if (save()) test(false); });
        button(R.string.b_test_sim, v -> { if (save()) test(true); });
        text(getString(R.string.log), 16);
        log = text("", 13);
        ScrollView s = new ScrollView(this);
        s.addView(box);
        setContentView(s);
    }

    @Override protected void onResume() { super.onResume(); handler.post(refresh); }
    @Override protected void onPause() { handler.removeCallbacks(refresh); super.onPause(); }

    private void draw() {
        WatchService w = WatchService.current;
        if (w != null) { state.setText(w.state()); detail.setText(w.detail()); plan.setText(w.plan()); }
        plan.setVisibility(Plan.set(store) ? View.VISIBLE : View.GONE);
        background.setVisibility(sleeps() ? View.VISIBLE : View.GONE);
        pause.setText(store.pause() == 0 ? R.string.b_pause : R.string.b_resume);
        StringBuilder t = new StringBuilder();
        JSONArray l = store.log();
        SimpleDateFormat day = new SimpleDateFormat("dd.MM.yyyy", Locale.US);
        for (int i = l.length() - 1; i >= 0; i--) {
            JSONObject o = l.optJSONObject(i);
            t.append(day.format(o.optLong("at"))).append("  ").append(drawable(o.optString("text"))).append("\n\n");
        }
        log.setText(t.length() == 0 ? getString(R.string.log_empty) : t);
    }

    /** Android before 7 has no pictures for these and would show empty boxes. */
    private static String drawable(String s) {
        return Build.VERSION.SDK_INT >= 24 ? s : s.replace("🕯 ", "").replace("🟢 ", "").replace("🤔 ", "");
    }

    /** Without this exception Android cuts the network off some time after the charger goes, just when it is needed. */
    private boolean sleeps() {
        return Build.VERSION.SDK_INT >= 23 && !((PowerManager) getSystemService(POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName());
    }

    /** Asks for how long, or ends the pause. */
    private void pause() {
        if (store.pause() != 0) { pause(0); toast(R.string.resumed); return; }
        String[] names = {getString(R.string.p_30m), getString(R.string.p_1h), getString(R.string.p_3h), getString(R.string.p_hand)};
        long[] minutes = {30, 60, Store.PAUSE_MAX / 60_000, 0};
        new AlertDialog.Builder(this).setTitle(R.string.ask_pause)
            .setItems(names, (d, i) -> pause(minutes[i] == 0 ? Long.MAX_VALUE : System.currentTimeMillis() + minutes[i] * 60_000))
            .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void pause(long until) {
        WatchService w = WatchService.current;
        if (w != null) w.pause(until); else store.pause(until);
        draw();
    }

    /** The saved token is never shown again, only that there is one. */
    private void hint() { token.setHint(store.token().isEmpty() ? R.string.h_token : R.string.h_saved); }

    private boolean save() {
        String h = plug.getText().toString().trim(), k = token.getText().toString().trim();
        if (!h.isEmpty() && Core.cleanHost(h) == null) { toast(R.string.bad_plug); return false; }
        if (!k.isEmpty() && !Core.validToken(k)) { toast(R.string.bad_token); return false; }
        SharedPreferences.Editor e = store.p.edit().putString("plug", h).putString("chat", chat.getText().toString().trim())
            .putBoolean("sim", mobile.isChecked()).putBoolean("keepWifi", keepWifi.isChecked());
        if (!k.isEmpty()) e.putString("token", k);
        e.commit();
        WatchService w = WatchService.current;
        if (w != null) w.recheck();
        token.setText("");
        hint();
        return true;
    }

    // ---- Whose schedule: the region, the operator, then the address or the group.

    private void region() {
        String[] names = new String[Sources.REGIONS.length];
        for (int i = 0; i < names.length; i++) {
            String n = Sources.REGIONS[i].name;
            names[i] = n.endsWith("ка") && !n.contains(" ") ? getString(R.string.region, n) : n;
        }
        AlertDialog.Builder b = list(R.string.ask_region, names, i -> {
            Sources.Region r = Sources.REGIONS[i];
            if (r.operators.length == 1) operator(r.operators[0]);
            else if (r.operators.length == 0) say(getString(r.name.equals("Луганська") ? R.string.why_none : R.string.why_occupied));
            else {
                String[] o = new String[r.operators.length];
                for (int k = 0; k < o.length; k++) o[k] = Sources.operator(r.operators[k]).name;
                list(R.string.ask_operator, o, k -> operator(r.operators[k])).show();
            }
        });
        if (Plan.set(store)) b.setNeutralButton(R.string.b_no_plan, (d, i) -> { Plan.clear(store); draw(); });
        b.show();
    }

    private void operator(String id) {
        Sources.Operator o = Sources.operator(id);
        if (o.groups.length == 0) {
            say(o.name + ": " + getString(id.equals("vinnytsia-oe") ? R.string.why_closed : id.equals("kherson-oe") ? R.string.why_cabinet
                : id.equals("chernihiv-oe") ? R.string.why_picture : R.string.why_none) + "\n\n" + o.site);
        } else if (Places.steps(id).length == 0) group(o);
        else if (!byList(o)) walk(o, new ArrayList<>(), "");
        else list(R.string.ask_how, new String[] {getString(R.string.by_address), getString(R.string.by_group)}, i -> {
            if (i == 0) walk(o, new ArrayList<>(), ""); else group(o);
        }).show();
    }

    /** Ternopil's site answers only for an address. */
    private static boolean byList(Sources.Operator o) { return !o.id.equals("ternopil-oe"); }

    private void group(Sources.Operator o) {
        AlertDialog.Builder b = list(R.string.ask_group, o.groups, i -> setGroup(o, new ArrayList<>(), "", o.groups[i]));
        b.setNeutralButton(R.string.b_site, (d, i) -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://" + o.site))); } catch (android.content.ActivityNotFoundException e) { say(o.site); }
        });
        b.show();
    }

    /** The next step of the address after [path], or its group after the last one. */
    private void walk(Sources.Operator o, List<String> path, String place) {
        Places.Step[] steps = Places.steps(o.id);
        if (path.size() == steps.length) {
            look(() -> {
                String g = Places.group(o.id, path, Plan.web(this));
                return () -> { if (g.isEmpty()) missing(o, R.string.no_group, null); else setGroup(o, path, place, g); };
            });
            return;
        }
        int title;
        switch (steps[path.size()]) {
            case BRANCH: options(o, path, place, R.string.ask_branch, ""); return;
            case CITY: title = R.string.ask_city; break;
            case STREET: title = R.string.ask_street; break;
            default: title = R.string.ask_house;
        }
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setSingleLine();
        LinearLayout l = new LinearLayout(this);
        l.setPadding(dp(20), dp(8), dp(20), 0);
        l.addView(e, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        AlertDialog d = new AlertDialog.Builder(this).setTitle(title).setView(l).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, (x, i) -> {
                String q = e.getText().toString().trim();
                if (q.isEmpty()) walk(o, path, place); else options(o, path, place, title, q);
            }).create();
        d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
    }

    private void options(Sources.Operator o, List<String> path, String place, int title, String query) {
        look(() -> {
            List<Places.Choice> l = Places.options(o.id, path, query, Plan.web(this));
            return () -> {
                if (l.isEmpty()) { missing(o, R.string.no_address, () -> walk(o, path, place)); return; }
                Picked next = i -> {
                    List<String> p = new ArrayList<>(path);
                    p.add(l.get(i).id);
                    // The branch of the operator isn't a part of the address.
                    walk(o, p, query.isEmpty() ? place : place + (place.isEmpty() ? "" : ", ") + l.get(i).name.trim());
                };
                if (l.size() == 1) { next.use(0); return; }
                String[] names = new String[l.size()];
                for (int i = 0; i < names.length; i++) names[i] = l.get(i).name;
                list(title, names, next).show();
            };
        });
    }

    /** The directory hasn't got it: again, or the group from the list. */
    private void missing(Sources.Operator o, int why, Runnable again) {
        AlertDialog.Builder b = new AlertDialog.Builder(this).setMessage(getString(why, o.name)).setNegativeButton(android.R.string.cancel, null);
        if (again != null) b.setPositiveButton(R.string.b_again, (d, i) -> again.run());
        if (byList(o)) b.setNeutralButton(R.string.by_group, (d, i) -> group(o));
        b.show();
    }

    private void setGroup(Sources.Operator o, List<String> path, String place, String group) {
        Plan.set(store, o.id, path, place, group);
        WatchService w = WatchService.current;
        if (w != null) w.recheck();
        draw();
        say(getString(R.string.got_group, place.isEmpty() ? o.name : place, group));
    }

    private interface Lookup { Runnable get() throws java.io.IOException; }
    private interface Picked { void use(int i); }

    /** Runs [l] off the screen's thread and what it returns back on it. */
    private void look(Lookup l) {
        toast(R.string.working);
        new Thread(() -> {
            try {
                Runnable then = l.get();
                runOnUiThread(() -> { if (!isFinishing()) then.run(); });
            } catch (java.io.IOException | RuntimeException e) {
                android.util.Log.w("PowerWatch", "address: " + e);
                say(getString(R.string.no_site));
            }
        }).start();
    }

    private AlertDialog.Builder list(int title, String[] names, Picked then) {
        return new AlertDialog.Builder(this).setTitle(title).setItems(names, (d, i) -> then.use(i)).setNegativeButton(android.R.string.cancel, null);
    }

    private void find() {
        if (store.token().isEmpty()) { toast(R.string.need_token); return; }
        toast(R.string.working);
        new Thread(() -> {
            try {
                JSONArray u = Telegram.call(null, store.token(), "getUpdates", "limit=100").optJSONArray("result");
                List<JSONObject> chats = chats(u);
                runOnUiThread(() -> askChat(chats));
            } catch (Telegram.Failed e) { fail(e); }
        }).start();
    }

    /** Every chat the bot has heard from, the latest first. A channel shows up when the bot is made its admin or by a new post. */
    private static List<JSONObject> chats(JSONArray updates) {
        LinkedHashMap<Long, JSONObject> m = new LinkedHashMap<>();
        for (int i = 0; updates != null && i < updates.length(); i++) {
            for (String k : new String[] {"message", "channel_post", "my_chat_member"}) {
                JSONObject o = updates.optJSONObject(i).optJSONObject(k), c = o == null ? null : o.optJSONObject("chat");
                if (c == null) continue;
                m.remove(c.optLong("id"));
                JSONObject now = o.optJSONObject("new_chat_member");
                String status = k.equals("my_chat_member") && now != null ? now.optString("status") : "";
                if (!status.equals("left") && !status.equals("kicked")) m.put(c.optLong("id"), c);
            }
        }
        List<JSONObject> l = new ArrayList<>(m.values());
        Collections.reverse(l);
        return l;
    }

    /** Anyone can write to a bot, so the person picks the chat. */
    private void askChat(List<JSONObject> l) {
        if (isFinishing()) return;
        if (l.isEmpty()) { say(getString(R.string.no_chat)); return; }
        String[] names = new String[l.size()];
        for (int i = 0; i < names.length; i++) {
            JSONObject c = l.get(i);
            String t = c.optString("type"), n = c.optString("title");
            if (n.isEmpty()) n = (c.optString("first_name") + " " + c.optString("last_name")).trim();
            if (c.has("username")) n += " (@" + c.optString("username") + ")";
            names[i] = getString(t.equals("channel") ? R.string.t_channel : t.equals("private") ? R.string.t_private : R.string.t_group) + ": " + n;
        }
        new AlertDialog.Builder(this).setTitle(R.string.ask_chat)
            .setItems(names, (d, i) -> { chat.setText(String.valueOf(l.get(i).optLong("id"))); if (save()) toast(R.string.saved); })
            .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void test(boolean sim) {
        if (!store.ready()) { toast(R.string.need_both); return; }
        toast(R.string.working);
        new Thread(() -> {
            try {
                boolean viaSim = sim;
                if (sim) Telegram.sendOverMobile(this, store, getString(R.string.msg_test_sim));
                else viaSim = Telegram.send(this, store, getString(R.string.msg_test));
                int said = viaSim ? R.string.sent_sim : R.string.sent;
                say(getString(said));
            } catch (Telegram.Failed e) { fail(e); }
        }).start();
    }

    private void fail(Telegram.Failed e) { say(getString(R.string.failed, e.getMessage())); }

    private void say(String s) {
        runOnUiThread(() -> { if (!isFinishing()) new AlertDialog.Builder(this).setMessage(s).setPositiveButton(android.R.string.ok, null).show(); });
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private void toast(int s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        TypedArray a = obtainStyledAttributes(new int[] {android.R.attr.textColorPrimary});
        t.setTextColor(a.getColorStateList(0));
        a.recycle();
        t.setPadding(0, dp(8), 0, 0);
        box.addView(t);
        return t;
    }

    private EditText edit(String s, int type, String hint) {
        EditText e = new EditText(this);
        e.setInputType(type);
        e.setText(s);
        e.setHint(hint);
        e.setSaveEnabled(false);
        box.addView(e);
        return e;
    }

    private CheckBox check(int s, boolean on) {
        CheckBox b = new CheckBox(this);
        b.setText(s);
        b.setChecked(on);
        box.addView(b);
        return b;
    }

    private Button button(int s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        box.addView(b);
        return b;
    }
}
