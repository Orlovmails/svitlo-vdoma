package local.powerwatch;

import local.powerwatch.Core.Event;
import local.powerwatch.Core.Kind;

/** Plays outages against Core. Run by build.sh. */
public class CoreTest {
    static int n;
    static void is(Object want, Object got) { n++; if (!String.valueOf(want).equals(String.valueOf(got))) throw new AssertionError("want " + want + ", got " + got); }
    static String s(Event e) { return e == null ? "null" : e.kind + "@" + e.at / 1000; }

    public static void main(String[] a) {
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
        System.out.println("CoreTest: " + n + " checks passed");
    }
}
