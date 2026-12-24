package local.powerwatch;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Listens to one person's private messages to the bot: they send what DTEK's site says about the address, see how it
 * will look and let it into the chat. Messages from others are not answered. Runs on the service's sender thread.
 */
final class Bot {
    private final WatchService c;
    private final Store s;

    Bot(WatchService c, Store s) { this.c = c; this.s = s; }

    /** A text waits for its button, so it is worth asking more often. */
    boolean waiting() {
        long id = draft().optLong("id"), now = System.currentTimeMillis();
        return id > 0 && Math.abs(now - id) < 600_000;
    }

    private JSONObject draft() {
        try { return new JSONObject(s.p.getString("dtekDraft", "{}")); } catch (JSONException e) { return new JSONObject(); }
    }

    /** Everything new. What the network failed on comes again next time. */
    void poll() {
        if (s.admin() == 0 || !s.ready()) return;
        String token = s.token();
        try {
            JSONArray u = Telegram.call(null, token, "getUpdates", "timeout=0&limit=100&offset=" + s.p.getLong("tgNext", 0)).optJSONArray("result");
            if (u == null || u.length() == 0) return;
            // Telegram forgets these now, and "find my chat" still needs them.
            keepChats(u);
            for (int i = 0; i < u.length(); i++) {
                JSONObject o = u.optJSONObject(i);
                try { handle(o); }
                catch (Telegram.Failed e) { if (!e.answered) return; android.util.Log.w("PowerWatch", "bot: " + e.getMessage()); }
                // Another bot's token was entered meanwhile: its numbers are its own.
                if (!token.equals(s.token())) return;
                s.p.edit().putLong("tgNext", o.optLong("update_id") + 1).commit();
            }
        } catch (Telegram.Failed e) { android.util.Log.w("PowerWatch", "bot: " + e.getMessage()); }
    }

    private void handle(JSONObject u) throws Telegram.Failed {
        JSONObject m = u.optJSONObject("message"), q = u.optJSONObject("callback_query");
        if (q != null) { if (from(q) == s.admin()) button(q); return; }
        if (m == null || from(m) != s.admin() || m.optJSONObject("chat") == null || !m.optJSONObject("chat").optString("type").equals("private")) return;
        String text = m.optString("text", m.optString("caption"));
        if (text.startsWith("/")) { say(c.getString(R.string.dtek_hello), 0); return; }
        DtekCore.Info i = DtekCore.parse(text);
        if (i == null) { say(c.getString(R.string.dtek_unread), 0); return; }
        long now = System.currentTimeMillis();
        if (i.to <= now) { say(c.getString(R.string.dtek_past, DtekCore.show(i.to, "HH:mm dd.MM")), 0); return; }
        String out = text(i);
        try {
            s.p.edit().putString("dtekDraft", new JSONObject().put("id", now).put("text", out).put("from", i.from).put("to", i.to).toString()).commit();
        } catch (JSONException e) { throw new IllegalStateException(e); }
        long back = s.p.getLong("back", 0);
        boolean light = c.light() && i.from <= now;
        say((light ? back > 0 ? c.getString(R.string.dtek_light, clock(back)) : c.getString(R.string.dtek_light_now) : c.getString(R.string.dtek_ask)) + "\n\n" + out, now);
    }

    private static long from(JSONObject o) { JSONObject f = o.optJSONObject("from"); return f == null ? 0 : f.optLong("id"); }

    private static String clock(long at) {
        boolean today = PlanCore.midnight(at) == PlanCore.midnight(System.currentTimeMillis());
        return new SimpleDateFormat(today ? "HH:mm" : "HH:mm dd.MM", Locale.US).format(new Date(at));
    }

    /** What the chat will get. */
    String text(DtekCore.Info i) {
        String why = i.emergency ? c.getString(R.string.dtek_emergency) : i.reason;
        if (why.length() > 1 && Character.isLowerCase(why.charAt(1))) why = why.substring(0, 1).toLowerCase(Locale.ROOT) + why.substring(1);
        if (!why.isEmpty()) why = c.getString(R.string.dtek_reason, why + (i.noPlan ? c.getString(R.string.dtek_no_plan) : "")) + "\n";
        String to = DtekCore.show(i.to, "HH:mm dd.MM"), end = i.updated == 0 ? "" : "\n\n" + c.getString(R.string.dtek_updated, DtekCore.show(i.updated, "HH:mm dd.MM"));
        long was = s.p.getLong("dtekTo", 0);
        if (DtekCore.moved(s.p.getLong("dtekFrom", 0), was, i))
            return c.getString(R.string.dtek_moved) + "\n" + c.getString(R.string.dtek_now, to) + "\n" + c.getString(R.string.dtek_was, DtekCore.show(was, "HH:mm dd.MM")) + "\n" + why.trim() + end;
        return c.getString(R.string.dtek_head) + "\n" + why
            + (i.from == 0 ? "" : c.getString(R.string.dtek_from, DtekCore.show(i.from, "dd.MM"), DtekCore.show(i.from, "HH:mm")) + "\n")
            + c.getString(R.string.dtek_to, to) + "\n" + c.getString(R.string.dtek_may) + end;
    }

