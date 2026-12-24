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
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private final Handler handler = new Handler();
    private Store store;
    private LinearLayout box;
    private TextView state, detail, plan, log;
    private EditText token, chat, plug, haUrl, haToken;
    private TextView haInfo, adminInfo;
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
        text(getString(R.string.f_ha), 14);
        haUrl = edit(store.haUrl(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, "192.168.1.10:8123");
        text(getString(R.string.f_ha_token), 14);
        haToken = edit("", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, "");
        haInfo = text("", 13);
        button(R.string.b_ha_find, v -> { if (save()) haFind(); });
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
        button(R.string.b_find, v -> { if (save()) find(false); });
        text(getString(R.string.f_admin), 14);
        adminInfo = text("", 13);
        button(R.string.b_admin, v -> { if (save()) find(true); });
        admin();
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
    private void hint() {
        token.setHint(store.token().isEmpty() ? R.string.h_token : R.string.h_saved);
        haToken.setHint(store.haToken().isEmpty() ? R.string.h_ha_token : R.string.h_saved);
        String p = store.p.getString("haPlugName", "");
        haInfo.setText(store.haPlug().isEmpty() ? getString(R.string.ha_none)
            : getString(R.string.ha_plug, p.isEmpty() ? store.haPlug() : p) + getString(store.haVolt().isEmpty() ? R.string.ha_volt_no : R.string.ha_volt_yes));
        String err = store.p.getString("haError", "");
        if (!err.isEmpty()) haInfo.append("\n" + getString(R.string.ha_push_error, err));
    }

    private boolean save() {
        String h = plug.getText().toString().trim(), k = token.getText().toString().trim();
        String hu = haUrl.getText().toString().trim(), hk = haToken.getText().toString().trim();
        if (!h.isEmpty() && Core.cleanHost(h) == null) { toast(R.string.bad_plug); return false; }
        if (!k.isEmpty() && !Core.validToken(k)) { toast(R.string.bad_token); return false; }
        if (!hu.isEmpty() && HaCore.base(hu) == null) { toast(R.string.bad_ha); return false; }
        if (!hk.isEmpty() && !HaCore.validToken(hk)) { toast(R.string.bad_ha_token); return false; }
        SharedPreferences.Editor e = store.p.edit().putString("plug", h).putString("chat", chat.getText().toString().trim()).putString("haUrl", hu)
            .putBoolean("sim", mobile.isChecked()).putBoolean("keepWifi", keepWifi.isChecked());
        // Another bot counts its messages from its own number.
        if (!k.isEmpty() && !k.equals(store.token())) e.putString("token", k).remove("tgNext").remove("chats").remove("dtekDraft");
        if (!hk.isEmpty()) e.putString("haToken", hk);
        e.commit();
        WatchService w = WatchService.current;
        if (w != null) w.recheck();
        token.setText("");
        haToken.setText("");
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
        else if (!byList(o)) walk(o, new ArrayList<>(), "", "");
        else list(R.string.ask_how, new String[] {getString(R.string.by_address), getString(R.string.by_group)}, i -> {
            if (i == 0) walk(o, new ArrayList<>(), "", ""); else group(o);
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

    /** The next step of the address after [path], or its group after the last one. [typed] is a house number already given. */
    private void walk(Sources.Operator o, List<String> path, String place, String typed) {
        Places.Step[] steps = Places.steps(o.id);
        if (path.size() < steps.length) { suggest(o, path, place, typed); return; }
        toast(R.string.working);
        new Thread(() -> {
            try {
                String g = Places.group(o.id, path, Plan.web(this));
                runOnUiThread(() -> { if (!isFinishing()) { if (g.isEmpty()) missing(o); else setGroup(o, path, place, g); } });
            } catch (java.io.IOException | RuntimeException e) {
                android.util.Log.w("PowerWatch", "address: " + e);
                say(getString(R.string.no_site));
            }
        }).start();
    }

    /** A field with what the directory has for it below, changing as one types. */
    private void suggest(Sources.Operator o, List<String> path, String place, String typed) {
        int step = path.size(), least = Places.least(o.id, step), title, hint;
        Places.Step kind = Places.steps(o.id)[step];
        switch (kind) {
            case BRANCH: title = R.string.ask_branch; hint = R.string.h_branch; break;
            case CITY: title = R.string.ask_city; hint = R.string.h_city; break;
            case STREET: title = R.string.ask_street; hint = R.string.h_street; break;
            default: title = R.string.ask_house; hint = R.string.h_house;
        }
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | (kind == Places.Step.HOUSE ? 0 : InputType.TYPE_TEXT_FLAG_CAP_SENTENCES));
        e.setSingleLine();
        e.setHint(hint);
        TextView note = new TextView(this);
        note.setPadding(dp(4), dp(4), dp(4), dp(4));
        ArrayAdapter<String> names = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1);
        ListView list = new ListView(this);
        list.setAdapter(names);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), 0);
        l.addView(e);
        l.addView(note);
        l.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        l.setMinimumHeight(dp(420));
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(place.isEmpty() ? getString(title) : getString(title) + " (" + place + ")").setView(l)
            .setNegativeButton(android.R.string.cancel, null);
        if (byList(o)) b.setNeutralButton(R.string.by_group, (d, i) -> group(o));
        AlertDialog d = b.create();
        List<Places.Choice> found = new ArrayList<>();
        ExecutorService work = Executors.newSingleThreadExecutor();
        Sources.Web web = new Kept(Plan.web(this));
        int[] turn = {0};
        Runnable look = () -> {
            String q = e.getText().toString().trim();
            int my = ++turn[0];
            if (Places.longest(q).length() < least) {
                found.clear(); names.clear(); note.setText(getString(R.string.type_more, least));
                return;
            }
            note.setText(R.string.looking);
            work.execute(() -> {
                // Another letter has been typed meanwhile.
                if (my != turn[0]) return;
                List<Places.Choice> r = null;
                try { r = Places.options(o.id, path, q, web); }
                catch (java.io.IOException | RuntimeException x) { android.util.Log.w("PowerWatch", "address: " + x); }
                List<Places.Choice> got = r;
                runOnUiThread(() -> {
                    if (my != turn[0] || !d.isShowing()) return;
                    found.clear(); names.clear();
                    if (got != null) { found.addAll(got); for (Places.Choice c : got) names.add(c.name); }
                    note.setText(got == null ? R.string.no_site : got.isEmpty() ? kind == Places.Step.HOUSE ? R.string.no_house : R.string.no_address : R.string.tap_one);
                    list.setSelection(0);
                });
            });
        };
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int n, int m) { }
            @Override public void onTextChanged(CharSequence s, int a, int n, int m) { }
            @Override public void afterTextChanged(Editable s) { turn[0]++; handler.removeCallbacks(look); handler.postDelayed(look, 400); }
        });
        list.setOnItemClickListener((p, v, i, id) -> {
            if (i >= found.size()) return;
            Places.Choice c = found.get(i);
            List<String> next = new ArrayList<>(path);
            next.add(c.id);
            d.dismiss();
            // The branch of the operator isn't a part of the address.
            walk(o, next, kind == Places.Step.BRANCH ? "" : place + (place.isEmpty() ? "" : ", ") + c.name.trim(),
                kind == Places.Step.STREET ? Places.house(e.getText().toString()) : "");
        });
        d.setOnDismissListener(x -> { turn[0]++; handler.removeCallbacks(look); work.shutdownNow(); });
        d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            | (kind == Places.Step.BRANCH ? android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN : android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE));
        d.show();
        e.setText(typed);
        e.setSelection(e.length());
    }

    /** Remembers the answers while one step is being typed. Used by one thread. */
    private static final class Kept implements Sources.Web {
        private final Sources.Web w;
        private final java.util.HashMap<String, String> had = new java.util.HashMap<>();
        Kept(Sources.Web w) { this.w = w; }
        @Override public String get(String url, String charset, String... headers) throws java.io.IOException {
            String s = had.get(url);
            if (s == null) { s = w.get(url, charset, headers); if (s.length() < 1 << 20) had.put(url, s); }
            return s;
        }
        @Override public String post(String url, String name, String value) throws java.io.IOException {
            String s = had.get(url + value);
            if (s == null) had.put(url + value, s = w.post(url, name, value));
            return s;
        }
        @Override public Pics.Pic png(String url) throws java.io.IOException { return w.png(url); }
    }

    private void missing(Sources.Operator o) {
        AlertDialog.Builder b = new AlertDialog.Builder(this).setMessage(getString(R.string.no_group, o.name)).setNegativeButton(android.R.string.cancel, null);
        if (byList(o)) b.setPositiveButton(R.string.by_group, (d, i) -> group(o));
        b.show();
    }

    private void setGroup(Sources.Operator o, List<String> path, String place, String group) {
        Plan.set(store, o.id, path, place, group);
        WatchService w = WatchService.current;
        if (w != null) w.recheck();
        draw();
        say(getString(R.string.got_group, place.isEmpty() ? o.name : place, group));
    }

    private interface Picked { void use(int i); }

    private AlertDialog.Builder list(int title, String[] names, Picked then) {
        return new AlertDialog.Builder(this).setTitle(title).setItems(names, (d, i) -> then.use(i)).setNegativeButton(android.R.string.cancel, null);
    }

    /** The chat for the messages, or with [admin] the person who may send to the bot. */
    private void find(boolean admin) {
        if (store.token().isEmpty()) { toast(R.string.need_token); return; }
        toast(R.string.working);
        new Thread(() -> {
            try {
                JSONArray u = Telegram.call(null, store.token(), "getUpdates", "limit=100").optJSONArray("result");
                List<JSONObject> chats = Bot.chats(store, u);
                runOnUiThread(() -> { if (admin) askAdmin(chats); else askChat(chats); });
            } catch (Telegram.Failed e) { fail(e); }
        }).start();
    }

    /** The smart plug in Home Assistant: its history tells when the light went and came while the bot was off, its sensor the voltage. */
    private void haFind() {
        if (HaCore.base(store.haUrl()) == null || store.haToken().isEmpty()) { toast(R.string.need_ha); return; }
        toast(R.string.working);
        new Thread(() -> {
            try {
                List<HaCore.Entity> all = Ha.states(this, store), plugs = HaCore.plugs(all);
                if (plugs.isEmpty()) { say(getString(R.string.ha_no_plugs)); return; }
                String[] names = new String[plugs.size()];
                for (int i = 0; i < names.length; i++) names[i] = plugs.get(i).name + "\n" + plugs.get(i).id;
                runOnUiThread(() -> { if (!isFinishing()) list(R.string.ask_ha_plug, names, i -> haPick(all, plugs.get(i))).show(); });
            } catch (java.io.IOException e) { say(getString(R.string.ha_failed, e.getMessage())); }
        }).start();
    }

    private void haPick(List<HaCore.Entity> all, HaCore.Entity plug) {
        new Thread(() -> {
            List<String> mine;
            try { mine = Ha.device(this, store, plug.id); } catch (java.io.IOException e) { mine = new ArrayList<>(); }
            String volt = HaCore.voltage(all, plug.id, mine);
            store.p.edit().putString("haPlug", plug.id).putString("haPlugName", plug.name).putString("haVolt", volt == null ? "" : volt).commit();
            runOnUiThread(() -> { hint(); toast(R.string.saved); });
        }).start();
    }

    private static String name(JSONObject c) {
        String n = c.optString("title");
        if (n.isEmpty()) n = (c.optString("first_name") + " " + c.optString("last_name")).trim();
        return c.has("username") ? n + " (@" + c.optString("username") + ")" : n;
    }

    private void askAdmin(List<JSONObject> all) {
        if (isFinishing()) return;
        List<JSONObject> l = new ArrayList<>();
        for (JSONObject c : all) if (c.optString("type").equals("private")) l.add(c);
        if (l.isEmpty() && store.admin() == 0) { say(getString(R.string.no_admin)); return; }
        String[] names = new String[l.size()];
        for (int i = 0; i < names.length; i++) names[i] = name(l.get(i));
        AlertDialog.Builder b = list(R.string.ask_admin, names, i -> {
            store.p.edit().putLong("admin", l.get(i).optLong("id")).putString("adminName", names[i]).commit();
            admin(); toast(R.string.saved);
        });
        if (store.admin() != 0) b.setNeutralButton(R.string.b_nobody, (d, i) -> { store.p.edit().remove("admin").remove("adminName").remove("dtekDraft").commit(); admin(); });
        b.show();
    }

    private void admin() {
        adminInfo.setText(store.admin() == 0 ? getString(R.string.admin_none) : getString(R.string.admin_is, store.p.getString("adminName", "")));
    }

    /** Anyone can write to a bot, so the person picks the chat. */
    private void askChat(List<JSONObject> l) {
        if (isFinishing()) return;
        if (l.isEmpty()) { say(getString(R.string.no_chat)); return; }
        String[] names = new String[l.size()];
        for (int i = 0; i < names.length; i++) {
            String t = l.get(i).optString("type");
            names[i] = getString(t.equals("channel") ? R.string.t_channel : t.equals("private") ? R.string.t_private : R.string.t_group) + ": " + name(l.get(i));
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
                if (sim) Telegram.sendOverMobile(this, store, getString(R.string.msg_test_sim), false);
                else viaSim = Telegram.send(this, store, getString(R.string.msg_test)) < 0;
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
