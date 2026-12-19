package local.powerwatch;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where every operator of Ukraine publishes its outage schedule and how to read it. No Android here: the tests run it on a PC.
 * The sources and their formats are from github.com/fastiuk/ukraine-energy-monitor (MIT, see THIRD_PARTY.md).
 * What can't be read surely is an unknown day, never a guess.
 */
final class Sources {
    /** The network, so that the tests can do without one. Every call fails with an IOException unless the site answered 200. */
    interface Web {
        /** [charset] is null for UTF-8; [headers] are names and values by turns. */
        String get(String url, String charset, String... headers) throws IOException;
        /** One form field. */
        String post(String url, String name, String value) throws IOException;
        Pics.Pic png(String url) throws IOException;
    }

    static final class Region {
        final String name; final String[] operators;
        Region(String name, String... operators) { this.name = name; this.operators = operators; }
    }

    /** Operators with the same id as in ukraine-energy-monitor. Those without a schedule have no groups. */
    static final class Operator {
        final String id, name, site; final String[] groups;
        Operator(String id, String name, String site, String... groups) { this.id = id; this.name = name; this.site = site; this.groups = groups; }
    }

    private static String[] row(int n) { String[] g = new String[n]; for (int i = 0; i < n; i++) g[i] = (i + 1) + ".1"; return g; }
    static final String[] SIX = {"1.1", "1.2", "2.1", "2.2", "3.1", "3.2", "4.1", "4.2", "5.1", "5.2", "6.1", "6.2"};
    private static final String[] TWELVE = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12"};

    static final Operator[] OPERATORS = {
        new Operator("dtek-kem", "ДТЕК Київські електромережі", "dtek-kem.com.ua", row(60)),
        new Operator("dtek-krem", "ДТЕК Київські регіональні електромережі", "dtek-krem.com.ua", SIX),
        new Operator("vinnytsia-oe", "Вінницяобленерго", "disconnection.voe.com.ua"),
        new Operator("volyn-oe", "Волиньобленерго", "energy.volyn.ua", SIX),
        new Operator("dtek-dnem", "ДТЕК Дніпровські електромережі", "dtek-dnem.com.ua", row(18)),
        new Operator("cek", "ЦЕК", "cek.dp.ua", SIX),
        new Operator("dtek-dem", "ДТЕК Донецькі електромережі", "dtek-dem.com.ua"),
        new Operator("zhytomyr-oe", "Житомиробленерго", "ztoe.com.ua", SIX),
        new Operator("zakarpattia-oe", "Закарпаттяобленерго", "zakarpat.energy", SIX),
        new Operator("zaporizhzhia-oe", "Запоріжжяобленерго", "zoe.com.ua", SIX),
        new Operator("prykarpattia-oe", "Прикарпаттяобленерго", "svitlo.oe.if.ua", SIX),
        new Operator("kirovohrad-oe", "Кіровоградобленерго", "kiroe.com.ua", SIX),
        new Operator("lviv-oe", "Львівобленерго", "poweron.loe.lviv.ua", SIX),
        new Operator("mykolaiv-oe", "Миколаївобленерго", "off.energy.mk.ua", SIX),
        new Operator("dtek-oem", "ДТЕК Одеські електромережі", "dtek-oem.com.ua", SIX),
        new Operator("poltava-oe", "Полтаваобленерго", "poe.pl.ua", SIX),
        new Operator("rivne-oe", "Рівнеобленерго", "roe.vsei.ua", SIX),
        new Operator("sumy-oe", "Сумиобленерго", "soe.com.ua", SIX),
        new Operator("ternopil-oe", "Тернопільобленерго", "poweron.toe.com.ua", SIX),
        new Operator("kharkiv-oe", "Харківобленерго", "oblenergo.kharkiv.ua", SIX),
        new Operator("kherson-oe", "Херсонобленерго", "ksoe.com.ua"),
        new Operator("khmelnytskyi-oe", "Хмельницькобленерго", "hoe.com.ua", SIX),
        new Operator("cherkasy-oe", "Черкасиобленерго", "cherkasyoblenergo.com", SIX),
        new Operator("chernivtsi-oe", "Чернівціобленерго", "oblenergo.cv.ua", TWELVE),
        new Operator("chernihiv-oe", "Чернігівобленерго", "chernihivoblenergo.com.ua"),
    };

    /** Without operators: occupied or nothing is published there. */
    static final Region[] REGIONS = {
        new Region("м. Київ", "dtek-kem"), new Region("АР Крим"), new Region("Вінницька", "vinnytsia-oe"), new Region("Волинська", "volyn-oe"),
        new Region("Дніпропетровська", "dtek-dnem", "cek"), new Region("Донецька", "dtek-dem"), new Region("Житомирська", "zhytomyr-oe"),
        new Region("Закарпатська", "zakarpattia-oe"), new Region("Запорізька", "zaporizhzhia-oe"), new Region("Івано-Франківська", "prykarpattia-oe"),
        new Region("Київська", "dtek-krem"), new Region("Кіровоградська", "kirovohrad-oe"), new Region("Луганська"), new Region("Львівська", "lviv-oe"),
        new Region("Миколаївська", "mykolaiv-oe"), new Region("Одеська", "dtek-oem"), new Region("Полтавська", "poltava-oe"), new Region("Рівненська", "rivne-oe"),
        new Region("м. Севастополь"), new Region("Сумська", "sumy-oe"), new Region("Тернопільська", "ternopil-oe"), new Region("Харківська", "kharkiv-oe"),
        new Region("Херсонська", "kherson-oe"), new Region("Хмельницька", "khmelnytskyi-oe"), new Region("Черкаська", "cherkasy-oe"),
        new Region("Чернівецька", "chernivtsi-oe"), new Region("Чернігівська", "chernihiv-oe"),
    };

    static Operator operator(String id) { for (Operator o : OPERATORS) if (o.id.equals(id)) return o; return null; }

    // ---- What a source says: days by group.

    static final class Out {
        /** Read from another place than usual, which may lag behind. */
        boolean spare;
        final Map<String, TreeMap<String, PlanCore.Day>> groups = new TreeMap<>();
        void put(String group, String date, PlanCore.Day d) {
            TreeMap<String, PlanCore.Day> m = groups.get(group);
            if (m == null) groups.put(group, m = new TreeMap<>());
            m.put(date, d);
        }
        void putAll(String date, Map<String, PlanCore.Day> day) { for (Map.Entry<String, PlanCore.Day> e : day.entrySet()) put(e.getKey(), date, e.getValue()); }
    }

    private static PlanCore.Day unknown(String date) { return new PlanCore.Day(PlanCore.at(date, 0), PlanCore.at(date, 1440), false, false); }
    private static PlanCore.Day emergency(String date) { return new PlanCore.Day(PlanCore.at(date, 0), PlanCore.at(date, 1440), false, true); }
    private static PlanCore.Day none(String date) { return day(date, new ArrayList<int[]>()); }

