package tw.rock.sharphome;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/**
 * Loads bundled public root CAs (ISRG Root X1, GlobalSign R4, Google Trust Services R1-R4)
 * so Android 6.0.1 devices with outdated system CA stores can perform full TLSv1.2 verification.
 */
public class SslHelper {
    private static final String TAG = "SharpHome";
    private static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 6.0.1; SharpTV) SharpHome/1.7";
    private static final int CONNECT_TIMEOUT_MS = 6000;
    private static final int READ_TIMEOUT_MS = 8000;
    private static final int MAX_REDIRECTS = 4;

    private final SSLSocketFactory customSocketFactory;

    public SslHelper(Context context) {
        this.customSocketFactory = buildSocketFactory(context);
    }

    public SSLSocketFactory getSocketFactory() {
        return customSocketFactory;
    }

    private SSLSocketFactory buildSocketFactory(Context context) {
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);

            String[] certAssets = new String[] { "isrgrootx1.pem", "globalsign_r4.der", "gts_roots.pem" };
            int idx = 0;
            for (String assetName : certAssets) {
                try (InputStream is = context.getAssets().open(assetName)) {
                    for (Certificate ca : cf.generateCertificates(is)) {
                        ks.setCertificateEntry("ca_" + (idx++), ca);
                    }
                } catch (Exception ex) {
                    Log.w(TAG, "Could not load cert asset: " + assetName, ex);
                }
            }
            Log.i(TAG, "Loaded trusted CA count=" + idx);

            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            SSLContext ctx = SSLContext.getInstance("TLSv1.2");
            ctx.init(null, tmf.getTrustManagers(), null);
            return ctx.getSocketFactory();
        } catch (Exception e) {
            Log.e(TAG, "initCustomSsl failed", e);
            return null;
        }
    }

    public String httpGetString(String urlStr) throws Exception {
        String currentUrl = urlStr;
        for (int redirect = 0; redirect < MAX_REDIRECTS; redirect++) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(currentUrl);
                conn = openConnection(url, true);
                int code = conn.getResponseCode();
                if (isRedirect(code)) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.isEmpty()) throw new Exception("Empty redirect");
                    currentUrl = new URL(url, loc).toString();
                    continue;
                }
                if (code != 200) throw new Exception("HTTP " + code);
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                try (InputStream is = conn.getInputStream()) {
                    while ((n = is.read(buf)) != -1) {
                        baos.write(buf, 0, n);
                    }
                }
                return baos.toString("UTF-8");
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        throw new Exception("Too many redirects");
    }

    public boolean downloadToFile(String urlStr, File rawTmp) {
        String currentUrl = urlStr;
        for (int redirect = 0; redirect < MAX_REDIRECTS; redirect++) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(currentUrl);
                conn = openConnection(url, true);
                int code = conn.getResponseCode();
                if (isRedirect(code)) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.isEmpty()) return false;
                    currentUrl = new URL(url, loc).toString();
                    continue;
                }
                if (code != 200) {
                    Log.w(TAG, "Image HTTP " + code + " for " + currentUrl);
                    return false;
                }
                try (InputStream is = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(rawTmp)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        fos.write(buf, 0, n);
                    }
                    fos.flush();
                }
                return true;
            } catch (Exception e) {
                Log.e(TAG, "downloadToFile error: " + currentUrl, e);
                return false;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return false;
    }

    public HttpURLConnection openConnection(URL url, boolean useCustomSsl) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        if (conn instanceof HttpsURLConnection && useCustomSsl && customSocketFactory != null) {
            ((HttpsURLConnection) conn).setSSLSocketFactory(customSocketFactory);
        }
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        return conn;
    }

    private static boolean isRedirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }
}
