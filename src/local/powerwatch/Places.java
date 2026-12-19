package local.powerwatch;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds the outage group of an address in the directory of its operator, step by step. After ukraine-energy-monitor (MIT, see THIRD_PARTY.md). */
final class Places {
    /** The part of an address a step asks for. A branch of the operator is picked from the whole list, the rest are typed. */
    enum Step { BRANCH, CITY, STREET, HOUSE }

    static final class Choice {
        final String id, name;
        Choice(String id, String name) { this.id = id; this.name = name; }
    }

    private static final String YASNO = "https://app.yasno.ua/api/blackout-service/public/shutdowns/addresses/v2/",
        LVIV = "https://power-api.loe.lviv.ua/api/", TERNOPIL = "https://api-poweron.toe.com.ua/api/",
        MYKOLAIV = "https://off.energy.mk.ua/api/addr/", POLTAVA = "https://www.poe.pl.ua/";
    private static final String[] JSON = {"Accept", "application/json"};

    /** Empty for an operator whose directory isn't open: there the group is picked from the list. */
    static Step[] steps(String operator) {
        switch (operator) {
            case "dtek-kem": return new Step[] {Step.STREET, Step.HOUSE};
            case "dtek-dnem": case "cek": case "lviv-oe": case "ternopil-oe": return new Step[] {Step.CITY, Step.STREET, Step.HOUSE};
            case "mykolaiv-oe": case "poltava-oe": return Step.values();
            default: return new Step[0];
        }
    }

    /** From how many letters on the directory can be asked; 0 when it lists everything. */
    static int least(String operator, int step) {
        Step s = steps(operator)[step];
        if (operator.equals("mykolaiv-oe") || operator.equals("poltava-oe") || s == Step.HOUSE) return 0;
        return operator.equals("lviv-oe") || operator.equals("ternopil-oe") ? 2 : 3;
    }

    /** What fits [query] at the next step after [path], the closest first. A house number after a street does no harm. Blocks. */
    static List<Choice> options(String operator, List<String> path, String query, Sources.Web w) throws IOException {
        Step step = steps(operator)[path.size()];
        String last = path.isEmpty() ? "" : path.get(path.size() - 1);
        if (step != Step.HOUSE && longest(query).length() < least(operator, path.size())) return new ArrayList<>();
        List<Choice> l;
        switch (operator) {
            case "lviv-oe": case "ternopil-oe": {
                String base = operator.equals("lviv-oe") ? LVIV : TERNOPIL;
                if (step == Step.HOUSE) { l = new ArrayList<>(); for (String b : buildings(operator, path, w).keySet()) l.add(new Choice(b, b)); }
                else l = named(w.get(base + (step == Step.CITY ? "pw_cities?pagination=false" : "pw_streets?pagination=false&city.id=" + last)
                    + "&name=" + url(longest(query)), null, JSON), "id", "name");
                break;
            }
            case "mykolaiv-oe": {
                String[] f = {"filii idfilial fullname", "filii/" + last + "/ns idnaspunkt naznaspunkt", "ns/" + last + "/street idstreet nazstreet", "street/" + last + "/dom iddom nazdom"};
                String[] p = f[path.size()].split(" ");
                l = named(w.get(MYKOLAIV + p[0], null, JSON), p[1], p[2]);
                break;
            }
            case "poltava-oe": l = step == Step.BRANCH ? branches(w.get(POLTAVA + "disconnection/power-outages/", null)) : poltava(path, w); break;
            default: {
                // The directory writes "8А" where people type "8-а".
                String number = query.replaceAll("^\\D+|(?<=\\d)\\D.*", "");
                l = yasno(step, operator, path, step != Step.HOUSE ? bare(query) : number, w);
                if (l.isEmpty() && step != Step.HOUSE && !longest(query).equals(bare(query))) l = yasno(step, operator, path, longest(query), w);
            }
        }
        List<Choice> found = pick(l, query);
        if (!found.isEmpty()) return found;
        // A house that isn't there as written: those with the same number. A street: without the house.
        return pick(l, step == Step.HOUSE ? query.replaceAll("^\\D+|(?<=\\d)\\D.*", "") : street(query));
    }