    /** Outages as minutes of the day; an end past 1440 is after midnight. */
    static PlanCore.Day day(String date, List<int[]> off) {
        PlanCore.Day d = new PlanCore.Day(PlanCore.at(date, 0), PlanCore.at(date, 1440), true, false);
        for (int[] o : PlanCore.join(off)) d.off.add(new long[] {PlanCore.at(date, o[0]), PlanCore.at(date, o[1])});
        return d;
    }

    static final int ON = 0, OFF = 1, MAYBE = 2, BAD = -1;

    /** From 48 half hours. One that only may be without power isn't an outage. */
    static PlanCore.Day slots(String date, List<Integer> s) {
        if (s.size() != 48 || s.contains(BAD)) return unknown(date);
        List<int[]> off = new ArrayList<>();
        for (int i = 0; i < 48; i++) if (s.get(i) == OFF) off.add(new int[] {i * 30, i * 30 + 30});
        return day(date, off);
    }

    private static Map<String, PlanCore.Day> each(String[] groups, PlanCore.Day d) {
        Map<String, PlanCore.Day> m = new TreeMap<>();
        for (String g : groups) m.put(g, d);
        return m;
    }

    // ---- Dates and text.

    static Pattern re(String s) { return Pattern.compile(s, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE); }
    private static int n(String s) { return Integer.parseInt(s); }

    static String date(long at) {
        Calendar c = Calendar.getInstance(PlanCore.KYIV, Locale.US);
        c.setTimeInMillis(at);
        return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }
    /** "" when there is no such day. */
    static String date(String y, String m, String d) {
        String s = String.format(Locale.US, "%04d-%02d-%02d", n(y), n(m), n(d));
        return date(PlanCore.at(s, 720)).equals(s) ? s : "";
    }
    static String tomorrow(String date) { return date(PlanCore.at(date, 1440 + 720)); }
    private static String yesterday(String date) { return date(PlanCore.at(date, 0) - 3_600_000); }
    /** Day, month and year in three groups from [g] on. */
    private static String dots(Matcher m, int g) { return date(m.group(g + 2), m.group(g + 1), m.group(g)); }

    private static final Pattern ISO = Pattern.compile("(\\d{4}-\\d\\d-\\d\\d)[T ](\\d\\d):(\\d\\d)(?::(\\d\\d)(?:\\.\\d+)?)?(Z|[+-]\\d\\d:?\\d\\d)?");
    /** Kyiv time when there is no zone; 0 when it isn't a time. */
    static long iso(String s) {
        Matcher m = ISO.matcher(s);
        if (!m.matches()) return 0;
        int minutes = n(m.group(2)) * 60 + n(m.group(3)), sec = m.group(4) == null ? 0 : n(m.group(4));
        String z = m.group(5);
        if (z == null) return PlanCore.at(m.group(1), minutes) + sec * 1000L;
        Calendar c = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"), Locale.US);
        c.clear();
        c.set(n(s.substring(0, 4)), n(s.substring(5, 7)) - 1, n(s.substring(8, 10)), 0, minutes, sec);
        if (z.equals("Z")) return c.getTimeInMillis();
        int off = n(z.substring(1, 3)) * 60 + n(z.substring(z.length() - 2));
        return c.getTimeInMillis() - (z.charAt(0) == '-' ? -off : off) * 60_000L;
    }

    private static final String MONTH = "січня|лютого|березня|квітня|травня|червня|липня|серпня|вересня|жовтня|листопада|грудня";
    private static final List<String> MONTHS = Arrays.asList(MONTH.split("\\|"));
    private static final Pattern DAY_MONTH = re("(?<!\\d)(\\d{1,2})\\s{1,3}(" + MONTH + ")");

    /** The first "17 жовтня" of the text, in the year that puts it closest to [near]; "" without one. */
    static String findDay(String text, String near) {
        Matcher m = DAY_MONTH.matcher(text);
        int month = m.find() ? MONTHS.indexOf(m.group(2).toLowerCase(Locale.ROOT)) + 1 : 0;
        String best = "";
        long gap = Long.MAX_VALUE;
        for (int y = n(near.substring(0, 4)) - 1, e = y + 2; y <= e && month > 0; y++) {
            String d = date("" + y, "" + month, m.group(1));
            long g = d.isEmpty() ? Long.MAX_VALUE : Math.abs(PlanCore.at(d, 720) - PlanCore.at(near, 720));
            if (g < gap) { gap = g; best = d; }
        }
        return best;
    }

    private static final Pattern INTERVAL = re("(?<!\\d)(\\d{1,2})[:.](\\d{2})\\s{0,3}(?:-|\u2013|\u2014|до|по|:)\\s{0,3}(\\d{1,2})[:.](\\d{2})(?!\\d)");
    private static final Pattern TIME = Pattern.compile("(?<!\\d)\\d{1,2}[:.]\\d{2}(?!\\d)");
    private static final Pattern GROUP_MARK = Pattern.compile("(?<![\\d:.,/])([1-6])\\s{0,2}[./]\\s{0,2}([12])(?!\\d)\\s{0,2}[:.)]?");
    private static final Pattern NO_OUTAGES = re("світло\\s{1,3}є|електроенергія\\s{1,3}є|без\\s{1,3}відключень|відключень\\s{1,3}(?:немає|не\\s{1,3}(?:буде|заплановано|передбачено|планується))|не\\s{1,3}відключа");

    /** "07:00-10:30; 17:30-21:00"; null without a valid one. "21:00-02:00" runs past midnight. */
    static List<int[]> intervals(String text) {
        List<int[]> l = new ArrayList<>();
        Matcher m = INTERVAL.matcher(text);
        while (m.find()) {
            int h1 = n(m.group(1)), m1 = n(m.group(2)), h2 = n(m.group(3)), m2 = n(m.group(4));
            if (h1 > 24 || h2 > 24 || m1 > 59 || m2 > 59) return null;
            int a = h1 * 60 + m1, b = h2 * 60 + m2;
            if (b <= a) b += 1440;
            if (b <= a) return null;
            l.add(new int[] {a, b});
        }
        return l.isEmpty() ? null : l;
    }

    /** With [strict] a time that belongs to no interval makes the day unknown instead of being left out. */
    private static PlanCore.Day sentence(String date, String text, boolean strict) {
        if (strict && TIME.matcher(INTERVAL.matcher(text).replaceAll("")).find()) return unknown(date);
        List<int[]> off = intervals(text);
        if (off == null && NO_OUTAGES.matcher(text).find()) off = new ArrayList<>();
        return off == null ? unknown(date) : day(date, off);
    }

    /** Groups of "1.1 07:00-10:30; 17:30-21:00", each up to the next one or the end of its line. */
    static Map<String, PlanCore.Day> groupText(String date, String text, boolean strict) { return groupText(GROUP_MARK, date, text, strict); }

