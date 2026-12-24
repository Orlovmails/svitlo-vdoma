package local.powerwatch;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONException;
import org.json.JSONObject;

/** The bot API. Errors never carry the address: the token is part of it. */
final class Telegram {
    static final class Failed extends IOException {
        /** Telegram itself answered, so another network would not help. */
        final boolean answered;
        Failed(String message, boolean answered) { super(message); this.answered = answered; }
    }

    /** Sends over the current network, then over the SIM card if that is allowed. Returns the message id, negative when it took the SIM card. */
    static long send(Context c, Store s, String text) throws Failed { return send(c, s, text, false); }

    /** [silent]: it comes without a sound. */
    static long send(Context c, Store s, String text, boolean silent) throws Failed {
        try { return id(call(null, s.token(), "sendMessage", body(s, text) + (silent ? QUIET : ""))); }
        catch (Failed e) { if (e.answered || !s.mobile()) throw e; }
        return -id(sendOverMobile(c, s, text, silent));
    }
    private static final String QUIET = "&disable_notification=true";

    private static long id(JSONObject o) { JSONObject r = o.optJSONObject("result"); return r == null ? 0 : r.optLong("message_id"); }

    /** Puts [text] in place of the message [id]'s, without a new notification. */
    static void edit(Store s, long id, String text) throws Failed {
        try { call(null, s.token(), "editMessageText", body(s, text) + "&message_id=" + Math.abs(id)); }
        catch (Failed e) { if (!e.getMessage().contains("not modified")) throw e; }
    }

    static JSONObject sendOverMobile(Context c, Store s, String text, boolean silent) throws Failed {
        ConnectivityManager m = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        AtomicReference<Network> got = new AtomicReference<>();
        CountDownLatch up = new CountDownLatch(1);
        ConnectivityManager.NetworkCallback cb = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network n) { got.set(n); up.countDown(); }
        };
        m.requestNetwork(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb);
        try {
            if (!up.await(30, TimeUnit.SECONDS)) throw new Failed(c.getString(R.string.no_mobile), false);
            return call(got.get(), s.token(), "sendMessage", body(s, text) + (silent ? QUIET : ""));
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new Failed("stopped", false); }
        finally { m.unregisterNetworkCallback(cb); }
    }

    private static String body(Store s, String text) {
        try { return "chat_id=" + URLEncoder.encode(s.chat(), "UTF-8") + "&text=" + URLEncoder.encode(text, "UTF-8"); }
        catch (IOException e) { throw new IllegalStateException(e); }
    }

    static String url(String text) {
        try { return URLEncoder.encode(text, "UTF-8"); } catch (IOException e) { throw new IllegalStateException(e); }
    }

    static JSONObject call(Network n, String token, String method, String body) throws Failed {
        HttpURLConnection h = null;
        try {
            URL u = new URL("https://api.telegram.org/bot" + token + "/" + method);
            h = (HttpURLConnection) (n == null ? u.openConnection() : n.openConnection(u));
            h.setConnectTimeout(10_000); h.setReadTimeout(15_000); h.setInstanceFollowRedirects(false);
            h.setDoOutput(true);
            h.getOutputStream().write(body.getBytes("UTF-8"));
            int code = h.getResponseCode();
            String text = read(code < 400 ? h.getInputStream() : h.getErrorStream());
            JSONObject o;
            // A captive portal or a block page is not Telegram's answer.
            try { o = new JSONObject(text); } catch (JSONException e) { throw new Failed("HTTP " + code, false); }
            if (!o.optBoolean("ok")) throw new Failed("Telegram " + code + ": " + o.optString("description"), true);
            return o;
        } catch (Failed e) { throw e; }
        catch (IOException e) { throw new Failed(e.getClass().getSimpleName(), false); }
        finally { if (h != null) h.disconnect(); }
    }

    static String read(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[4096];
        for (int k; (k = in.read(b)) > 0 && o.size() < 1 << 20; ) o.write(b, 0, k);
        return o.toString("UTF-8");
    }
}