    /** The group such as 4.1, or an empty string when the directory has none for the address. */
    static String group(String operator, List<String> path, Sources.Web w) throws IOException {
        if (path.size() != steps(operator).length) throw new IOException("an incomplete address");
        String last = path.get(path.size() - 1);
        switch (operator) {
            case "lviv-oe": case "ternopil-oe": {
                String g = buildings(operator, path, w).get(last);
                return g == null ? "" : g;
            }
            case "mykolaiv-oe":
                for (Object o : Json.need(Json.parse(w.get(MYKOLAIV + "dom/" + last + "/outage-queue", null, JSON))))
                    if (Json.str(o, "outageType", "name").equals("ГПВ")) return known(operator, Json.str(o, "outage", "name"));
                return "";
            case "poltava-oe": {
                List<Object> l = Json.need(Json.parse(w.post(POLTAVA + "customs/disconnectinforesult-cabinet.php", "disconn",
                    "{\"cityid\": \"" + path.get(1) + "\", \"streerid\": \"" + path.get(2) + "\", \"house\": \"" + last.replaceAll("[\"\\\\]", "") + "\"}")));
                return l.isEmpty() ? "" : known(operator, Json.str(l.get(0), "gp_qnum_1") + "." + Json.str(l.get(0), "gp_qnum_2"));
            }
            default: {
                Object o = Json.parse(w.get(yasno("group", operator, path), null, JSON));
                return known(operator, Json.str(o, "group") + "." + Json.str(o, "subgroup"));
            }
        }
    }

    private static String known(String operator, String group) {
        group = group.trim().replaceAll("\\s*[,/-]\\s*", ".");
        return Arrays.asList(Sources.operator(operator).groups).contains(group) ? group : "";
    }

    private static String yasno(String what, String operator, List<String> path) {
        String[] names = path.size() > 2 || !operator.equals("dtek-kem") ? new String[] {"cityId", "streetId", "houseId"} : new String[] {"streetId", "houseId"};
        StringBuilder b = new StringBuilder(YASNO).append(what).append(operator.equals("dtek-kem") ? "?regionId=25&dsoId=902" : operator.equals("cek") ? "?regionId=3&dsoId=303" : "?regionId=3&dsoId=301");
        for (int i = 0; i < path.size(); i++) b.append('&').append(names[i]).append('=').append(path.get(i));
        return b.toString();
    }

    private static List<Choice> yasno(Step step, String operator, List<String> path, String query, Sources.Web w) throws IOException {
        if (step != Step.HOUSE && query.length() < 3) return new ArrayList<>();
        return named(w.get(yasno(step == Step.CITY ? "cities" : step == Step.STREET ? "streets" : "houses", operator, path) + "&query=" + url(query), null, JSON), "id", "value");
    }

    /** A list, or the members of a collection, with the community after the names that have one. */
    private static List<Choice> named(String json, String id, String name) throws IOException {
        Object o = Json.parse(json);
        List<Choice> l = new ArrayList<>();
        for (Object x : Json.need(o instanceof List ? o : Json.get(o, "hydra:member"))) {
            String i = Json.str(x, id), n = Html.spaces(Json.str(x, name)), community = Json.str(x, "otg", "name");
            if (i.matches("\\d{1,12}") && !n.isEmpty()) l.add(new Choice(i, community.isEmpty() ? n : n + " (" + community + " громада)"));
        }
        return l;
    }

    private static String street = "";
    private static long streetAt;
    private static Map<String, String> houses;