    private static Map<String, PlanCore.Day> groupText(Pattern mark, String date, String text, boolean strict) {
        Map<String, PlanCore.Day> out = new TreeMap<>();
        Matcher m = mark.matcher(text);
        for (boolean more = m.find(); more; ) {
            String g = m.group(1) + "." + m.group(2);
            int from = m.end(), line = text.indexOf('\n', from);
            more = m.find();
            int to = more ? m.start() : text.length();
            out.put(g, sentence(date, text.substring(from, line >= 0 && line < to ? line : to), strict));
        }
        return out;
    }

    private static final String[] BLOCKS = "p div br li ul ol tr td th table h1 h2 h3 h4 h5 h6 article section".split(" ");
    private static String lines(String html) { return joined(Html.parse(html).lines(BLOCKS)); }
    private static String joined(List<String> l) { StringBuilder b = new StringBuilder(); for (String s : l) b.append(s).append('\n'); return b.toString(); }

    // ---- Reading.

    /** The schedule from today on. [group] and [path] are needed only where the site answers for one; a fallback is asked when the first fails. */
    static Out read(String operator, String group, String path, long now, Web w) throws IOException {
        try { return source(operator, group, path, now, w); }
        catch (IOException | RuntimeException e) {
            try {
                switch (operator) {
                    case "dtek-kem": return spare(mirror("kyiv", now, w));
                    case "dtek-dnem": return spare(mirror("dnipro", now, w));
                    case "dtek-oem": return spare(mirror("odesa", now, w));
                    case "kirovohrad-oe": return spare(kirovohrad(w.get("https://t.me/s/SvitloOleksandriyskohoRaionu", null)));
                    default: break;
                }
            } catch (IOException | RuntimeException second) { /* the first reason is the one to tell */ }
            throw e instanceof IOException ? (IOException) e : new IOException(e.toString());
        }
    }

    private static Out spare(Out o) { o.spare = true; return o; }

    private static Out source(String operator, String group, String path, long now, Web w) throws IOException {
        String today = date(now);
        Out o = new Out();
        switch (operator) {
            case "dtek-kem": return yasno(w.get(yasno(25, 902), null));
            case "dtek-dnem": return yasno(w.get(yasno(3, 301), null));
            case "cek": return yasno(w.get(yasno(3, 303), null));
            case "dtek-krem": return mirror("kyiv-region", now, w);
            case "dtek-oem": return dtekPage(w.get("https://www.dtek-oem.com.ua/ua/shutdowns", null, "Accept", "text/html", "Accept-Language", "uk"));
            case "lviv-oe": return lviv(w.get("https://api.loe.lviv.ua/api/menus?page=1&type=photo-grafic&_=" + now / 1000, null, "Accept", "application/ld+json"));
            case "mykolaiv-oe": {
                String b = "https://off.energy.mk.ua/api";
                return mykolaiv(w.get(b + "/outage-queue/by-type/3", null), w.get(b + "/schedule/time-series", null), w.get(b + "/v2/schedule/active", null));
            }
            case "prykarpattia-oe": return prykarpattia(w.get("https://be-svitlo.oe.if.ua/schedule-by-queue?queue=" + group, null, "Accept", "application/json"));
            case "ternopil-oe": return ternopil(path, today, w);
            case "cherkasy-oe": return cherkasy(today, w);
            case "chernivtsi-oe":
                for (String q : new String[] {"", "?next"}) chernivtsi(w.get("https://oblenergo.cv.ua/shutdowns/" + q, null), o);
                return o;
            case "rivne-oe": return rivne(w.get("https://www.roe.vsei.ua/disconnections", null));
            case "zaporizhzhia-oe": return zaporizhzhia(w.get("https://www.zoe.com.ua/outage/", null), today);
            case "zhytomyr-oe": return zhytomyr(w.get("https://www.ztoe.com.ua/unhooking-search.php", "windows-1251"), today);
            case "poltava-oe":
                for (String d : new String[] {today, tomorrow(today)}) poltava(w.post("https://www.poe.pl.ua/customs/newgpv-info.php", "seldate",
                    "{\"date_in\": \"" + d.substring(8) + "-" + d.substring(5, 7) + "-" + d.substring(0, 4) + "\"}"), d, o);
                return o;
            case "kharkiv-oe": return kharkiv(w.get("https://t.me/s/kharkivenergy", null), today);
            case "kirovohrad-oe": return kirovohrad(w.get("https://t.me/s/SvitloKropyvnytskyiMisto", null));
            case "khmelnytskyi-oe": return khmelnytskyi(today, w);
            case "volyn-oe": return volyn(today, w);
            case "zakarpattia-oe": return zakarpattia(today, w);
            case "sumy-oe": return sumy(today, w);
            default: throw new IOException("no source");
        }
    }

    // ---- YASNO and DTEK.

    private static String yasno(int region, int dso) { return "https://app.yasno.ua/api/blackout-service/public/shutdowns/regions/" + region + "/dsos/" + dso + "/planned-outages"; }

    static Out yasno(String json) throws IOException {
        Out out = new Out();
        Map<String, Object> groups = Json.map(Json.parse(json));
        if (groups.isEmpty()) throw new IOException("no groups");
        for (String g : groups.keySet()) for (String key : new String[] {"today", "tomorrow"}) {
            Object d = Json.get(groups.get(g), key);
            String status = Json.str(d, "status"), date = Json.str(d, "date");
            if (date.length() < 10 || status.equals("WaitingForSchedule")) continue;
            date = date.substring(0, 10);
            List<int[]> off = new ArrayList<>();
            List<Object> slots = Json.list(Json.get(d, "slots"));
            boolean good = status.equals("NoOutages") || status.equals("ScheduleApplies") && !slots.isEmpty();
            if (status.equals("ScheduleApplies")) for (Object o : slots) {
                String type = Json.str(o, "type");
                int a = Json.num(o, "start"), b = Json.num(o, "end");
                if (a < 0 || b <= a || b > 1440) good = false;
                else if (type.equals("Definite")) off.add(new int[] {a, b});
                else if (!type.equals("NotPlanned") && !type.startsWith("Possib") && !type.startsWith("Probab")) good = false;
            }
            out.put(g, date, good ? day(date, off) : status.equals("EmergencyShutdowns") ? emergency(date) : unknown(date));
        }
        return out;
    }

    private static Out mirror(String region, long now, Web w) throws IOException {
        return mirror(w.get("https://raw.githubusercontent.com/uapowerguardkit/outage-data-ua/main/data/" + region + ".json", null), now);
    }

    static Out mirror(String json, long now) throws IOException {
        Object o = Json.parse(json);
        if (Boolean.FALSE.equals(Json.get(o, "lastUpdateStatus", "ok"))) throw new IOException("the mirror failed to update");
        if (now - iso(Json.str(o, "lastUpdated")) > 3 * 3_600_000L) throw new IOException("the mirror is old");
        return fact(Json.get(o, "fact"));
    }

