package local.powerwatch;

import local.powerwatch.Core.Event;
import local.powerwatch.Core.Kind;

/** Plays outages against Core. Run by build.sh. */
public class CoreTest {
    static int n;
    static void is(Object want, Object got) { n++; if (!String.valueOf(want).equals(String.valueOf(got))) throw new AssertionError("want " + want + ", got " + got); }
    static String s(Event e) { return e == null ? "null" : e.kind + "@" + e.at / 1000; }

    static PlanCore.Day day(String date, int... off) {
        PlanCore.Day d = new PlanCore.Day(PlanCore.at(date, 0), PlanCore.at(date, 1440), true, false);
        for (int i = 0; i < off.length; i += 2) d.off.add(new long[] {PlanCore.at(date, off[i]), PlanCore.at(date, off[i + 1])});
        return d;
    }
    /** What is said, the hour and for how many minutes. */
    static String l(java.util.List<PlanCore.Day> days, boolean lost, String date, int minute) {
        PlanCore.Line l = PlanCore.line(days, lost, PlanCore.at(date, minute));
        if (l == null) return "null";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("HH:mm");
        f.setTimeZone(PlanCore.KYIV);
        return l.at == 0 ? "" + l.say : l.say + " " + f.format(l.at) + " " + l.lasts / 60_000;
    }
    /** A group's days: minutes of the outages, or ? for an unknown day. */
    static String g(Sources.Out o, String group) {
        StringBuilder b = new StringBuilder();
        java.util.Map<String, PlanCore.Day> m = o.groups.get(group);
        if (m == null) return "none";
        for (java.util.Map.Entry<String, PlanCore.Day> e : m.entrySet()) {
            b.append(b.length() == 0 ? "" : "; ").append(e.getKey().substring(5)).append(e.getValue().known ? "" : e.getValue().emergency ? " !" : " ?");
            for (long[] x : e.getValue().off) b.append(' ').append((x[0] - e.getValue().from) / 60_000).append('-').append((x[1] - e.getValue().from) / 60_000);
        }
        return b.toString();
    }
    static Sources.Out t(String date, String text) { Sources.Out o = new Sources.Out(); o.putAll(date, Sources.groupText(date, text, true)); return o; }
    static String pick(String query, String... names) {
        java.util.List<Places.Choice> l = new java.util.ArrayList<>();
        for (String n : names) l.add(new Places.Choice(n, n));
        StringBuilder b = new StringBuilder();
        for (Places.Choice c : Places.pick(l, query)) b.append(b.length() == 0 ? "" : "|").append(c.name);
        return b.toString();
    }