    /** The houses of a street with the group most of their consumers have, or an empty string. Kept while one is being chosen: a long list takes a while. */
    private static synchronized Map<String, String> buildings(String operator, List<String> path, Sources.Web w) throws IOException {
        String key = operator + " " + path.get(0) + " " + path.get(1);
        if (!key.equals(street) || System.nanoTime() - streetAt > 300_000_000_000L) {
            houses = load(operator, path, w);
            street = key;
            streetAt = System.nanoTime();
        }
        return houses;
    }

    private static Map<String, String> load(String operator, List<String> path, Sources.Web w) throws IOException {
        String ids = "=" + path.get(0), street = "=" + path.get(1);
        boolean lviv = operator.equals("lviv-oe");
        // A row for each consumer: over 2 MB for a long street.
        String json = w.get(lviv ? LVIV + "pw_accounts?pagination=false&city.id" + ids + "&street.id" + street : TERNOPIL + "pw-accounts/building-names?cityId" + ids + "&streetId" + street, null, JSON);
        Object o = Json.parse(json, new HashSet<>(Arrays.asList("buildingName", "chergGpv", "buildingNames", "hydra:member")));
        Map<String, Map<String, Integer>> count = new LinkedHashMap<>();
        for (Object x : Json.need(o instanceof List ? o : Json.get(o, lviv ? "hydra:member" : "buildingNames"))) {
            String n = Html.spaces(Json.str(x, "buildingName")), g = known(operator, Json.str(x, "chergGpv"));
            if (n.isEmpty() || n.length() > 30) continue;
            Map<String, Integer> m = count.get(n);
            if (m == null) count.put(n, m = new LinkedHashMap<>());
            if (!g.isEmpty()) m.put(g, (m.containsKey(g) ? m.get(g) : 0) + 1);
        }
        Map<String, String> l = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, Integer>> e : count.entrySet()) {
            String best = "";
            for (String g : e.getValue().keySet()) if (best.isEmpty() || e.getValue().get(g) > e.getValue().get(best)) best = g;
            l.put(e.getKey(), best);
        }
        return l;
    }

    private static List<Choice> branches(String page) throws IOException {
        Html select = Html.parse(page).first("select", null, "input-filial-main");
        if (select == null) throw new IOException("no list on the page");
        List<Choice> l = new ArrayList<>();
        for (Html o : select.all("option", null, null)) if (o.attr("value").matches("[1-9]\\d{0,11}")) l.add(new Choice(o.attr("value"), o.text()));
        return l;
    }

    private static List<Choice> poltava(List<String> path, Sources.Web w) throws IOException {
        int n = path.size();
        String json = w.post(POLTAVA + "customs/search-disconnection-cabinet.php", "disconn", "{\"operation_type\": \"" + new String[] {"city", "street", "building"}[n - 1]
            + "\", \"filial_id\": \"" + path.get(0) + "\", \"city_id\": \"" + (n > 1 ? path.get(1) : "") + "\", \"street_id\": \"" + (n > 2 ? path.get(2) : "") + "\"}");
        if (n < 3) return named(json, "instance_id", "instance_name");
        // The houses are numbered from 1 on, and the group is asked for by the name.
        List<Choice> l = new ArrayList<>();
        for (Object o : Json.need(Json.parse(json))) { String s = Html.spaces(Json.str(o, "instance_name")); if (!s.isEmpty()) l.add(new Choice(s, s)); }
        return l;
    }

    // ---- Words.

    private static final HashSet<String> KINDS = new HashSet<>(Arrays.asList(("вулиця вул проспект просп пр-т пр провулок пров бульвар бульв бул площа пл набережна наб "
        + "узвіз шосе місто м село с селище смт с-ще будинок буд № київ").split(" ")));

    /** Without the kinds wherever they stand: "вул. Руська" and "Руська вулиця" are "Руська". A name made of them only stays. */
    static String bare(String s) {
        StringBuilder b = new StringBuilder();
        s = s.trim().replaceAll("[\\s,.\\u2116]+", " ").trim();
        for (String w : s.split(" ")) if (!KINDS.contains(w.toLowerCase(Locale.ROOT))) b.append(b.length() == 0 ? "" : " ").append(w);
        return b.length() == 0 ? s : b.toString();
    }

    private static final Pattern LAST = Pattern.compile("^(.*\\p{L}{2}.*) (\\d+\\s?[-/]?\\s?[\\p{L}\\d]{0,3})$");
    /** A house number typed after the street, or an empty string. */
    static String house(String s) { Matcher m = LAST.matcher(bare(s)); return m.matches() ? m.group(2) : ""; }
    /** The street without that number. */
    static String street(String s) { Matcher m = LAST.matcher(bare(s)); return m.matches() ? m.group(1) : bare(s); }

    /** The directories look for one piece of text, so the longest word is the surest. */
    static String longest(String s) {
        String best = "";
        for (String w : bare(s).split("\\s+")) if (w.length() > best.length()) best = w;
        return best;
    }
    static String url(String s) { try { return java.net.URLEncoder.encode(s, "UTF-8"); } catch (java.io.UnsupportedEncodingException e) { throw new IllegalStateException(e); } }

    /** Android before 8 has none in java.util. */
    static String base64(String s) {
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        byte[] b;
        try { b = s.getBytes("UTF-8"); } catch (java.io.UnsupportedEncodingException e) { throw new IllegalStateException(e); }
        StringBuilder o = new StringBuilder();
        for (int i = 0; i < b.length; i += 3) {
            int v = (b[i] & 255) << 16 | (i + 1 < b.length ? (b[i + 1] & 255) << 8 : 0) | (i + 2 < b.length ? b[i + 2] & 255 : 0);
            for (int k = 0; k < 4; k++) o.append(i + k > b.length ? '=' : abc.charAt(v >> (18 - 6 * k) & 63));
        }
        return o.toString();
    }

    private static String community(String name) { return name.replaceAll(" \\([^()]* громада\\)$", ""); }

    /** Those that have every word of [query]: the very one first, then those that start with it, then the rest. */
    static List<Choice> pick(List<Choice> all, String query) {
        String whole = PlanCore.compact(bare(query)), kind = kind(query);
        List<Choice> l = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (Choice c : all) {
            String name = PlanCore.compact(c.name);
            boolean has = true;
            for (String w : bare(query).split("\\s+")) has &= name.contains(PlanCore.compact(w));
            if (has && seen.add(c.id)) l.add(c);
        }
        Collections.sort(l, (a, b) -> {
            int x = rank(a, whole), y = rank(b, whole);
            if (x != y) return x - y;
            boolean p = !kind.isEmpty() && kind.equals(kind(a.name)), q = !kind.isEmpty() && kind.equals(kind(b.name));
            return p != q ? p ? -1 : 1 : key(a.name).compareTo(key(b.name));
        });
        return l;
    }
    private static final String[] SAME = {"вулиця вул", "проспект просп пр-т пр", "провулок пров", "бульвар бульв бул", "площа пл", "набережна наб"};
    /** Which of those the text has, or an empty string. */
    private static String kind(String s) {
        for (String w : s.toLowerCase(Locale.ROOT).split("[\\s,.]+")) for (String k : SAME) if (Arrays.asList(k.split(" ")).contains(w)) return k;
        return "";
    }
    private static int rank(Choice c, String whole) {
        String n = PlanCore.compact(bare(community(c.name)));
        return n.equals(whole) ? 0 : n.startsWith(whole) ? 1 : 2;
    }

    private static final Pattern NUMBER = Pattern.compile("\\d{1,9}");
    /** "2" goes before "10". */
    private static String key(String s) {
        Matcher m = NUMBER.matcher(bare(s).toLowerCase(Locale.ROOT).replace('і', 'и'));
        StringBuffer b = new StringBuffer();
        while (m.find()) m.appendReplacement(b, String.format(Locale.US, "%09d", Long.parseLong(m.group())));
        return m.appendTail(b).toString();
    }
}