    static Out dtekPage(String page) throws IOException {
        int i = page.indexOf("DisconSchedule.fact"), b = i < 0 ? -1 : page.indexOf('{', i);
        if (b < 0 || b > i + 100) throw new IOException(page.contains("Incapsula") ? "blocked by the site" : "no schedule on the page");
        return fact(Json.at(page, b));
    }

    private static Out fact(Object fact) throws IOException {
        Out out = new Out();
        if (!Json.map(fact).containsKey("data")) throw new IOException("no data");
        for (Map.Entry<String, Object> day : Json.map(Json.get(fact, "data")).entrySet()) {
            String date = date(Long.parseLong(day.getKey()) * 1000);
            for (Map.Entry<String, Object> g : Json.map(day.getValue()).entrySet()) {
                if (!g.getKey().matches("GPV\\d{1,3}\\.\\d{1,2}")) continue;
                List<Integer> s = new ArrayList<>();
                for (int h = 1; h <= 24; h++) {
                    int a = BAD, b = BAD;
                    switch (Json.str(g.getValue(), "" + h)) {
                        case "yes": a = ON; b = ON; break;
                        case "no": a = OFF; b = OFF; break;
                        case "first": a = OFF; b = ON; break;
                        case "second": a = ON; b = OFF; break;
                        case "maybe": a = MAYBE; b = MAYBE; break;
                        case "mfirst": a = MAYBE; b = ON; break;
                        case "msecond": a = ON; b = MAYBE; break;
                        default: break;
                    }
                    s.add(a);
                    s.add(b);
                }
                out.put(g.getKey().substring(3), date, slots(date, s));
            }
        }
        return out;
    }

    // ---- JSON of the regional operators.

    private static final Pattern LVIV_DAY = re("графік(?!\\p{L})[^\\n]{0,200}?\\sна\\s+(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})");
    private static final Pattern LVIV_UPDATED = re("станом\\s+на\\s+(\\d{1,2}):(\\d{2})\\s+(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})");
    private static final Pattern LVIV_GROUP = re("Груп[аи]\\s+(\\d)\\s*\\.\\s*(\\d)\\.?");

    static Out lviv(String json) throws IOException {
        Object o = Json.parse(json), menu = null;
        for (Object m : Json.need(o instanceof List ? o : Json.get(o, "hydra:member"))) if (Json.str(m, "type").equals("photo-grafic")) { menu = m; break; }
        if (menu == null) throw new IOException("no schedule menu");
        Out out = new Out();
        Map<String, Long> newest = new TreeMap<>();
        for (Object item : Json.list(Json.get(menu, "menuItems"))) {
            String text = lines(Json.str(item, "rawHtml"));
            Matcher m = LVIV_DAY.matcher(text), u = LVIV_UPDATED.matcher(text);
            String date = m.find() ? dots(m, 1) : "";
            if (date.isEmpty()) continue;
            String ud = u.find() ? dots(u, 3) : "";
            long at = ud.isEmpty() ? 0 : PlanCore.at(ud, n(u.group(1)) * 60 + n(u.group(2)));
            if (newest.containsKey(date) && at <= newest.get(date) && newest.get(date) != 0) continue;
            newest.put(date, at);
            out.putAll(date, groupText(LVIV_GROUP, date, text, true));
        }
        return out;
    }

    static Out mykolaiv(String queues, String series, String active) throws IOException {
        Map<Integer, String> names = new TreeMap<>();
        Map<Integer, int[]> slots = new TreeMap<>();
        for (Object q : Json.need(Json.parse(queues))) if (Json.str(q, "name").matches("\\d\\.\\d")) names.put(Json.num(q, "id"), Json.str(q, "name"));
        Pattern hm = Pattern.compile("(\\d\\d):(\\d\\d)(?::\\d\\d)?");
        for (Object s : Json.need(Json.parse(series))) {
            Matcher a = hm.matcher(Json.str(s, "start")), b = hm.matcher(Json.str(s, "end"));
            if (!a.matches() || !b.matches()) continue;
            int end = n(b.group(1)) * 60 + n(b.group(2));
            slots.put(Json.num(s, "id"), new int[] {n(a.group(1)) * 60 + n(a.group(2)), end == 0 ? 1440 : end});
        }
        if (names.isEmpty() || slots.isEmpty()) throw new IOException("no queues or hours");
        Out out = new Out();
        for (Object item : Json.need(Json.parse(active))) {
            long from = iso(Json.str(item, "from"));
            if (from == 0) throw new IOException("a schedule without a day");
            String date = date(from);
            Map<String, List<int[]>> off = new TreeMap<>();
            List<String> bad = new ArrayList<>();
            for (String g : names.values()) off.put(g, new ArrayList<int[]>());
            for (Object c : Json.need(Json.get(item, "series"))) {
                String g = names.get(Json.num(c, "outage_queue_id")), type = Json.str(c, "type");
                if (g == null) continue;
                int[] slot = slots.get(Json.num(c, "time_series_id"));
                if (slot == null || !type.matches("OFF|SURE_OFF|PROBABLY_OFF|ENABLE")) bad.add(g);
                else if (type.equals("OFF") || type.equals("SURE_OFF")) off.get(g).add(slot);
            }
            for (String g : off.keySet()) out.put(g, date, bad.contains(g) ? unknown(date) : day(date, off.get(g)));
        }
        return out;
    }

    static Out prykarpattia(String json) throws IOException {
        Out out = new Out();
        for (Object item : Json.need(Json.parse(json))) {
            Matcher m = DATE.matcher(Json.str(item, "eventDate"));
            String date = m.matches() ? dots(m, 1) : "";
            if (date.isEmpty()) throw new IOException("a day without a date");
            for (Map.Entry<String, Object> q : Json.map(Json.get(item, "queues")).entrySet()) {
                List<int[]> off = new ArrayList<>();
                boolean good = q.getValue() instanceof List;
                for (Object i : Json.list(q.getValue())) {
                    List<int[]> l = intervals(Json.str(i, "from") + "-" + Json.str(i, "to"));
                    if (l == null) good = false; else off.addAll(l);
                }
                out.put(q.getKey(), date, good ? day(date, off) : unknown(date));
            }
        }
        return out;
    }

    /** The site answers only for an address: "city|street|building". */
    private static Out ternopil(String path, String today, Web w) throws IOException {
        String[] p = path.split("\\|");
        if (p.length != 3) throw new IOException("no address");
        return ternopil(w.get("https://api-poweron.toe.com.ua/api/a_gpv_g?after=" + yesterday(today) + "T12:00:00%2B00:00&before=" + tomorrow(today)
            + "T00:00:00%2B00:00&time=" + Places.url((p[0] + p[1] + p[2]).replace("/", "")), null,
            "Accept", "application/ld+json", "X-debug-key", Places.base64(p[0] + "/" + p[1] + "/" + p[2])));
    }