    public static void main(String[] a) throws java.io.IOException {
        // An outage by the charger; what the plug says changes nothing.
        for (Boolean p : new Boolean[] {null, false, true}) {
            Core c = new Core(true);
            is("null", s(c.step(100_000, true, 1_000, false, p)));
            is("null", s(c.step(119_000, false, 105_000, false, p)));
            is("LOST@105", s(c.step(126_000, false, 105_000, false, p)));
            is("null", s(c.step(136_000, false, 105_000, false, p)));
            is("null", s(c.step(146_000, false, 105_000, false, p)));
            is("null", s(c.step(505_000, true, 500_000, false, p)));
            is("BACK@500", s(c.step(511_000, true, 500_000, false, p)));
            is("null", s(c.step(521_000, true, 500_000, false, p)));
        }
        // A blink shorter than 20 s is not an outage; neither is a 5 s return during one.
        Core c = new Core(true);
        is("null", s(c.step(10_000, false, 1_000, false, null)));
        is("null", s(c.step(20_000, true, 15_000, false, null)));
        is(true, c.on);
        c = new Core(false);
        is("null", s(c.step(5_000, true, 0, false, null)));
        is("null", s(c.step(60_000, false, 6_000, false, null)));
        is(false, c.on);
        // Powered by a laptop: it stays on in an outage, so only the plug counts.
        c = new Core(true);
        is("null", s(c.step(100_000, true, 1_000, true, true)));
        is("null", s(c.step(110_000, true, 1_000, true, false)));
        is("null", s(c.step(120_000, true, 1_000, true, true)));   // one lost ping
        is("null", s(c.step(130_000, true, 1_000, true, false)));
        is("null", s(c.step(140_000, true, 1_000, true, false)));
        is("LOST@130", s(c.step(150_000, true, 1_000, true, false)));
        is("null", s(c.step(160_000, true, 1_000, true, null)));   // the router died too: still out
        is("null", s(c.step(170_000, true, 1_000, true, true)));
        is("BACK@170", s(c.step(180_000, true, 1_000, true, true)));
        is("null", s(c.step(190_000, true, 1_000, true, null)));
        is(true, c.on);
        // The laptop is unplugged during an outage, then the wall charger gets power.
        c = new Core(false);
        is("null", s(c.step(100_000, true, 1_000, true, false)));
        is("null", s(c.step(140_000, false, 110_000, false, false)));
        is("BACK@200", s(c.step(211_000, true, 200_000, false, false)));
        // A pause: unplugged and put back unseen; one left unplugged is reported a minute after the pause, with the true time.
        c = new Core(true);
        is("null", s(c.step(100_000, false, 95_000, false, null)));
        c.hold(110_000); c.hold(500_000);
        is("null", s(c.step(510_000, true, 400_000, false, null)));
        is("null", s(c.step(530_000, false, 520_000, false, null)));
        is("LOST@520", s(c.step(541_000, false, 520_000, false, null)));   // after the pause: 20 s as usual
        c = new Core(true);
        c.hold(500_000);
        is("null", s(c.step(550_000, false, 95_000, false, null)));
        is("LOST@95", s(c.step(561_000, false, 95_000, false, null)));
        // The light came back during a pause.
        c = new Core(false);
        c.hold(500_000);
        is("BACK@400", s(c.step(511_000, true, 400_000, false, null)));
        // By the plug, the misses before a pause don't count.
        c = new Core(true);
        c.step(100_000, true, 1_000, true, false); c.step(110_000, true, 1_000, true, false);
        c.hold(120_000);
        is("null", s(c.step(130_000, true, 1_000, true, false)));
        is(false, Core.paused(0, 1000, 500)); is(true, Core.paused(1400, 1000, 500)); is(false, Core.paused(1000, 1000, 500));
        is(false, Core.paused(9000, 1000, 500)); is(true, Core.paused(Long.MAX_VALUE, 1000, 500));
        // Wi-Fi: nothing for a minute, then a push a minute and a restart at 5 min, then every 15 min.
        WifiCore w = new WifiCore();
        is("NONE", w.step(0, true, true)); is("NONE", w.step(10_000, false, true)); is("NONE", w.step(60_000, false, true));
        is("RECONNECT", w.step(70_000, false, true)); is("NONE", w.step(80_000, false, true)); is("RECONNECT", w.step(130_000, false, true));
        is("RESTART", w.step(310_000, false, true)); is("RECONNECT", w.step(620_000, false, true)); is("RESTART", w.step(1_210_000, false, true));
        is(1_200_000L, w.gone(1_210_000));
        is("NONE", w.step(1_220_000, true, true)); is(0L, w.gone(1_220_000));
        is("NONE", w.step(1_230_000, false, false)); is("ENABLE", w.step(1_290_000, false, false)); is("RECONNECT", w.step(1_350_000, false, true));
        is("NONE", w.step(1_360_000, true, true)); is("NONE", w.step(1_370_000, false, true)); is("NONE", w.step(1_420_000, false, true));
        // Text helpers.
        is("[0, 4, 33, 34]", java.util.Arrays.toString(Core.parts(16_414_999)));
        is("[1, 0, 0, 1]", java.util.Arrays.toString(Core.parts(86_401_000)));
        is("192.168.1.20", Core.cleanHost(" 192.168.1.20 "));
        is(null, Core.cleanHost("-f 1.1.1.1")); is(null, Core.cleanHost("a;reboot")); is(null, Core.cleanHost(""));
        is(true, Core.validToken("123456789:AAabcdefghijklmnopqrstuvwxyz_-12345"));
        is(false, Core.validToken("123/../x:AAabcdefghijklmnopqrstuvwxyz"));
        // The schedule: two days, an outage across midnight, the day after isn't published.
        java.util.List<PlanCore.Day> p = new java.util.ArrayList<>();
        p.add(day("2026-12-19", 210, 450, 720, 1140, 1410, 1440));
        is("RETURNS 19:00 270", l(p, true, "2026-12-19", 828));
        is("NEXT 23:30 0", l(p, false, "2026-12-19", 1145));
        is("RETURNS_OPEN 00:00 0", l(p, true, "2026-12-19", 1415));
        is("null", l(p, true, "2026-12-20", 10));
        p.add(day("2026-12-20", 0, 180, 600, 840));
        is("RETURNS 03:00 420", l(p, true, "2026-12-19", 1415));
        is("RETURNS 03:00 420", l(p, true, "2026-12-20", 10));
        is("NEXT 23:30 210", l(p, false, "2026-12-19", 1145));
        is("NEXT 12:00 420", l(p, false, "2026-12-19", 452));
        is("NEXT 23:30 210", l(p, false, "2026-12-19", 1100));
        is("RETURNS 14:00 0", l(p, true, "2026-12-20", 700));
        is("NO_MORE 00:00 0", l(p, false, "2026-12-20", 850));
        // Up to an hour early is still the planned one; more isn't.
        is("RETURNS 19:00 270", l(p, true, "2026-12-19", 660));
        is("UNPLANNED", l(p, true, "2026-12-19", 659));
        is("UNPLANNED", l(p, true, "2026-12-20", 900));
        is(PlanCore.encode(p), PlanCore.encode(PlanCore.decode(PlanCore.encode(p))));
        is(false, PlanCore.encode(p).contains("\n")); is(PlanCore.encode(p), PlanCore.encode(PlanCore.decode(PlanCore.encode(p).replace(";", "\n") + "    ")));
        is(0, PlanCore.decode("rubbish").size()); is(0, PlanCore.decode("").size());
        // A changed day replaces the old one, one that is missing stays, old ones go.
        java.util.List<PlanCore.Day> f = new java.util.ArrayList<>();
        f.add(day("2026-12-19", 720, 1080));
        java.util.List<PlanCore.Day> m = PlanCore.merge(p, f, PlanCore.at("2026-12-19", 800));
        is(2, m.size()); is("RETURNS 18:00 360", l(m, true, "2026-12-19", 828));
        is(1, PlanCore.merge(p, new java.util.ArrayList<>(), PlanCore.at("2026-12-21", 1)).size());
        // Emergency outages replace the hours.
        f.clear(); f.add(new PlanCore.Day(PlanCore.at("2026-12-19", 0), PlanCore.at("2026-12-19", 1440), false, true));
        is("EMERGENCY", l(f, true, "2026-12-19", 800));
        is(23 * 3_600_000L, PlanCore.at("2026-03-29", 1440) - PlanCore.at("2026-03-29", 0));
        is("0 1 1 2 2 2 0 1 2", PlanCore.plural(1) + " " + PlanCore.plural(2) + " " + PlanCore.plural(4) + " " + PlanCore.plural(5) + " " + PlanCore.plural(11) + " " + PlanCore.plural(12) + " " + PlanCore.plural(21) + " " + PlanCore.plural(22) + " " + PlanCore.plural(20));
        // The next outage: for how long, unless it lasts into a day that isn't published.
        p.clear(); p.add(day("2026-12-19", 210, 450, 870, 1110, 1410, 1440));
        is("NEXT 14:30 240", l(p, false, "2026-12-19", 600)); is("NEXT 23:30 0", l(p, false, "2026-12-19", 1125));
        p.add(day("2026-12-20", 0, 180)); is("NEXT 23:30 210", l(p, false, "2026-12-19", 1125));
        // News: a new day, changed hours, emergency outages and their end, each once.
        long d19 = PlanCore.at("2026-12-19", 0), d20 = PlanCore.at("2026-12-20", 0), noon = PlanCore.at("2026-12-19", 720);
        is(d19, PlanCore.midnight(noon)); is(d19, PlanCore.midnight(d19)); is(d19, PlanCore.midnight(d20 - 1));
        PlanCore.Day today = p.get(0), d2 = p.get(1), off19 = new PlanCore.Day(d19, d20, false, true), odd19 = new PlanCore.Day(d19, d20, false, false);
        java.util.List<PlanCore.Day> one = java.util.Arrays.asList(today), none = new java.util.ArrayList<>();
        is("NEW", PlanCore.news(p, one, noon)); is("NONE", PlanCore.news(p, p, noon)); is("NONE", PlanCore.news(one, one, noon)); is("NONE", PlanCore.news(none, none, noon));
        // Tomorrow has become today; it came out only after midnight; the light isn't cut at all.
        is("NONE", PlanCore.news(p, p, d20 + 600_000)); is("NEW", PlanCore.news(p, one, d20 + 600_000)); is("NEW", PlanCore.news(java.util.Arrays.asList(today, day("2026-12-20")), one, noon));
        is("CHANGED", PlanCore.news(java.util.Arrays.asList(day("2026-12-19", 210, 450, 870, 1140, 1410, 1440), d2), p, noon));
        is("CHANGED", PlanCore.news(java.util.Arrays.asList(today, day("2026-12-20")), p, noon));
        // Only passed hours differ, or the same ones are cut in two.
        is("NONE", PlanCore.news(java.util.Arrays.asList(day("2026-12-19", 870, 1110, 1410, 1440), d2), p, noon));
        is("NONE", PlanCore.news(java.util.Arrays.asList(day("2026-12-19", 210, 450, 870, 1000, 1000, 1110, 1410, 1440), d2), p, noon));
        is("CHANGED", PlanCore.news(java.util.Arrays.asList(day("2026-12-19", 870, 1000, 1010, 1110, 1410, 1440)), p, noon));
        is("EMERGENCY", PlanCore.news(java.util.Arrays.asList(off19), one, noon)); is("NONE", PlanCore.news(java.util.Arrays.asList(off19), java.util.Arrays.asList(off19), noon));
        is("OVER", PlanCore.news(one, java.util.Arrays.asList(off19), noon)); is("EMERGENCY", PlanCore.news(java.util.Arrays.asList(off19, d2), one, noon));
        // What can't be read is no news, and what was told before it still counts.
        is("NONE", PlanCore.news(java.util.Arrays.asList(odd19), one, noon)); is("NONE", PlanCore.news(one, PlanCore.merge(one, PlanCore.near(java.util.Arrays.asList(odd19), noon), noon), noon));
        // The days when the clock changes have 23 and 25 hours.
        for (String[] x : new String[][] {{"2026-03-28", "2026-03-29"}, {"2026-03-29", "2026-03-30"}, {"2026-10-24", "2026-10-25"}, {"2026-10-25", "2026-10-26"}}) {
            p.clear(); p.add(day(x[0])); p.add(day(x[1]));
            for (int at : new int[] {0, 5, 720, 1439}) is(2, PlanCore.near(p, PlanCore.at(x[0], at)).size());
        }
        // Addresses.
        is("вул. Хрещатик|пров. Хрещатик|вул. Хрещатик Нижній", pick("вулиця хрещатик", "вул. Хрещатик Нижній", "вул. Хрещатик", "пров. Хрещатик"));
        is("пл. Спортивна|вул. Нова Спортивна", pick("спортивна площа", "вул. Нова Спортивна", "пл. Спортивна")); is("пл. Спортивна", pick("спорт", "вул. Нова", "пл. Спортивна"));
        for (String q : new String[] {"спортивна площа 3", "площа спортивна 3", "пл.Спортивна, 3", "м. Київ, пл. Спортивна, буд. 3"}) is("спортивна/3", Places.street(q).toLowerCase() + "/" + Places.house(q));
        is("8 Березня/10-А", Places.street("вул. 8 Березня 10-А") + "/" + Places.house("вул. 8 Березня 10-А")); is("8 Березня/", Places.street("8 Березня") + "/" + Places.house("8 Березня")); is("площа", Places.bare("площа"));
        is("пл. Нова|вул. Нова", pick("нова площа", "вул. Нова", "пл. Нова"));
        is("2|10|10-А", pick("", "10", "10-А", "2")); is("10-А|110а", pick("10 а", "10", "10-А", "110а")); is("3|3А|30|13", pick("3", "13", "30", "3А", "3")); is("м. Нова (Стара громада)|Новаківка", pick("Нова", "м. Нова (Стара громада)", "Новаківка"));
        is("", pick("Садова", "Паркова")); is("Садова", Places.bare("вул. Садова")); is("Мельника", Places.longest("вул. Андрія Мельника"));
        is("MS8yLzPQkA==", Places.base64("1/2/3А")); is("0YQ=", Places.base64("ф")); is("YWJj", Places.base64("abc")); is("YWJjZA==", Places.base64("abcd"));
        for (Sources.Region r : Sources.REGIONS) for (String o : r.operators) is(o, Sources.operator(o).id);
        // Dates, also across a new year and a clock change.
        is("2026-12-31", Sources.findDay("графік на 31 грудня", "2027-01-01")); is("2027-01-01", Sources.findDay("на 1 січня", "2026-12-31")); is("", Sources.findDay("на завтра", "2026-12-31"));
        is("", Sources.date("2026", "2", "30")); is("2026-03-29", Sources.tomorrow("2026-03-28")); is("2026-10-26", Sources.tomorrow("2026-10-25"));
        is(PlanCore.at("2026-12-19", 0), Sources.iso("2026-12-18T22:00:00.000000Z")); is(PlanCore.at("2026-12-19", 720), Sources.iso("2026-12-19T12:00:00+02:00"));
        is(PlanCore.at("2026-12-19", 720), Sources.iso("2026-12-19 12:00:00")); is(0L, Sources.iso("later"));
        // Hours as text.
        Sources.Out o = t("2026-12-19", "Група 1.1. Електроенергії немає з 20:00 до 22:30.\nГрупа 1.2. Електроенергія є.\n2.1 07:00-10:30; 17.30 \u2013 21.00\n2.2: 21:00-02:00\n3.1 з 8 ранку\n3.2 10:00-12:00, 15:00");
        is("12-19 1200-1350", g(o, "1.1")); is("12-19", g(o, "1.2")); is("12-19 420-630 1050-1260", g(o, "2.1")); is("12-19 1260-1560", g(o, "2.2"));
        is("12-19 ?", g(o, "3.1")); is("12-19 ?", g(o, "3.2")); is("none", g(o, "4.1"));
        // JSON, and what YASNO says.
        is("{a=[1, -2.5, true, null, x\u0456\n], b={}}", Json.parse(" {\"a\": [1, -2.5, true, null, \"x\\u0456\\n\"], \"b\": {}} "));
        is("[{b=1}]", Json.parse("[{\"a\": {\"b\": 2}, \"b\": 1}]", java.util.Collections.singleton("b")));
        for (String bad : new String[] {"", "{", "[1,]", "{\"a\" 1}", "[1] 2", "\"x"}) try { Json.parse(bad); throw new AssertionError(bad); } catch (java.io.IOException e) { n++; }
        o = Sources.yasno("{\"4.1\": {\"today\": {\"date\": \"2026-12-19T00:00:00+02:00\", \"status\": \"ScheduleApplies\", \"slots\": [{\"start\": 0, \"end\": 210, \"type\": \"NotPlanned\"},"
            + "{\"start\": 210, \"end\": 450, \"type\": \"Definite\"}, {\"start\": 450, \"end\": 480, \"type\": \"Possible\"}]}, \"tomorrow\": {\"date\": \"2026-12-20T00:00:00+02:00\", \"status\": \"WaitingForSchedule\"}},"
            + "\"5.1\": {\"today\": {\"date\": \"2026-12-19T00:00:00+02:00\", \"status\": \"EmergencyShutdowns\", \"slots\": []}}}");
        is("12-19 210-450", g(o, "4.1")); is("12-19 !", g(o, "5.1"));
        StringBuilder h = new StringBuilder();
        for (int i = 1; i <= 24; i++) h.append(i > 1 ? "," : "").append('"').append(i).append("\":\"").append(i == 5 ? "no" : i == 6 ? "first" : i == 8 ? "second" : i == 9 ? "maybe" : "yes").append('"');
        o = Sources.dtekPage("<script>DisconSchedule.fact = {\"data\":{\"" + PlanCore.at("2026-12-19", 0) / 1000 + "\":{\"GPV1.1\":{" + h + "},\"GPV1.2\":{\"1\":\"yes\"}}}};</script>");
        is("12-19 240-330 450-480", g(o, "1.1")); is("12-19 ?", g(o, "1.2"));
        // Pages.
        StringBuilder head = new StringBuilder("<tr><td>Дата</td>"), row = new StringBuilder("<tr><td>19.12.2026</td>"), next = new StringBuilder("<tr><td>20.12.2026</td>");
        for (int i = 0; i < 12; i++) {
            head.append("<td>").append(Sources.SIX[i]).append("</td>"); next.append("<td>Очікується</td>");
            row.append(i == 0 ? "<td>08:00 - 12:00<br>16:00&nbsp;- 20:00</td>" : i == 1 ? "<td>?</td>" : "<td>-</td>");
        }
        o = Sources.rivne("<div id=fetched-data-container><table>" + head + row + next + "</table></div>");
        is("12-19 480-720 960-1200", g(o, "1.1")); is("12-19 ?", g(o, "1.2")); is("12-19", g(o, "6.2"));
        String post = "<section class=\"tgme_channel_history\"><div class=\"tgme_widget_message\" data-post=\"x/%d\"><div class=\"tgme_widget_message_text\">%s</div><time datetime=\"2026-12-18T18:00:00+00:00\"></time></div></section>";
        o = Sources.kirovohrad(String.format(post, 7, "За розпорядженням НЕК «Укренерго» 19.12.2026 буде застосовано<br>Черга 1.1: 08-10, 22:30-24:00<br>Черга 1.2: -<br>Черга 2.1: вранці"));
        is("12-19 480-600 1350-1440", g(o, "1.1")); is("12-19", g(o, "1.2")); is("12-19 ?", g(o, "2.1")); is("12-19", g(o, "2.2"));
        o = Sources.kharkiv(String.format(post, 8, "Графік погодинних відключень на 19 грудня<br>1.1 08:00-10:00"), "2026-12-19");
        is("12-19 480-600", g(o, "1.1")); is("none", g(o, "1.2"));
        o = new Sources.Out();
        o.putAll("2026-12-19", Sources.khmelnytskyiPost("<div class=post><p>Години відсутності електропостачання</p><p>підчерга 1.1 \u2013 з 1</p><hr></div>".replace("з 1", "02:00 \u2013 04:00; 08:00 \u2013 24:00.") , "2026-12-19"));
        is("12-19 120-240 480-1440", g(o, "1.1")); is("12-19", g(o, "1.2"));
        o = new Sources.Out(); Sources.poltava("", "2026-12-20", o); is(0, o.groups.size());
        try { Sources.poltava("<p>Технічні роботи</p>", "2026-12-20", o); throw new AssertionError(); } catch (java.io.IOException e) { n++; }
        System.out.println("CoreTest: " + n + " checks passed");
    }
}
