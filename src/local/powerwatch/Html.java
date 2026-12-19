package local.powerwatch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A small HTML tree that forgives what browsers do. After ukraine-energy-monitor (MIT, see THIRD_PARTY.md). */
final class Html {
    private static final List<String> VOID = Arrays.asList("area base br col embed hr img input link meta param source track wbr".split(" "));
    private static final List<String> SKIP = Arrays.asList("script", "style", "template", "noscript");
    private static final List<String> BLOCK = Arrays.asList("address article br dd div dl dt h1 h2 h3 h4 h5 h6 header footer li ol p section table td th tr ul".split(" "));
    private static final Pattern ATTR = Pattern.compile("([^\\s=/>\"']+)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+)))?");
    private static final Pattern ENTITY = Pattern.compile("&(#[xX]?[0-9a-fA-F]{1,6}|[a-zA-Z]{2,8});?");
    private static final String[] NAMED = {"amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'", "nbsp", " ", "ndash", "\u2013", "mdash", "\u2014",
        "laquo", "\u00ab", "raquo", "\u00bb", "rsquo", "\u2019", "lsquo", "\u2018", "ldquo", "\u201c", "rdquo", "\u201d", "bdquo", "\u201e", "hellip", "\u2026", "bull", "\u2022", "thinsp", " ", "ensp", " ", "emsp", " "};

    final String tag;
    final Map<String, String> attrs;
    /** Html or String. */
    final List<Object> children = new ArrayList<>();

    private Html(String tag, Map<String, String> attrs) { this.tag = tag; this.attrs = attrs; }

    String attr(String name) { String v = attrs.get(name); return v == null ? "" : v; }
    boolean is(String cls) { return Arrays.asList(attr("class").split("\\s+")).contains(cls); }

    static String unescape(String s) {
        if (s.indexOf('&') >= 0) {
            Matcher m = ENTITY.matcher(s);
            StringBuffer b = new StringBuffer();
            while (m.find()) {
                String e = m.group(1), r = m.group();
                if (e.charAt(0) == '#') {
                    boolean hex = e.length() > 1 && (e.charAt(1) | 32) == 'x';
                    try { r = new String(Character.toChars(Integer.parseInt(e.substring(hex ? 2 : 1), hex ? 16 : 10))); } catch (RuntimeException x) { /* left as it is */ }
                } else for (int i = 0; i < NAMED.length; i += 2) if (NAMED[i].equals(e)) r = NAMED[i + 1];
                m.appendReplacement(b, Matcher.quoteReplacement(r));
            }
            s = m.appendTail(b).toString();
        }
        return spaces(s);
    }

    /** The many kinds of space as the plain one, which the patterns look for. */
    static String spaces(String s) { return s.replaceAll("[\u00a0\u2000-\u200a\u202f\u205f\u3000]", " ").replaceAll("[\u200b-\u200f\u2060\ufeff]", ""); }

