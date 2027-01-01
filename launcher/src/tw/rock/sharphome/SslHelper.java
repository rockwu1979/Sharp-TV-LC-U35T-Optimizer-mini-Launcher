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
 * Enforces HTTPS-only connections (including across redirects) and bounded response sizes.
 */
public class SslHelper {
    private static final String TAG = "SharpHome";
    private static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 6.0.1; SharpTV) SharpHome/1.8";
    private static final int CONNECT_TIMEOUT_MS = 6000;
    private static final int READ_TIMEOUT_MS = 8000;
    private static final int MAX_REDIRECTS = 4;
    private static final int MAX_TEXT_BYTES = 2 * 1024 * 1024;       // 2 MB cap for JSON/text APIs
    private static final long MAX_FILE_BYTES = 10L * 1024L * 1024L;  // 10 MB cap for image downloads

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
            if (!SharpHomeLogic.isHttpsUrl(currentUrl)) {
                throw new SecurityException("Refusing non-HTTPS URL");
            }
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
                int total = 0;
                try (InputStream is = conn.getInputStream()) {
                    while ((n = is.read(buf)) != -1) {
                        total += n;
                        if (total > MAX_TEXT_BYTES) {
                            throw new Exception("Response exceeded 2 MB safety limit");
                        }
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
            if (!SharpHomeLogic.isHttpsUrl(currentUrl)) {
                Log.w(TAG, "Refusing non-HTTPS image URL: " + currentUrl);
                return false;
            }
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
                long total = 0L;
                try (InputStream is = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(rawTmp)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        total += n;
                        if (total > MAX_FILE_BYTES) {
                            Log.w(TAG, "Aborted image download exceeding 10 MB limit");
                            return false;
                        }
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
        if (url == null || !"https".equalsIgnoreCase(url.getProtocol())) {
            throw new SecurityException("HTTPS protocol required");
        }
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
