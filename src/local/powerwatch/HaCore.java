package local.powerwatch;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What Home Assistant answers: its devices, the smart plug's history and the voltage. No Android here, so
 * test/CoreTest.java runs it on a PC. A plug that lost its power shows as "unavailable" there.
 */
final class HaCore {
    /** The voltage allowed in Ukraine: 230 V and 10 % either way. */
    static final double LOW = 207, HIGH = 253;

    static final class Entity {
        final String id, name, state, unit, kind;
        Entity(String id, String name, String state, String unit, String kind) { this.id = id; this.name = name; this.state = state; this.unit = unit; this.kind = kind; }
    }

    /** "http://192.168.1.10:8123" from what was typed, with or without http://, or null. */
    static String base(String typed) {
        String s = typed.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        Matcher m = Pattern.compile("(?i)(https?://)?([A-Za-z0-9.-]{1,253}|\\[[0-9A-Fa-f:]+\\])(:\\d{1,5})?").matcher(s);
        if (!m.matches()) return null;
        return (m.group(1) == null ? "http://" : m.group(1).toLowerCase(Locale.ROOT)) + m.group(2) + (m.group(3) == null ? ":8123" : m.group(3));
    }

    /** A token as Home Assistant makes it: long, with no spaces. */
    static boolean validToken(String s) { return s.matches("[A-Za-z0-9._-]{20,1000}"); }

    /** No power at the plug: Home Assistant doesn't hear it. */
    static boolean off(String state) { return state == null || state.isEmpty() || state.equals("unavailable") || state.equals("unknown"); }

    /** Every entity in an answer of /api/states. */
    static List<Entity> entities(String json) throws IOException {
        List<Entity> l = new ArrayList<>();
        for (Object o : Json.need(Json.parse(json))) {
            String id = Json.str(o, "entity_id");
            if (id.isEmpty()) continue;
            String name = Json.str(o, "attributes", "friendly_name");
            l.add(new Entity(id, name.isEmpty() ? id : name, Json.str(o, "state"), Json.str(o, "attributes", "unit_of_measurement"), Json.str(o, "attributes", "device_class")));
        }
        return l;
    }

    /** The switches, by name: a smart plug is one of them. */
    static List<Entity> plugs(List<Entity> all) {
        List<Entity> l = new ArrayList<>();
        for (Entity e : all) if (e.id.startsWith("switch.")) l.add(e);
        Collections.sort(l, (a, b) -> a.name.compareToIgnoreCase(b.name));
        return l;
    }

    /**
     * The voltage sensor of the plug [plug]: one of the device's own entities [mine] (empty when unknown), else one
     * named like the plug. Null when the plug doesn't measure the voltage.
     */
    static String voltage(List<Entity> all, String plug, List<String> mine) {
        String stem = plug.substring(plug.indexOf('.') + 1).replaceAll("(_socket|_switch|_outlet|_relay)?(_\\d+)?$", "");
        for (int pass = 0; pass < 2; pass++) {
            for (Entity e : all) {
                if (!e.id.startsWith("sensor.") || !(e.kind.equals("voltage") || e.unit.equals("V"))) continue;
                if (pass == 0 ? mine.contains(e.id) : e.id.startsWith("sensor." + stem)) return e.id;
            }
        }
        return null;
    }

    /** The device's entities from a template "{{ device_entities(device_id('switch.x')) | join(',') }}". */
    static List<String> split(String text) {
        List<String> l = new ArrayList<>();
        for (String s : text.trim().split(",")) if (s.trim().matches("[a-z_]+\\.[a-z0-9_]+")) l.add(s.trim());
        return l;
    }

    /** Volts and when they were last reported, from /api/states/sensor.x; null when there is no number. */
    static double[] reading(String json) throws IOException {
        Object o = Json.parse(json);
        double v;
        try { v = Double.parseDouble(Json.str(o, "state")); } catch (NumberFormatException e) { return null; }
        if (v <= 0 || v > 1000) return null;
        String at = Json.str(o, "last_reported");
        if (at.isEmpty()) at = Json.str(o, "last_updated");
        long t = iso(at);
        return t == 0 ? null : new double[] {v, t};
    }

    /** -1 too low, 1 too high, 0 normal. */
    static int band(double v) { return v < LOW ? -1 : v > HIGH ? 1 : 0; }

    /**
     * From /api/history/period with minimal_response: the first time at or after [after] the plug lost its power
     * ([toOff]) or got it back. 0 when the history doesn't say.
     */
    static long change(String json, boolean toOff, long after) throws IOException {
        List<Object> all = Json.need(Json.parse(json));
        if (all.isEmpty()) return 0;
        Boolean was = null;
        for (Object o : Json.list(all.get(0))) {
            boolean off = off(Json.str(o, "state"));
            long t = iso(Json.str(o, "last_changed"));
            if (was != null && off != was && off == toOff && t >= after) return t;
            was = off;
        }
        return 0;
    }

    /**
     * The body of POST /api/states/<id>: [state] and the attributes as name, value pairs. A value that is a
     * Number goes as a number, anything else as text.
     */
    static String state(String state, Object... attributes) {
        StringBuilder b = new StringBuilder("{\"state\":").append(quote(state)).append(",\"attributes\":{");
        for (int i = 0; i + 1 < attributes.length; i += 2) {
            Object v = attributes[i + 1];
            b.append(i == 0 ? "" : ",").append(quote(String.valueOf(attributes[i]))).append(':').append(v instanceof Number ? v.toString() : quote(String.valueOf(v)));
        }
        return b.append("}}").toString();
    }

    static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    /** "2026-12-21T07:23:01.950123+00:00" in milliseconds, 0 when it isn't such a time. */
    static long iso(String s) {
        Matcher m = Pattern.compile("(\\d{4})-(\\d\\d)-(\\d\\d)[T ](\\d\\d):(\\d\\d):(\\d\\d)(\\.(\\d{1,9}))?(Z|([+-])(\\d\\d):?(\\d\\d))?").matcher(s.trim());
        if (!m.matches()) return 0;
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.ROOT);
        c.clear();
        c.set(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)) - 1, Integer.parseInt(m.group(3)),
            Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)));
        long t = c.getTimeInMillis();
        if (m.group(8) != null) t += Long.parseLong((m.group(8) + "00").substring(0, 3));
        if (m.group(10) != null) t -= (m.group(10).equals("-") ? -1 : 1) * (Long.parseLong(m.group(11)) * 60 + Long.parseLong(m.group(12))) * 60_000;
        return t;
    }

    /** The other way, for a URL: "2026-12-21T07:23:01Z". */
    static String iso(long at) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.ROOT);
        c.setTimeInMillis(at);
        return String.format(Locale.ROOT, "%04d-%02d-%02dT%02d:%02d:%02dZ", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
            c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), c.get(Calendar.SECOND));
    }
}