    static Out ternopil(String json) throws IOException {
        Out out = new Out();
        Map<String, Long> newest = new TreeMap<>();
        for (Object m : Json.list(Json.get(Json.parse(json), "hydra:member"))) {
            long from = iso(Json.str(m, "dateGraph")), made = iso(Json.str(m, "dateCreate"));
            if (from == 0) throw new IOException("a schedule without a day");
            String date = date(from);
            if (newest.containsKey(date) && made < newest.get(date)) continue;
            newest.put(date, made);
            for (Map.Entry<String, Object> g : Json.map(Json.get(m, "dataJson")).entrySet()) {
                List<Integer> s = new ArrayList<>();
                for (int i = 0; i < 48; i++) {
                    String v = Json.str(g.getValue(), "times", String.format(Locale.US, "%02d:%02d", i / 2, i % 2 * 30));
                    s.add(v.equals("0") ? ON : v.equals("1") ? OFF : v.equals("10") ? MAYBE : BAD);
                }
                out.put(g.getKey(), date, slots(date, s));
            }
        }
        return out;
    }

    private static final Pattern GPV = re("графік\\p{L}{0,2}\\s{1,3}погодинних\\s{1,3}відключень");
    private static final Pattern NOT_APPLIED = re("не\\s{1,3}(?:застосов|діят|плану|будуть)");

    private static Out cherkasy(String today, Web w) throws IOException {
        String base = "https://www.cherkasyoblenergo.com/api/v1/posts/";
        Out out = new Out();
        for (Map.Entry<String, String> e : cherkasyPosts(w.get(base + "main?lang=uk&limit=200", null), today).entrySet())
            out.putAll(e.getKey(), cherkasyPost(w.get(base + e.getValue() + "?lang=uk", null), e.getKey()));
        return out;
    }

    /** The newest post for today and for tomorrow. */
    static Map<String, String> cherkasyPosts(String json, String today) throws IOException {
        Map<String, String> slugs = new TreeMap<>();
        Map<String, Long> newest = new TreeMap<>();
        for (Object p : Json.need(Json.get(Json.parse(json), "data"))) {
            String title = Html.spaces(Json.str(p, "title")), slug = Json.str(p, "slug");
            long at = iso(Json.str(p, "publishedAt"));
            if (at == 0 || !slug.matches("[a-z0-9-]{1,200}") || !GPV.matcher(title).find()) continue;
            String date = findDay(title, date(at));
            if (!date.equals(today) && !date.equals(tomorrow(today)) || newest.containsKey(date) && newest.get(date) >= at) continue;
            newest.put(date, at);
            slugs.put(date, slug);
        }
        return slugs;
    }

    static Map<String, PlanCore.Day> cherkasyPost(String json, String date) throws IOException {
        Object c = Json.get(Json.parse(json), "data", "content");
        if (!(c instanceof String)) throw new IOException("an empty post");
        String text = lines((String) c);
        Map<String, PlanCore.Day> m = groupText(date, text, false);
        return m.isEmpty() && NOT_APPLIED.matcher(text).find() ? each(SIX, none(date)) : m;
    }

    // ---- Pages.

    private static final Pattern DATE = Pattern.compile("(\\d{2})\\.(\\d{2})\\.(\\d{4})");

    private static void ownDates(Html h, List<String> found) {
        for (Object o : h.children) {
            if (o instanceof Html) { if (!((Html) o).tag.equals("a")) ownDates((Html) o, found); continue; }
            Matcher m = DATE.matcher((String) o);
            while (m.find()) if (!found.contains(dots(m, 1))) found.add(dots(m, 1));
        }
    }

    /** The page's own day is the date outside a link; "?next" serves today until tomorrow is there. */
    static void chernivtsi(String page, Out out) throws IOException {
        Html root = Html.parse(page), title = root.first(null, null, "gsv_t");
        if (title == null) throw new IOException("no date on the page");
        List<String> dates = new ArrayList<>();
        ownDates(title, dates);
        if (dates.isEmpty() && !DATE.matcher(title.text()).find()) return;
        if (dates.size() != 1 || dates.get(0).isEmpty()) throw new IOException("the page's day isn't clear");
        boolean any = false;
        for (String g : TWELVE) {
            Html row = root.first(null, null, "inf" + g);
            if (row == null) continue;
            any = true;
            List<Integer> s = new ArrayList<>();
            for (Html c : row.elements()) {
                String t = c.text().toLowerCase(Locale.ROOT);
                s.add(t.equals("з") ? ON : t.equals("в") ? OFF : t.equals("мз") || t.equals("мв") ? MAYBE : BAD);
            }
            out.put(g, dates.get(0), slots(dates.get(0), s));
        }
        if (!any) throw new IOException("no groups on the page");
    }

    private static List<Html> cells(Html row, boolean heads) {
        List<Html> l = new ArrayList<>();
        for (Html c : row.elements()) if (c.tag.equals("td") || heads && c.tag.equals("th")) l.add(c);
        return l;
    }

    static Out rivne(String page) throws IOException {
        Html box = Html.parse(page).first(null, null, "fetched-data-container");
        if (box == null) throw new IOException("no table on the page");
        Out out = new Out();
        List<String> head = new ArrayList<>();
        for (Html row : box.all("tr", null, null)) {
            List<String> t = new ArrayList<>(), labels = new ArrayList<>();
            for (Html c : cells(row, true)) { t.add(c.text()); if (c.text().matches("\\d\\.\\d")) labels.add(c.text()); }
            if (labels.size() >= 6) { head = labels; continue; }
            Matcher m = t.isEmpty() ? null : DATE.matcher(t.get(0));
            if (m == null || !m.matches() || head.isEmpty()) continue;
            String date = dots(m, 1);
            if (date.isEmpty() || t.size() != head.size() + 1) throw new IOException("an unexpected table");
            for (int i = 0; i < head.size(); i++) {
                String s = t.get(i + 1);
                if (!s.toLowerCase(Locale.ROOT).equals("очікується")) out.put(head.get(i), date, s.matches("[-\u2013\u2014]?") ? none(date) : sentence(date, s, false));
            }
        }
        if (head.isEmpty()) throw new IOException("no groups in the table");
        return out;
    }

    private static final Pattern ZOE = re("ГПВ|погодинних\\s{1,3}відключень"), ZOE_BUSINESS = re("промисловост|бізнес|ГОП|обмеження\\s{1,3}потужност"),
        ZOE_NONE = re("не\\s{1,3}(?:заплановані|застосов|діят)"), ZOE_REST = re("решта\\s{1,3}черг[\\s\\S]{0,80}?не\\s{1,3}задіян");

