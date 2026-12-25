package io.github.popy2k14.calleridtv;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.GeneralSecurityException;
import java.util.Map;

/** Sends a report as multipart/form-data. Plain Java, no Android classes. */
final class Sender {
    /** Opens the connection over the right network. */
    interface Connector {
        HttpURLConnection open(URL url) throws IOException;
    }

    /** Thrown by a Connector while the phone is not connected to Wi-Fi. */
    static final class NoWifi extends IOException {
        NoWifi() { super("no Wi-Fi"); }
    }

    static final int NO_WIFI = -1;
    private static final int WIFI_WAIT_MS = 2000;

    private Sender() {}

    /** "192.168.1.5" -> http://192.168.1.5:7676/call; a full URL is kept as it is. */
    static String url(String target) {
        String z = target.trim();
        if (!z.startsWith("http://") && !z.startsWith("https://")) z = "http://" + z;
        int start = z.indexOf("//") + 2;
        int path = z.indexOf('/', start);
        String host = path < 0 ? z.substring(start) : z.substring(start, path);
        String suffix = path < 0 ? "" : z.substring(path);
        if (suffix.isEmpty() || suffix.equals("/")) {
            if (z.startsWith("http://") && host.indexOf(':') < 0) host += ":7676";
            suffix = "/call";
        }
        return z.substring(0, start) + host + suffix;
    }

    /**
     * Repeats the report until it arrives or the time is up. Right after the phone wakes up,
     * the network can be blocked or not ready for a moment. Failed attempts are added to log.
     * Returns the HTTP status, 0 if Home Assistant was not reached, or NO_WIFI.
     */
    static int sendWithRetry(String target, Map<String, String> fields, byte[] photo, byte[] key,
            long budgetMs, StringBuilder log, Connector connector) {
        long start = System.nanoTime();
        long pause = 200;
        while (true) {
            long begin = (System.nanoTime() - start) / 1000000;
            try {
                int code = send(target, fields, photo, key, connector);
                log.append("  ").append(begin).append(" ms: HTTP ").append(code).append('\n');
                return code;
            } catch (NoWifi e) {
                // Wi-Fi may just be waking up, but away from home there is nothing to wait for
                if (begin >= WIFI_WAIT_MS) return NO_WIFI;
            } catch (Exception e) {
                log.append("  ").append(begin).append(" ms: ").append(e).append('\n');
            }
            if ((System.nanoTime() - start) / 1000000 + pause >= budgetMs) return 0;
            try {
                Thread.sleep(pause);
            } catch (InterruptedException e) {
                return 0;
            }
            pause = Math.min(pause * 2, 800);
        }
    }

    /** Encrypts the report if key is not null. */
    static int send(String target, Map<String, String> fields, byte[] photo, byte[] key,
            Connector connector)
            throws IOException, GeneralSecurityException {
        String boundary = "call" + Long.toHexString(System.nanoTime());
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (Map.Entry<String, String> f : fields.entrySet()) {
            b.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + f.getKey()
                    + "\"\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n").getBytes("UTF-8"));
            b.write(f.getValue().getBytes("UTF-8"));
            b.write("\r\n".getBytes("UTF-8"));
        }
        if (photo != null) {
            b.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"photo\"; "
                    + "filename=\"photo.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n").getBytes("UTF-8"));
            b.write(photo);
            b.write("\r\n".getBytes("UTF-8"));
        }
        b.write(("--" + boundary + "--\r\n").getBytes("UTF-8"));
        byte[] data = b.toByteArray();
        String type = "multipart/form-data; boundary=" + boundary;
        if (key != null) {
            data = SecureBox.seal(key, type, data, System.currentTimeMillis());
            type = SecureBox.CONTENT_TYPE;
        }

        HttpURLConnection c = connector.open(new URL(url(target)));
        try {
            c.setConnectTimeout(1500);
            c.setReadTimeout(2500);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(data.length);
            c.setRequestProperty("Content-Type", type);
            OutputStream o = c.getOutputStream();
            o.write(data);
            o.close();
            return c.getResponseCode();
        } finally {
            c.disconnect();
        }
    }
}