    private void button(JSONObject q) throws Telegram.Failed {
        String[] d = q.optString("data").split(":");
        JSONObject draft = draft(), m = q.optJSONObject("message");
        String id = draft.optString("id"), text = draft.optString("text"), done;
        if (d.length != 2 || id.isEmpty() || !d[1].equals(id)) {
            // A second press on the same button, or one under an older text: a note on the screen, the message stays as it is.
            try { Telegram.call(null, s.token(), "answerCallbackQuery", "callback_query_id=" + Telegram.url(q.optString("id")) + "&text=" + Telegram.url(c.getString(R.string.dtek_old))); }
            catch (Telegram.Failed e) { /* too old */ }
            return;
        }
        if (!d[0].equals("ok")) { s.p.edit().remove("dtekDraft").commit(); done = c.getString(R.string.dtek_cancelled); }
        else if (draft.optLong("to") <= System.currentTimeMillis()) { s.p.edit().remove("dtekDraft").commit(); done = c.getString(R.string.dtek_past, DtekCore.show(draft.optLong("to"), "HH:mm dd.MM")); }
        else {
            // Forgotten before it is queued, so a second press or a repeated update can't post it twice.
            s.p.edit().remove("dtekDraft").putLong("dtekFrom", draft.optLong("from")).putLong("dtekTo", draft.optLong("to")).commit();
            c.post(text);
            done = c.getString(R.string.dtek_done) + "\n\n" + text;
        }
        // Only for looks from here on: a failure changes nothing.
        try { Telegram.call(null, s.token(), "answerCallbackQuery", "callback_query_id=" + Telegram.url(q.optString("id"))); } catch (Telegram.Failed e) { /* too old */ }
        if (m != null) try {
            Telegram.call(null, s.token(), "editMessageText", "chat_id=" + s.admin() + "&message_id=" + m.optLong("message_id") + "&text=" + Telegram.url(done));
        } catch (Telegram.Failed e) { android.util.Log.w("PowerWatch", "bot: " + e.getMessage()); }
    }

    /** To the person; with [draft], the two buttons for it. */
    private void say(String text, long draft) throws Telegram.Failed {
        String body = "chat_id=" + s.admin() + "&text=" + Telegram.url(text);
        if (draft != 0) try {
            body += "&reply_markup=" + Telegram.url(new JSONObject().put("inline_keyboard", new JSONArray().put(new JSONArray()
                .put(new JSONObject().put("text", c.getString(R.string.dtek_yes)).put("callback_data", "ok:" + draft))
                .put(new JSONObject().put("text", c.getString(R.string.dtek_no)).put("callback_data", "no:" + draft)))).toString());
        } catch (JSONException e) { throw new IllegalStateException(e); }
        Telegram.call(null, s.token(), "sendMessage", body);
    }

    // ---- The chats the bot has heard from, for the screen.

    private void keepChats(JSONArray updates) {
        List<JSONObject> l = chats(s, updates);
        JSONArray a = new JSONArray();
        for (int i = Math.min(l.size(), 30) - 1; i >= 0; i--) {
            JSONObject o = new JSONObject();
            for (String k : new String[] {"id", "type", "title", "first_name", "last_name", "username"})
                try { o.putOpt(k, l.get(i).opt(k)); } catch (JSONException e) { throw new IllegalStateException(e); }
            a.put(o);
        }
        s.p.edit().putString("chats", a.toString()).commit();
    }

    /** Every chat the bot has heard from, the latest first. A channel shows up when the bot is made its admin or by a new post. */
    static List<JSONObject> chats(Store s, JSONArray updates) {
        LinkedHashMap<Long, JSONObject> m = new LinkedHashMap<>();
        JSONArray kept = s.chats();
        for (int i = 0; i < kept.length(); i++) if (kept.optJSONObject(i) != null) m.put(kept.optJSONObject(i).optLong("id"), kept.optJSONObject(i));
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
}