    static Out zaporizhzhia(String page, String today) throws IOException {
        List<Html> articles = Html.parse(page).all("article", null, null);
        if (articles.isEmpty()) throw new IOException("no articles on the page");
        Out out = new Out();
        List<String> seen = new ArrayList<>();
        for (Html a : articles) {
            Html h = a.first("h2", null, null);
            String title = h == null ? "" : h.text();
            if (!ZOE.matcher(title).find() || ZOE_BUSINESS.matcher(title).find()) continue;
            String date = findDay(title, today);
            if (seen.contains(date) || !date.equals(today) && !date.equals(tomorrow(today))) continue;
            if (ZOE_NONE.matcher(title).find()) { seen.add(date); out.putAll(date, each(SIX, none(date))); continue; }
            Html body = a.first(null, "content", null);
            String text = joined((body == null ? a : body).lines("p", "br"));
            Map<String, PlanCore.Day> m = groupText(date, text, true);
            if (m.isEmpty()) continue;
            if (ZOE_REST.matcher(text).find()) for (String g : SIX) if (!m.containsKey(g)) m.put(g, none(date));
            seen.add(date);
            out.putAll(date, m);
        }
        return out;
    }

    private static final Pattern BACKGROUND = Pattern.compile("background:\\s{0,3}(#[0-9a-fA-F]{6})");
    private static final Pattern ZHYTOMYR_OFF = re("Графіки\\s{1,3}погодинних\\s{1,3}відключень[^.]{0,80}?не\\s{1,3}діють");

    static Out zhytomyr(String page, String today) throws IOException {
        Html root = Html.parse(page);
        Out out = new Out();
        String date = "";
        for (Html row : root.all("tr", null, null)) {
            String label = "", head = "";
            List<Integer> s = new ArrayList<>();
            for (Html c : cells(row, false)) {
                String t = c.text();
                Matcher m = DATE.matcher(c.attr("colspan").equals("48") ? t : "");
                if (m.matches()) head = dots(m, 1);
                if (label.isEmpty() && t.matches("\\d\\.\\d")) for (Html a : c.all("a", null, null)) if (a.attr("href").contains("pidcherga_id")) label = t;
                m = BACKGROUND.matcher(c.attr("style"));
                if (m.find()) s.add(m.group(1).equalsIgnoreCase("#ffffff") ? ON : m.group(1).equalsIgnoreCase("#ff3333") ? OFF : BAD);
            }
            if (!head.isEmpty()) { date = head; continue; }
            if (!label.isEmpty() && !date.isEmpty()) out.put(label, date, slots(date, new ArrayList<>(s.subList(Math.max(0, s.size() - 48), s.size()))));
        }
        if (date.isEmpty()) {
            String t = root.text();
            t = t.substring(0, Math.min(5000, t.length()));
            if (!ZHYTOMYR_OFF.matcher(t).find()) throw new IOException("no table on the page");
            if (re("аварійн").matcher(t).find()) out.putAll(today, each(SIX, emergency(today)));
        }
        return out;
    }

    /** An empty answer is a day that isn't published. */
    static void poltava(String html, String date, Out out) throws IOException {
        if (html.trim().isEmpty()) return;
        Html table = Html.parse(html).first("table", "gpv-table", null);
        if (table == null) throw new IOException("no table in the answer");
        boolean any = false;
        for (Html row : table.all("tr", null, null)) {
            List<Html> c = cells(row, false);
            if (c.isEmpty() || !c.get(0).is("gpv-q") || !c.get(0).text().matches("\\d\\.[12]")) continue;
            List<Integer> s = new ArrayList<>();
            for (Html x : c.subList(1, c.size())) s.add(x.is("gpv-s1") ? ON : x.is("gpv-s2") ? OFF : x.is("gpv-s3") ? MAYBE : BAD);
            out.put(c.get(0).text(), date, slots(date, s));
            any = true;
        }
        if (!any) throw new IOException("no groups in the table");
    }

    // ---- Telegram channels and news.

    private static final class Post { final long id, at; final List<String> lines; Post(long id, long at, List<String> lines) { this.id = id; this.at = at; this.lines = lines; } }

    private static List<Post> posts(String page) throws IOException {
        Html root = Html.parse(page);
        if (root.first(null, "tgme_channel_history", null) == null) throw new IOException("not a Telegram channel");
        List<Post> l = new ArrayList<>();
        for (Html p : root.all("div", "tgme_widget_message", null)) {
            String id = p.attr("data-post").replaceAll(".*/", "");
            Html body = p.first("div", "tgme_widget_message_text", null), time = p.first("time", null, null);
            long at = time == null ? 0 : iso(time.attr("datetime"));
            if (id.matches("\\d{1,12}") && body != null && at != 0) l.add(new Post(Long.parseLong(id), at, body.lines("br")));
        }
        return l;
    }

    static Out kharkiv(String page, String today) throws IOException {
        Out out = new Out();
        Map<String, Long> newest = new TreeMap<>();
        for (Post p : posts(page)) {
            String said = "";
            for (String s : p.lines) if (GPV.matcher(s).find()) { said = s; break; }
            kharkivPost(said, joined(p.lines), p.at, today, newest, out);
        }
        return out;
    }

    private static void kharkivPost(String said, String text, long at, String today, Map<String, Long> newest, Out out) {
        if (!GPV.matcher(said).find() || said.contains("ГОП")) return;
        String date = findDay(said, at == 0 ? today : date(at));
        if (date.compareTo(today) < 0 || newest.containsKey(date) && newest.get(date) >= at) return;
        Map<String, PlanCore.Day> m = groupText(date, text, true);
        if (m.isEmpty()) {
            if (!NOT_APPLIED.matcher(said).find()) return;
            m = each(SIX, none(date));
        }
        for (TreeMap<String, PlanCore.Day> g : out.groups.values()) g.remove(date);
        newest.put(date, at);
        out.putAll(date, m);
    }

    private static final String NEK = "Укренерго[^\\p{L}\\d]{0,6}", VERB = "(?:буде|внесено|застосування)", DMY = "(\\d{2})\\.(\\d{2})\\.(\\d{4})\\s{1,3}";
    private static final Pattern KIR_DAY = re(NEK + DMY + VERB), KIR_DAY_FIRST = re(DMY + "за\\s{1,3}розпорядженням\\s{1,3}НЕК[^\\p{L}\\d]{0,6}" + NEK + VERB),
        KIR_CANCELLED = re("застосування\\s{1,3}графіка[^\\n]{0,80}скасовано"), KIR_FORECAST = re("прогноз"),
        KIR_GROUP = re("^[^\\p{L}\\d]{0,12}Черга\\s{1,3}([1-6])\\s{0,2}[./]\\s{0,2}([12])(?!\\d)(?:\\s{0,3}[:\u2013\u2014-]\\s{0,3}(.{0,300}))?"),
        KIR_SPAN = Pattern.compile("(?<![\\d:])(\\d{1,2})(?::(\\d{2}))?\\s{0,3}[-\u2013\u2014]\\s{0,3}(\\d{1,2})(?::(\\d{2}))?(?![\\d:])");

