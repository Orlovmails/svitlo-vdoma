package local.powerwatch;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** JSON as maps, lists, strings, longs, doubles and booleans. Android has its own, but that doesn't run in the tests on a PC. */
final class Json {
    private final String s;
    private final Set<String> keep;
    private int i, depth;

    private Json(String s, int from, Set<String> keep) { this.s = s; this.i = from; this.keep = keep; }

    static Object parse(String s) throws IOException { return parse(s, null); }

    /** With [keep], the other keys of every object are dropped, for long lists on a phone with little memory. */
    static Object parse(String s, Set<String> keep) throws IOException {
        Json j = new Json(s, 0, keep);
        Object o = j.whole();
        j.space();
        if (j.i != s.length()) throw new IOException("JSON");
        return o;
    }

    /** The value that starts at [from], whatever follows it. */
    static Object at(String s, int from) throws IOException { return new Json(s, from, null).whole(); }

    private Object whole() throws IOException {
        try { return value(); } catch (RuntimeException e) { throw new IOException("JSON"); }
    }

    private void space() { while (i < s.length() && " \t\r\n\ufeff".indexOf(s.charAt(i)) >= 0) i++; }
    private boolean next(char c) { space(); if (s.charAt(i) != c) return false; i++; return true; }
    private void need(char c) throws IOException { if (!next(c)) throw new IOException("JSON"); }

    private Object value() throws IOException {
        if (++depth > 100) throw new IOException("JSON");
        try {
            space();
            char c = s.charAt(i);
            if (c == '{') {
                i++;
                Map<String, Object> m = new LinkedHashMap<>();
                if (next('}')) return m;
                do {
                    space();
                    String k = string();
                    need(':');
                    Object v = value();
                    if (keep == null || keep.contains(k)) m.put(k, v);
                } while (next(','));
                need('}');
                return m;
            }
            if (c == '[') {
                i++;
                List<Object> l = new ArrayList<>();
                if (next(']')) return l;
                do l.add(value()); while (next(','));
                need(']');
                return l;
            }
            if (c == '"') return string();
            int from = i;
            while (i < s.length() && "+-.0123456789abcdefghijklmnopqrstuvwxyzE".indexOf(s.charAt(i)) >= 0) i++;
            String w = s.substring(from, i);
            switch (w) {
                case "true": return true;
                case "false": return false;
                case "null": return null;
                default: return w.matches("-?\\d{1,18}") ? (Object) Long.valueOf(w) : Double.valueOf(w);
            }
        } finally { depth--; }
    }

    private String string() throws IOException {
        if (s.charAt(i++) != '"') throw new IOException("JSON");
        int from = i;
        while (s.charAt(i) != '"' && s.charAt(i) != '\\') i++;
        if (s.charAt(i) == '"') return s.substring(from, i++);
        StringBuilder b = new StringBuilder(s.substring(from, i));
        for (char c; (c = s.charAt(i++)) != '"'; ) {
            if (c != '\\') { b.append(c); continue; }
            c = s.charAt(i++);
            if (c == 'u') { b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; }
            else b.append(c == 'n' ? '\n' : c == 't' ? '\t' : c == 'r' ? '\r' : c == 'b' ? '\b' : c == 'f' ? '\f' : c);
        }
        return b.toString();
    }

    // ---- Reading. Something of another type reads as if it weren't there.

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object o) { return o instanceof Map ? (Map<String, Object>) o : Collections.emptyMap(); }
    @SuppressWarnings("unchecked")
    static List<Object> list(Object o) { return o instanceof List ? (List<Object>) o : Collections.emptyList(); }
    static Object get(Object o, String... path) { for (String k : path) o = map(o).get(k); return o; }
    static String str(Object o, String... path) { o = get(o, path); return o instanceof String || o instanceof Long ? o.toString() : ""; }
    static int num(Object o, String key) { o = get(o, key); return o instanceof Long ? (int) Math.max(-1, Math.min(Integer.MAX_VALUE, (Long) o)) : -1; }
    /** A list that has to be there. */
    static List<Object> need(Object o) throws IOException { if (!(o instanceof List)) throw new IOException("no list"); return list(o); }
}
