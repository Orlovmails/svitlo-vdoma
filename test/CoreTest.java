package local.powerwatch;

import local.powerwatch.Core.Event;
import local.powerwatch.Core.Kind;

/** Plays outages against Core. Run by build.sh. */
public class CoreTest {
    static int n;
    static void is(Object want, Object got) { n++; if (!String.valueOf(want).equals(String.valueOf(got))) throw new AssertionError("want " + want + ", got " + got); }
    static String t(long at) { return at == 0 ? "-" : DtekCore.show(at, "HH:mm dd.MM"); }
    static String d(DtekCore.Info i) { return i.reason + "|" + i.emergency + "|" + i.noPlan + "|" + t(i.from) + "|" + t(i.to) + "|" + t(i.updated); }
    static String s0(Object o) { return o == null ? "null" : "alarm"; }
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
        // An outage by the charger, when the plug doesn't say otherwise.
        for (Boolean p : new Boolean[] {null, false}) {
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
        // The charger is gone but the plug answers: the bot's charger fails. The plug watches the mains meanwhile.
        Core c = new Core(true);
        is("null", s(c.step(119_000, false, 105_000, false, true)));
        is("FAULT@105", s(c.step(126_000, false, 105_000, false, true)));
        is("true true", c.on + " " + c.fault);
        is("null", s(c.step(136_000, false, 105_000, false, true)));
        is("null", s(c.step(146_000, false, 105_000, false, null)));   // no Wi-Fi: nothing known
        is("null", s(c.step(156_000, false, 105_000, false, false)));
        is("null", s(c.step(166_000, false, 105_000, false, false)));
        is("LOST@156", s(c.step(176_000, false, 105_000, false, false)));
        is("null", s(c.step(186_000, false, 105_000, false, true)));
        is("BACK@186", s(c.step(196_000, false, 105_000, false, true)));
        is("null", s(c.step(205_000, true, 200_000, false, true)));   // the charger is put back
        is("FIXED@200", s(c.step(211_000, true, 200_000, false, true)));
        is("true false", c.on + " " + c.fault);
        is("null", s(c.step(221_000, true, 200_000, false, true)));
        // The charger is mended while the light is off: the light is back by it.
        c = new Core(false, true);
        is("null", s(c.step(100_000, false, 1_000, false, false)));
        is("BACK@200", s(c.step(211_000, true, 200_000, false, false)));
        is("true false", c.on + " " + c.fault);
        // A fault survives a restart of the app: no second message.
        c = new Core(true, true);
        is("null", s(c.step(100_000, false, 1_000, false, true)));
        is("null", s(c.step(200_000, false, 1_000, false, true)));
        // A day: outages, one from yesterday and one going on; a pause and a time the bot was off.
        java.util.List<long[]> off = new java.util.ArrayList<>(), gaps = new java.util.ArrayList<>();
        long hr = 3_600_000, d0 = 100 * hr;
        off.add(new long[] {d0 - 2 * hr, d0 + hr});            // from yesterday: hours, no count
        off.add(new long[] {d0 + 5 * hr, d0 + 7 * hr});
        off.add(new long[] {d0 + 19 * hr, d0 + 21 * hr});      // the caller ends one still going at now
        gaps.add(new long[] {d0 + 10 * hr, d0 + 11 * hr});     // a pause
        gaps.add(new long[] {d0 + 6 * hr, d0 + 8 * hr});       // the bot was off, half of it in the outage
        long[] st = Core.day(off, gaps, d0, d0 + 21 * hr);
        is("2 5 2", st[0] + " " + st[1] / hr + " " + st[2] / hr);
        is("0 0 0", java.util.Arrays.toString(Core.day(new java.util.ArrayList<>(), new java.util.ArrayList<>(), d0, d0 + hr)).replaceAll("[\\[\\],]", ""));
        // Home Assistant.
        is("http://192.168.1.10:8123|http://ha.local:8123|https://ha.example.org:443|null", HaCore.base("192.168.1.10:8123") + "|" + HaCore.base("ha.local/")
            + "|" + HaCore.base("HTTPS://ha.example.org:443") + "|" + HaCore.base("192.168.1.2 8123"));
        is(true, HaCore.validToken("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.abc_DEF-123"));
        is(false, HaCore.validToken("short") || HaCore.validToken("has a space in it, and long enough"));
        is("1797837781950 1797837781000 1797830581000 0", HaCore.iso("2026-12-21T07:23:01.950123+00:00") + " " + HaCore.iso("2026-12-21T09:23:01+02:00")
            + " " + HaCore.iso("2026-12-21T05:23:01Z") + " " + HaCore.iso("yesterday"));
        is("2026-12-21T07:23:01Z", HaCore.iso(1797837781950L));
        java.util.List<HaCore.Entity> es = HaCore.entities("[{\"entity_id\":\"switch.rozetka_koridor_socket_1\",\"state\":\"unavailable\",\"attributes\":{\"friendly_name\":\"Rozetka koridor Socket 1\"}},"
            + "{\"entity_id\":\"sensor.rozetka_koridor_voltage\",\"state\":\"228.4\",\"attributes\":{\"unit_of_measurement\":\"V\",\"device_class\":\"voltage\"}},"
            + "{\"entity_id\":\"sensor.boiler_voltage\",\"state\":\"230\",\"attributes\":{\"unit_of_measurement\":\"V\"}},"
            + "{\"entity_id\":\"switch.boiler\",\"state\":\"on\",\"attributes\":{\"friendly_name\":\"Boiler\"}},{\"entity_id\":\"light.hall\",\"state\":\"off\",\"attributes\":{}}]");
        java.util.List<HaCore.Entity> ps = HaCore.plugs(es);
        is("Boiler|Rozetka koridor Socket 1", ps.get(0).name + "|" + ps.get(1).name);
        is("sensor.boiler_voltage", HaCore.voltage(es, "switch.rozetka_koridor_socket_1", java.util.Arrays.asList("switch.x", "sensor.boiler_voltage")));
        is("sensor.rozetka_koridor_voltage", HaCore.voltage(es, "switch.rozetka_koridor_socket_1", new java.util.ArrayList<>()));
        is("null", HaCore.voltage(es, "switch.kettle", new java.util.ArrayList<>()));
        is("[switch.a_b, sensor.a_voltage]", HaCore.split(" switch.a_b,sensor.a_voltage,\n"));
        double[] rd = HaCore.reading("{\"state\":\"228.4\",\"last_updated\":\"2026-12-21T07:00:00+00:00\",\"last_reported\":\"2026-12-21T07:23:01+00:00\"}");
        is("228.4 1797837781000", rd[0] + " " + (long) rd[1]);
        is("null null", HaCore.reading("{\"state\":\"unavailable\",\"last_updated\":\"2026-12-21T07:00:00+00:00\"}") + " " + HaCore.reading("{\"state\":\"0\",\"last_updated\":\"2026-12-21T07:00:00+00:00\"}"));
        is("-1 0 0 1", HaCore.band(196) + " " + HaCore.band(207) + " " + HaCore.band(253) + " " + HaCore.band(258));
        String hist = "[[{\"entity_id\":\"switch.p\",\"state\":\"on\",\"last_changed\":\"2026-12-21T01:00:00+00:00\"},{\"state\":\"unavailable\",\"last_changed\":\"2026-12-21T01:10:27+00:00\"},"
            + "{\"state\":\"unknown\",\"last_changed\":\"2026-12-21T02:00:00+00:00\"},{\"state\":\"on\",\"last_changed\":\"2026-12-21T05:41:12+00:00\"}]]";
        long t0 = HaCore.iso("2026-12-21T01:05:00Z");
        is(HaCore.iso("2026-12-21T01:10:27Z") + " " + HaCore.iso("2026-12-21T05:41:12Z") + " 0 0", HaCore.change(hist, true, t0) + " " + HaCore.change(hist, false, t0)
            + " " + HaCore.change(hist, true, HaCore.iso("2026-12-21T03:00:00Z")) + " " + HaCore.change("[]", true, t0));
        is("{\"state\":\"on\",\"attributes\":{\"friendly_name\":\"Світло \\\"вдома\\\"\\u000a\",\"level\":74}}", HaCore.state("on", "friendly_name", "Світло \"вдома\"\n", "level", 74));
        is("{\"state\":\"5\",\"attributes\":{}}", HaCore.state("5"));
        // What a person copies from DTEK's site.
        String site = "За вашою адресою в даний момент відсутня електроенергія\nПричина: Екстренні відключення (Аварійне без застосування графіку погодинних відключень)\n"
            + "Час початку \u2013 12:32 23.12.2026\nОрієнтовний час відновлення електроенергії \u2013 до 16:32 24.12.2026\n\nДата оновлення інформації \u2013 13:17 24.12.2026\n\nУвага!\n"
            + "Графіки стабілізаційних відключень не діють. Час відновлення світла може змінюватись відповідно до ситуації";
        is("Екстренні відключення (Аварійне без застосування графіку погодинних відключень)|true|true|12:32 23.12|16:32 24.12|13:17 24.12", d(DtekCore.parse(site)));
        is(d(DtekCore.parse(site)), d(DtekCore.parse(site.replace('\n', ' ').replace(" \u2013", "\u00a0\u2014\u00a0"))));
        is(d(DtekCore.parse(site)), d(DtekCore.parse(site.replace("\n", "\r\n"))));
        is("Планові ремонтні роботи|false|false|09:00 25.12|17:00 25.12|-", d(DtekCore.parse("Причина: Планові ремонтні роботи\nЧас початку: 9:00 25.12.2026\nЧас відновлення: 17:00 25.12.2026")));
        is("|false|false|-|00:00 25.12|-", d(DtekCore.parse("Орієнтовний час відновлення електроенергії до 24:00 24.12.2026")));
        for (String bad : new String[] {"", "Привіт", "Час відновлення світла може змінюватись, о 12:00 24.12.2026 скажемо", site.replace("16:32", "26:32"), site.replace("16:32 24", "10:32 23"), site.replace("16:32 24.12.2026", "16:32 24.12.20261")})
            is("null", DtekCore.parse(bad));
        DtekCore.Info told = DtekCore.parse(site), later = DtekCore.parse(site.replace("16:32", "20:00"));
        is("true false false", DtekCore.moved(told.from, told.to, later) + " " + DtekCore.moved(told.from, told.to, told) + " " + DtekCore.moved(0, 0, told));
        // The voltage, read once a minute.
        VoltCore vc = new VoltCore();
        long m0 = 1_000_000_000L, mn = 60_000;
        StringBuilder vs = new StringBuilder();
        double[] day = new double[90];
        for (int i = 0; i < 90; i++) day[i] = i < 5 ? 228 : i < 9 ? 200 : i == 9 ? 230 : i < 40 ? (i == 20 ? 212 : 198) : i < 44 ? 185 : i < 55 ? 199 : 226;
        for (int i = 0; i < 90; i++) {
            VoltCore.Alarm al = vc.add(m0 + i * mn, day[i]);
            if (al != null) vs.append(i).append(':').append(al.level).append(al.over ? " over" : "").append(" ~").append(Math.round(al.volts))
                .append(al.min > 0 ? " " + Math.round(al.min) + "-" + Math.round(al.max) : "").append(" since ").append((al.since - m0) / mn)
                .append(al.over ? " for " + al.lasted / mn + " worst " + Math.round(al.worst) : "").append("; ");
        }
        // 5-8 a short dip, 20 one good minute: no alarm before 15 minutes in a row from 21; 40 dangerous at 42; back to normal from 55, for 10 minutes.
        is("35:LOW ~198 198-198 since 21; 42:DANGER_LOW ~185 since 21; 64:DANGER_LOW over ~226 since 21 for 34 worst 185; ", vs);
        vc = new VoltCore(); vs.setLength(0);
        for (int i = 0; i < 30; i++) { VoltCore.Alarm al = vc.add(m0 + i * mn, i < 3 ? 262 : 256); if (al != null) vs.append(i).append(':').append(al.level).append(al.over ? " over" : "").append("; "); }
        is("2:DANGER_HIGH; ", vs);   // dangerous at once, later only high: no second message
        is("HIGH DANGER_HIGH", vc.level + " " + vc.top);
        VoltCore saved = new VoltCore(); saved.load(vc.save());
        is(vc.save(), saved.save());
        // Missed readings: two readings 14 minutes apart aren't 15 minutes of low voltage.
        vc = new VoltCore();
        is("null null", s0(vc.add(m0, 198)) + " " + s0(vc.add(m0 + 14 * mn, 198)));
        vc.reset(); is("NORMAL", vc.level);
        // A blink shorter than 20 s is not an outage; neither is a 5 s return during one.
        c = new Core(true);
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