    static Out kirovohrad(String page) throws IOException {
        Out out = new Out();
        Map<String, Long> newest = new TreeMap<>();
        for (Post p : posts(page)) {
            String text = joined(p.lines);
            Matcher m = KIR_DAY.matcher(text);
            if (!m.find() && !(m = KIR_DAY_FIRST.matcher(text)).find() || KIR_FORECAST.matcher(text).find()) continue;
            String date = dots(m, 1);
            if (date.isEmpty() || Math.abs(PlanCore.at(date, 720) - p.at) > 4 * 86_400_000L || newest.containsKey(date) && newest.get(date) >= p.id) continue;
            newest.put(date, p.id);
            // Every post is the whole schedule: a group it leaves out has no outages.
            Map<String, PlanCore.Day> g = each(SIX, none(date));
            if (!KIR_CANCELLED.matcher(text).find()) {
                boolean any = false;
                for (String s : p.lines) if ((m = KIR_GROUP.matcher(s)).find()) { any = true; g.put(m.group(1) + "." + m.group(2), spans(date, m.group(3))); }
                if (!any) g = each(SIX, unknown(date));
            }
            out.putAll(date, g);
        }
        return out;
    }

    /** "16-18", "09:30-10:00, 22:00-24:00" or "-" for none. */
    private static PlanCore.Day spans(String date, String s) {
        if (s == null) return unknown(date);
        if (s.matches("\\s*[-\u2013\u2014]\\s*")) return none(date);
        List<int[]> off = new ArrayList<>();
        Matcher m = KIR_SPAN.matcher(s);
        while (m.find()) {
            int a = n(m.group(1)) * 60 + (m.group(2) == null ? 0 : n(m.group(2))), b = n(m.group(3)) * 60 + (m.group(4) == null ? 0 : n(m.group(4)));
            if (b == 0) b = 1440;
            if (a >= b || b > 1440) return unknown(date);
            off.add(new int[] {a, b});
        }
        return off.isEmpty() || !m.replaceAll("").matches("[ ,;.]*") ? unknown(date) : day(date, off);
    }

    private static final Pattern HOE_TITLE = re("(?:Погодинні\\s{1,3}відключення|Прогноз\\s{1,3}(?:ГПВ|обмежень))\\s{1,3}на\\s{1,3}(\\d{1,2}\\s{1,3}(?:" + MONTH + "))");
    private static final Pattern HOE_ROW = re("підчерга\\s{0,3}([1-6])\\s{0,2}\\.\\s{0,2}([12])\\.?\\s{0,3}[\u2013\u2014-]\\s{0,3}(.{1,200})");
    private static final Pattern HOE_SPAN = Pattern.compile("([0-2]?\\d):([0-5]\\d)\\s{0,3}[\u2013\u2014-]\\s{0,3}([0-2]?\\d):([0-5]\\d)");
    private static final Pattern HOE_HOURS = re("години\\s{1,3}відсутності");

    private static Out khmelnytskyi(String today, Web w) throws IOException {
        List<Html> items = Html.parse(w.get("https://hoe.com.ua/post/novini-kompaniji", null)).all("article", "item", null);
        if (items.isEmpty()) throw new IOException("no news on the page");
        Out out = new Out();
        List<String> done = new ArrayList<>();
        for (Html item : items) {
            Html h = item.first(null, "heading", null), a = h == null ? null : h.first("a", null, null);
            if (a == null || !a.attr("href").matches("/post/[A-Za-z0-9_-]{1,160}\\.html")) continue;
            Matcher m = HOE_TITLE.matcher(a.text());
            String date = m.find() ? findDay(m.group(1), today) : "";
            if (done.contains(date) || !date.equals(today) && !date.equals(tomorrow(today))) continue;
            Map<String, PlanCore.Day> g = khmelnytskyiPost(w.get("https://hoe.com.ua" + a.attr("href"), null), date);
            // A newer post may only announce the hours.
            if (g != null) { done.add(date); out.putAll(date, g); }
        }
        return out;
    }

    /** The newest version of the hours, or null when the post has none. A group it leaves out has no outages. */
    static Map<String, PlanCore.Day> khmelnytskyiPost(String page, String date) throws IOException {
        Html body = Html.parse(page).first("div", "post", null);
        if (body == null) throw new IOException("an empty post");
        Map<String, PlanCore.Day> g = each(SIX, none(date));
        Map<String, List<int[]>> off = new TreeMap<>();
        boolean any = false, said = false;
        for (String s : body.lines("br", "p", "li", "div")) {
            if (s.equals("\f")) { if (any) break; continue; }
            String low = s.toLowerCase(Locale.ROOT);
            said |= HOE_HOURS.matcher(s).find();
            if (!low.startsWith("підчерг")) continue;
            any = true;
            Matcher m = HOE_ROW.matcher(s);
            if (!m.matches() || low.indexOf("підчерг", 1) > 0) throw new IOException("an unexpected line");
            String key = m.group(1) + "." + m.group(2);
            List<int[]> l = off.get(key);
            if (l == null) off.put(key, l = new ArrayList<>());
            boolean good = true;
            for (String part : m.group(3).replaceAll("[\\s.]+$", "").split("\\s*[;,]\\s*")) {
                Matcher x = HOE_SPAN.matcher(part);
                boolean ok = x.matches();
                int from = ok ? n(x.group(1)) * 60 + n(x.group(2)) : 0, to = ok ? n(x.group(3)) * 60 + n(x.group(4)) : 0;
                if (from >= to || to > 1440) good = false; else l.add(new int[] {from, to});
            }
            g.put(key, good ? day(date, l) : unknown(date));
        }
        if (!any && said) throw new IOException("the hours aren't where they should be");
        return any ? g : null;
    }

    // ---- Pictures. One that was read isn't loaded again: a new one has a new address.

    private static final Map<String, Pics.Table> READ = new java.util.LinkedHashMap<>();

    private interface Reader { Pics.Table read(Pics.Pic p) throws IOException; }

    private static Pics.Table picture(String url, Web w, Reader r) throws IOException {
        synchronized (READ) {
            Pics.Table t = READ.get(url);
            if (t == null) {
                READ.put(url, t = r.read(w.png(url)));
                if (READ.size() > 4) READ.remove(READ.keySet().iterator().next());
            }
            return t;
        }
    }

    private static void put(Out out, String date, Pics.Table t) {
        for (int i = 0; i < SIX.length; i++) out.put(SIX[i], date, t.off.get(i) == null ? unknown(date) : day(date, t.off.get(i)));
    }

