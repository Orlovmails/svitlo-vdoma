package local.powerwatch;

import android.content.Context;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.os.SystemClock;
import java.util.List;

/** Brings Wi-Fi back when Android doesn't. Used from one thread. */
final class WifiKeeper {
    private static final int SILENT = 3;
    private final Context c;
    private final WifiManager wifi;
    private final WifiManager.WifiLock lock;
    private final WifiCore core = new WifiCore();
    /** The router has answered on this connection, so its silence means something. */
    private boolean answered;
    private int silent;
    private long checkedAt;

    WifiKeeper(Context c) {
        this.c = c;
        wifi = (WifiManager) c.getSystemService(Context.WIFI_SERVICE);
        lock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "powerwatch");
        lock.setReferenceCounted(false);
    }

    /** Returns how long Wi-Fi was gone if it has just come back, else 0. */
    long step(boolean wanted) {
        if (!wanted) { if (lock.isHeld()) lock.release(); return 0; }
        if (!lock.isHeld()) lock.acquire();
        boolean connected = Net.wifi(c) != null;
        // After a silent router only its answer counts: a new connection alone proves nothing.
        if (!connected) { if (silent < SILENT) { answered = false; silent = 0; } }
        else if (!answered || silent > 0 || SystemClock.elapsedRealtime() - checkedAt > 30_000) {
            checkedAt = SystemClock.elapsedRealtime();
            if (Net.router(c)) { answered = true; silent = 0; } else if (answered) silent++;
        }
        long now = SystemClock.elapsedRealtime(), gone = core.gone(now);
        boolean works = connected && silent < SILENT;
        switch (core.step(now, works, wifi.isWifiEnabled())) {
            case ENABLE: wifi.setWifiEnabled(true); break;
            case RECONNECT: enableHome(); wifi.startScan(); if (connected) wifi.reassociate(); else wifi.reconnect(); break;
            case RESTART:
                wifi.setWifiEnabled(false);
                SystemClock.sleep(4000);
                wifi.setWifiEnabled(true);
                break;
            default:
        }
        return works ? gone : 0;
    }

    void stop() { if (lock.isHeld()) lock.release(); }

    /** Android may have switched a saved network off after failures. Open ones are left as they are. */
    private void enableHome() {
        List<WifiConfiguration> l = wifi.getConfiguredNetworks();
        if (l != null) for (WifiConfiguration n : l) if (!n.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.NONE)) wifi.enableNetwork(n.networkId, false);
    }
}
