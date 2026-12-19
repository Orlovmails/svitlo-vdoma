package local.powerwatch;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Looks for the smart plug on the home network. Blocks for a few seconds. */
final class Net {
    static Network wifi(Context c) {
        ConnectivityManager m = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        for (Network n : m.getAllNetworks()) {
            NetworkCapabilities k = m.getNetworkCapabilities(n);
            if (k != null && k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return n;
        }
        return null;
    }

    /** Whether the plug answers; null when its silence would mean nothing: no address, no Wi-Fi, or the router is silent too. */
    static Boolean plug(Context c, String host) {
        if (host.isEmpty()) return null;
        Network w = wifi(c);
        if (w == null) return null;
        if (alive(w, host)) return true;
        return router(c) ? false : null;
    }

    /** Whether the router answers on the Wi-Fi network. */
    static boolean router(Context c) {
        Network w = wifi(c);
        int g = ((WifiManager) c.getSystemService(Context.WIFI_SERVICE)).getDhcpInfo().gateway;
        return w != null && g != 0 && alive(w, (g & 255) + "." + (g >> 8 & 255) + "." + (g >> 16 & 255) + "." + (g >>> 24));
    }

    private static boolean alive(Network w, String host) { return ping(host) || ping(host) || connects(w, host); }

    private static boolean ping(String host) {
        Process p = null;
        try {
            p = new ProcessBuilder("/system/bin/ping", "-c", "1", "-W", "2", host).redirectErrorStream(true).start();
            p.getOutputStream().close();
            byte[] b = new byte[1024];
            while (p.getInputStream().read(b) > 0) { /* drained */ }
            return p.waitFor() == 0;
        } catch (Exception e) { return false; } finally { if (p != null) p.destroy(); }
    }

    /** Through Wi-Fi even when Android prefers the mobile network. A refused connection is an answer too. */
    private static boolean connects(Network w, String host) {
        try (Socket s = w.getSocketFactory().createSocket()) {
            s.connect(new InetSocketAddress(w.getByName(host), 80), 2000);
            return true;
        } catch (ConnectException e) { return String.valueOf(e.getMessage()).contains("ECONNREFUSED"); }
        catch (Exception e) { return false; }
    }
}