    static Html parse(String s) {
        Html root = new Html("#root", Collections.<String, String>emptyMap());
        List<Html> open = new ArrayList<>();
        open.add(root);
        for (int i = 0; i < s.length(); ) {
            Html top = open.get(open.size() - 1);
            int lt = s.indexOf('<', i);
            if (lt < 0) lt = s.length();
            if (lt > i) top.children.add(unescape(s.substring(i, lt)));
            if (lt == s.length()) break;
            if (s.startsWith("<!--", lt)) { int e = s.indexOf("-->", lt + 4); i = e < 0 ? s.length() : e + 3; continue; }
            char c = lt + 1 < s.length() ? s.charAt(lt + 1) : ' ';
            if (c != '/' && c != '!' && c != '?' && !(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z')) { top.children.add("<"); i = lt + 1; continue; }
            int gt = end(s, lt + 1);
            String t = s.substring(Math.min(lt + 1, gt), gt);
            i = gt + 1;
            if (c == '!' || c == '?') continue;
            int n = c == '/' ? 1 : 0, from = n;
            while (n < t.length() && !Character.isWhitespace(t.charAt(n)) && t.charAt(n) != '/') n++;
            String tag = t.substring(from, n).toLowerCase(Locale.ROOT);
            if (c == '/') {
                for (int k = open.size() - 1; k > 0; k--) if (open.get(k).tag.equals(tag)) { open.subList(k, open.size()).clear(); break; }
                continue;
            }
            if (SKIP.contains(tag)) {
                Matcher m = Pattern.compile("</" + tag + "\\s*>", Pattern.CASE_INSENSITIVE).matcher(s);
                i = m.find(Math.min(i, s.length())) ? m.end() : s.length();
                continue;
            }
            if (open.size() > 1 && closes(tag, top.tag)) { open.remove(open.size() - 1); top = open.get(open.size() - 1); }
            Map<String, String> a = new HashMap<>();
            Matcher m = ATTR.matcher(t.substring(n));
            while (m.find()) {
                String v = m.group(2) != null ? m.group(2) : m.group(3) != null ? m.group(3) : m.group(4);
                if (!a.containsKey(m.group(1))) a.put(m.group(1).toLowerCase(Locale.ROOT), v == null ? "" : unescape(v));
            }
            Html h = new Html(tag, a);
            top.children.add(h);
            if (!VOID.contains(tag) && !t.endsWith("/") && open.size() < 256) open.add(h);
        }
        return root;
    }

    /** Where the tag that starts before [i] ends, quotes considered. */
    private static int end(String s, int i) {
        char q = 0;
        for (; i < s.length(); i++) {
            char c = s.charAt(i);
            if (q != 0) { if (c == q) q = 0; }
            else if (c == '>') return i;
            else if ((c == '"' || c == '\'') && s.charAt(i - 1) == '=') q = c;
        }
        return s.length();
    }

    private static boolean closes(String tag, String open) {
        switch (tag) {
            case "p": case "li": case "option": return open.equals(tag);
            case "tr": return open.equals("tr") || open.equals("td") || open.equals("th");
            case "td": case "th": return open.equals("td") || open.equals("th");
            default: return false;
        }
    }

    /** Elements inside in document order, this one included; null stands for any. */
    List<Html> all(String tag, String cls, String id) {
        List<Html> l = new ArrayList<>();
        collect(l, tag, cls, id);
        return l;
    }

    private void collect(List<Html> l, String tag, String cls, String id) {
        if ((tag == null || tag.equals(this.tag)) && (cls == null || is(cls)) && (id == null || id.equals(attrs.get("id")))) l.add(this);
        for (Object o : children) if (o instanceof Html) ((Html) o).collect(l, tag, cls, id);
    }

    Html first(String tag, String cls, String id) {
        List<Html> l = all(tag, cls, id);
        return l.isEmpty() ? null : l.get(0);
    }

    List<Html> elements() {
        List<Html> l = new ArrayList<>();
        for (Object o : children) if (o instanceof Html) l.add((Html) o);
        return l;
    }

    String text() {
        StringBuilder b = new StringBuilder();
        text(b);
        return b.toString().replaceAll("\\s+", " ").trim();
    }

    private void text(StringBuilder b) {
        boolean block = BLOCK.contains(tag);
        if (block) b.append(' ');
        for (Object o : children) if (o instanceof Html) ((Html) o).text(b); else b.append(o);
        if (block) b.append(' ');
    }

    /** The text with a line for every one of [breaks]; hr is a line of its own, "\f". */
    List<String> lines(String... breaks) {
        StringBuilder b = new StringBuilder();
        lines(b, Arrays.asList(breaks));
        List<String> l = new ArrayList<>();
        for (String s : b.toString().split("\n")) {
            if (s.equals("\f")) l.add(s);
            else if (!(s = s.replaceAll("\\s+", " ").trim()).isEmpty()) l.add(s);
        }
        return l;
    }

    private void lines(StringBuilder b, List<String> breaks) {
        if (tag.equals("hr")) b.append("\n\f\n");
        boolean k = breaks.contains(tag);
        if (k) b.append('\n');
        for (Object o : children) if (o instanceof Html) ((Html) o).lines(b, breaks); else b.append(((String) o).replace('\n', ' ').replace('\f', ' '));
        if (k && !tag.equals("br")) b.append('\n');
    }
}
