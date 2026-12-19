package local.powerwatch;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/** The operators' sites. */
final class Http implements Sources.Web {
    private static final int MOST = 8 << 20;
    private static SSLSocketFactory trust;

    /** [roots] are certificates to trust besides Android's own: an old Android doesn't know those of some operators. */
    Http(InputStream roots) {
        synchronized (Http.class) {
            try (InputStream in = roots) { if (trust == null) trust = factory(in); }
            catch (IOException | GeneralSecurityException e) { android.util.Log.w("PowerWatch", "certificates: " + e); }
        }
    }

    private static X509TrustManager manager(KeyStore k) throws GeneralSecurityException {
        TrustManagerFactory f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        f.init(k);
        for (TrustManager m : f.getTrustManagers()) if (m instanceof X509TrustManager) return (X509TrustManager) m;
        throw new GeneralSecurityException("no trust manager");
    }

    private static SSLSocketFactory factory(InputStream roots) throws IOException, GeneralSecurityException {
        KeyStore k = KeyStore.getInstance(KeyStore.getDefaultType());
        k.load(null, null);
        int n = 0;
        for (Certificate c : CertificateFactory.getInstance("X.509").generateCertificates(roots)) k.setCertificateEntry("root" + n++, c);
        X509TrustManager system = manager(null), more = manager(k);
        SSLContext s = SSLContext.getInstance("TLS");
        s.init(null, new TrustManager[] {new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String type) throws CertificateException { system.checkClientTrusted(chain, type); }
            @Override public void checkServerTrusted(X509Certificate[] chain, String type) throws CertificateException {
                try { system.checkServerTrusted(chain, type); } catch (CertificateException e) { more.checkServerTrusted(chain, type); }
            }
            @Override public X509Certificate[] getAcceptedIssuers() { return system.getAcceptedIssuers(); }
        }}, null);
        return s.getSocketFactory();
    }

    private static byte[] ask(String url, String form, String... headers) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            if (h instanceof HttpsURLConnection && trust != null) ((HttpsURLConnection) h).setSSLSocketFactory(trust);
            h.setConnectTimeout(10_000); h.setReadTimeout(20_000);
            // Its own name: to what looks like a browser or a library, a site may answer with another schedule.
            h.setRequestProperty("User-Agent", "svitlo-vdoma/2.0");
            for (int i = 0; i < headers.length; i += 2) h.setRequestProperty(headers[i], headers[i + 1]);
            if (form != null) {
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                h.getOutputStream().write(form.getBytes("UTF-8"));
            }
            int code = h.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            try (InputStream in = h.getInputStream()) {
                for (int k; (k = in.read(b)) > 0; ) { o.write(b, 0, k); if (o.size() > MOST) throw new IOException("too long an answer"); }
            }
            return o.toByteArray();
        } finally { h.disconnect(); }
    }

    @Override public String get(String url, String charset, String... headers) throws IOException { return new String(ask(url, null, headers), charset == null ? "UTF-8" : charset); }
    @Override public String post(String url, String name, String value) throws IOException { return new String(ask(url, name + "=" + Places.url(value)), "UTF-8"); }

    @Override public Pics.Pic png(String url) throws IOException {
        byte[] b = ask(url, null);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        if (o.outWidth <= 0 || o.outWidth > 3000 || o.outHeight <= 0 || o.outHeight > 3000) throw new IOException("a picture of another size");
        o.inJustDecodeBounds = false;
        try {
            Bitmap p = BitmapFactory.decodeByteArray(b, 0, b.length, o);
            if (p == null) throw new IOException("not a picture");
            int w = p.getWidth(), h = p.getHeight();
            int[] px = new int[w * h];
            p.getPixels(px, 0, w, 0, 0, w, h);
            p.recycle();
            for (int i = 0; i < px.length; i++) {
                int a = px[i] >>> 24, c = px[i];
                if (a != 255) px[i] = over(c >> 16 & 255, a) << 16 | over(c >> 8 & 255, a) << 8 | over(c & 255, a);
            }
            return new Pics.Pic(w, h, px);
        } catch (OutOfMemoryError e) { throw new IOException("no memory for the picture"); }
    }
    private static int over(int v, int a) { return (v * a + 255 * (255 - a)) / 255; }
}