    /** The pictures on show: the path and when it was set. */
    private static List<String[]> shown(String base, Web w) throws IOException {
        Object o = Json.parse(w.get(base + "/api/options?option_key%5B%5D=pw_gpv_image_today&option_key%5B%5D=pw_gpv_image_tomorrow", null, "Accept", "application/ld+json"));
        List<String[]> l = new ArrayList<>();
        boolean any = false;
        for (Object m : Json.need(o instanceof List ? o : Json.get(o, "hydra:member"))) {
            if (!Json.str(m, "option_key").startsWith("pw_gpv_image_")) continue;
            any = true;
            String v = Json.str(m, "value");
            if (v.isEmpty()) continue;
            if (!v.matches("/[A-Za-z0-9_./-]{1,200}") || v.contains("//") || v.contains("..")) throw new IOException("an unexpected picture");
            l.add(new String[] {v, Json.str(m, "date")});
        }
        if (!any) throw new IOException("no pictures");
        return l;
    }

    /** Which day a picture is for is in the archive. */
    private static Out volyn(String today, Web w) throws IOException {
        String base = "https://api-voe-poweron.inneti.net";
        Out out = new Out();
        List<String[]> shown = shown(base, w);
        if (shown.isEmpty()) return out;
        Object o = Json.parse(w.get(base + "/api/archive_gpv_graphs?dateGraph%5Bafter%5D=" + yesterday(today), null, "Accept", "application/ld+json"));
        Map<String, Integer> newest = new TreeMap<>();
        for (Object m : Json.need(o instanceof List ? o : Json.get(o, "hydra:member"))) for (String[] s : shown) {
            long at = iso(Json.str(m, "dateGraph"));
            int id = Json.num(m, "id");
            if (at == 0 || !Json.str(m, "imageUrl", "contentUrl").equals(s[0]) || newest.containsKey(date(at)) && newest.get(date(at)) >= id) continue;
            newest.put(date(at), id);
            put(out, date(at), picture(base + s[0], w, Pics::volyn));
        }
        return out;
    }

    /** The day is written in the picture's title. */
    private static Out zakarpattia(String today, Web w) throws IOException {
        String base = "https://api-outage-zakarpat-energy.inneti.net";
        Out out = new Out();
        Map<String, Long> newest = new TreeMap<>();
        for (String[] s : shown(base, w)) {
            Pics.Table t = picture(base + s[0], w, Pics::zakarpattia);
            long at = iso(s[1]);
            if (!t.date.equals(today) && !t.date.equals(tomorrow(today)) || newest.containsKey(t.date) && newest.get(t.date) >= at) continue;
            newest.put(t.date, at);
            put(out, t.date, t);
        }
        return out;
    }

    private static Out sumy(String today, Web w) throws IOException {
        String news = "https://www.soe.com.ua/press-service/news", next = tomorrow(today);
        List<String[]> posts = sumyPosts(w.get(news, null));
        boolean has = false;
        for (String[] p : posts) has |= p[0].equals(today);
        if (!has) posts.addAll(sumyPosts(w.get(news + "?page=2", null)));
        Map<String, String[]> newest = new TreeMap<>();
        for (String[] p : posts) if ((p[0].equals(today) || p[0].equals(next)) && (!newest.containsKey(p[0]) || iso(newest.get(p[0])[1]) < iso(p[1]))) newest.put(p[0], p);
        Out out = new Out();
        IOException failed = null;
        for (String[] p : newest.values()) {
            // A newer post without a table: the older one may be out of date.
            if (p[2].isEmpty()) { out.putAll(p[0], each(SIX, unknown(p[0]))); continue; }
            try {
                Pics.Table t = picture(p[2], w, Pics::sumy);
                if (!t.date.equals(p[0])) throw new IOException("the picture is for another day");
                put(out, p[0], t);
            } catch (IOException e) { failed = e; }
        }
        if (failed != null && out.groups.isEmpty()) throw failed;
        return out;
    }

    private static final Pattern SUMY_IMAGE = Pattern.compile("/uploads/public/news/([0-9a-f]{32})\\.png");
    private static final Pattern SUMY_NEWS = Pattern.compile("\"newsItems\"\\s*:\\s*"), SUMY_DAY = Pattern.compile("(?<!\\d)(\\d{2})-(\\d{2})-(\\d{4})(?!\\d)");

    /** The schedule posts in the data of a Next.js page: the day, when it was posted and the picture or "". */
    static List<String[]> sumyPosts(String page) throws IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        String push = "self.__next_f.push(";
        for (int i = page.indexOf(push), e; i >= 0 && (e = page.indexOf(")</script>", i)) >= 0; i = page.indexOf(push, e)) {
            List<Object> l;
            try { l = Json.list(Json.parse(page.substring(i + push.length(), e))); } catch (IOException x) { continue; }
            if (l.size() == 2 && l.get(1) instanceof String) b.write(((String) l.get(1)).getBytes("UTF-8"));
        }
        byte[] data = b.toByteArray();
        // Rows are "id:json\n" or "id:T<hex length>,<that many bytes>".
        Map<String, String> rows = new TreeMap<>();
        for (int i = 0; i < data.length; ) {
            int colon = i;
            while (colon < data.length && colon < i + 9 && data[colon] != ':') colon++;
            if (colon >= data.length - 1 || data[colon] != ':') break;
            String id = new String(data, i, colon - i, "UTF-8");
            int from = colon + 1, to = from;
            if (data[from] == 'T') {
                while (to < data.length && data[to] != ',') to++;
                int length;
                try { length = Integer.parseInt(new String(data, from + 1, to - from - 1, "UTF-8"), 16); } catch (NumberFormatException e) { break; }
                from = Math.min(data.length, to + 1);
                i = to = Math.min(data.length, from + Math.max(0, length));
            } else {
                while (to < data.length && data[to] != '\n') to++;
                i = to + 1;
            }
            rows.put(id, new String(data, from, to - from, "UTF-8"));
        }
        for (String row : rows.values()) {
            Matcher m = SUMY_NEWS.matcher(row);
            if (!m.find()) continue;
            List<String[]> l = new ArrayList<>();
            for (Object o : Json.need(Json.get(Json.at(row, m.end()), "data"))) {
                boolean gpv = false;
                for (Object c : Json.list(Json.get(o, "categories"))) gpv |= Json.str(c, "name").equals("ГПВ");
                if (!gpv || !Json.str(o, "url").matches("\\d{1,7}/gpv-[a-z0-9-]{1,80}")) continue;
                String content = Json.str(o, "content", "content"), date = Json.str(o, "date");
                if (content.matches("\\$[0-9a-f]{1,8}")) { content = rows.get(content.substring(1)); if (content == null) content = ""; }
                if (!date.matches("\\d{4}-\\d\\d-\\d\\d")) {
                    Matcher d = SUMY_DAY.matcher(Json.str(o, "title") + "\n" + content);
                    date = d.find() ? dots(d, 1) : "";
                }
                Matcher p = SUMY_IMAGE.matcher(content);
                if (!date.isEmpty() && iso(Json.str(o, "createdAt")) != 0) l.add(new String[] {date, Json.str(o, "createdAt"), p.find() ? "https://www.soe.com.ua" + p.group() : ""});
            }
            return l;
        }
        throw new IOException("no news in the page");
    }
}
