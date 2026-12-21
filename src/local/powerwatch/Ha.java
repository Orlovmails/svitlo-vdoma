package local.powerwatch;

import android.content.Context;
import android.net.Network;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.List;

/** Home Assistant in the home network, asked through Wi-Fi even when Android prefers the mobile network. */
final class Ha {
    private Ha() {}

    private static String ask(Context c, Store s, String path, String json) throws IOException {
        String base = HaCore.base(s.haUrl());
        if (base == null || s.haToken().isEmpty()) throw new IOException("not set");
        URL u = new URL(base + path);
        Network w = Net.wifi(c);
        HttpURLConnection h = (HttpURLConnection) (w == null ? u.openConnection() : w.openConnection(u));
        try {
            h.setConnectTimeout(5_000); h.setReadTimeout(10_000); h.setInstanceFollowRedirects(false);
            h.setRequestProperty("Authorization", "Bearer " + s.haToken());
            h.setRequestProperty("User-Agent", "svitlo-vdoma/2.0");
            if (json != null) {
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", "application/json");
                h.getOutputStream().write(json.getBytes("UTF-8"));
            }
            int code = h.getResponseCode();
            // 201: a state made anew.
            if (code != 200 && code != 201) throw new IOException("HTTP " + code);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            try (InputStream in = h.getInputStream()) {
                for (int k; (k = in.read(b)) > 0; ) { o.write(b, 0, k); if (o.size() > 16 << 20) throw new IOException("too long an answer"); }
            }
            return o.toString("UTF-8");
        } finally { h.disconnect(); }
    }

    /** Sets the state of [id], which Home Assistant keeps until it restarts. */
    static void put(Context c, Store s, String id, String body) throws IOException { ask(c, s, "/api/states/" + id, body); }

    static List<HaCore.Entity> states(Context c, Store s) throws IOException { return HaCore.entities(ask(c, s, "/api/states", null)); }

    /** The entities of the device the switch [plug] belongs to. */
    static List<String> device(Context c, Store s, String plug) throws IOException {
        return HaCore.split(ask(c, s, "/api/template", "{\"template\":\"{{ device_entities(device_id('" + plug + "')) | join(',') }}\"}"));
    }

    /** The voltage now and when it was reported, or null. */
    static double[] voltage(Context c, Store s) throws IOException {
        String v = s.haVolt();
        return v.isEmpty() ? null : HaCore.reading(ask(c, s, "/api/states/" + v, null));
    }

    /** When, after [after], the plug lost its power ([toOff]) or got it back; 0 when unknown. */
    static long change(Context c, Store s, boolean toOff, long after) throws IOException {
        String q = "/api/history/period/" + URLEncoder.encode(HaCore.iso(after - 600_000), "UTF-8") + "?filter_entity_id=" + URLEncoder.encode(s.haPlug(), "UTF-8")
            + "&end_time=" + URLEncoder.encode(HaCore.iso(System.currentTimeMillis()), "UTF-8") + "&minimal_response&no_attributes";
        return HaCore.change(ask(c, s, q, null), toOff, after);
    }
}
