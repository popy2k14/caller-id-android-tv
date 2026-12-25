package io.github.popy2k14.calleridtv;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Looks up name and photo for the number and sends the report. */
final class Reporter {
    static final String[] PERMISSIONS = {
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_CONTACTS
    };
    /** A single thread, so that "ended" never arrives before "ringing". */
    static final ExecutorService THREAD = Executors.newSingleThreadExecutor();

    private Reporter() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    static String target(Context c) { return prefs(c).getString("target", "homeassistant.local"); }

    static String device(Context c) { return prefs(c).getString("device", Build.MODEL); }

    static String password(Context c) { return prefs(c).getString("password", ""); }

    /** The key derived from the password, or null without a password. */
    private static byte[] key(Context c) {
        String k = prefs(c).getString("key", "");
        return k.isEmpty() ? null : Base64.decode(k, Base64.NO_WRAP);
    }

    /** Stores password and key. Runs on THREAD because deriving the key takes a moment. */
    static void setPassword(final Context c, final String password) {
        THREAD.execute(new Runnable() {
            @Override public void run() {
                if (password.equals(password(c))) return;
                try {
                    String k = password.isEmpty() ? ""
                        : Base64.encodeToString(SecureBox.deriveKey(password), Base64.NO_WRAP);
                    prefs(c).edit().putString("password", password).putString("key", k).commit();
                } catch (Exception e) {
                    addToLog(c, c.getString(R.string.error, e.toString()));
                }
            }
        });
    }

    static boolean granted(Context c, String permission) {
        return c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    /** Whether WhatsApp calls are reported. Needs the notification access as well. */
    static boolean appCalls(Context c) { return prefs(c).getBoolean("app_calls", true); }

    /** False in the standard APK, which has no notification listener. */
    static boolean hasListener(Context c) {
        try {
            c.getPackageManager().getServiceInfo(new ComponentName(c, AppCallListener.class), 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static boolean notificationAccess(Context c) {
        String on = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return on != null && on.contains(c.getPackageName() + "/");
    }

    /**
     * Uses Wi-Fi only, never mobile data. This needs no location permission.
     * With an active VPN its routes apply, because Android then forbids bypassing it.
     */
    private static final class WifiConnector implements Sender.Connector {
        private final ConnectivityManager cm;

        WifiConnector(Context c) { cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE); }

        @Override public HttpURLConnection open(URL url) throws IOException {
            Network local = null;
            for (Network n : cm.getAllNetworks()) {
                if (has(n, NetworkCapabilities.TRANSPORT_VPN)) continue;
                if (has(n, NetworkCapabilities.TRANSPORT_WIFI) || has(n, NetworkCapabilities.TRANSPORT_ETHERNET)) local = n;
            }
            if (local == null) throw new Sender.NoWifi();
            boolean vpn = has(cm.getActiveNetwork(), NetworkCapabilities.TRANSPORT_VPN);
            return (HttpURLConnection) (vpn ? url.openConnection() : local.openConnection(url));
        }

        private boolean has(Network n, int transport) {
            NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
            return caps != null && caps.hasTransport(transport);
        }
    }

    /** When the last ringing WhatsApp call was detected, see SystemClock.elapsedRealtime(). */
    private static volatile long appRingAt = -60000;

    static void appRinging() { appRingAt = SystemClock.elapsedRealtime(); }

    /** Waits a moment for the WhatsApp notification. True if it reports this call with the name. */
    static boolean namedByApp(Context c) {
        if (!hasListener(c) || !appCalls(c) || !notificationAccess(c)) return false;
        for (int i = 0; i <= 15; i++) {
            if (SystemClock.elapsedRealtime() - appRingAt < 5000) return true;
            SystemClock.sleep(100);
        }
        return false;
    }

    /** Reports a WhatsApp call. The photo comes from the contact, otherwise from the notification. */
    static void reportAppCall(Context c, String status, String name, Icon icon) {
        byte[] photo = null;
        if (status.equals("ringing")) {
            photo = photoByName(c, name);
            if (photo == null) photo = photo(c, icon);
        }
        send(c, status, name.isEmpty() ? c.getString(R.string.unknown) : name, photo, "WhatsApp");
    }

    private static byte[] photoByName(Context c, String name) {
        if (name.isEmpty() || !granted(c, Manifest.permission.READ_CONTACTS)) return null;
        String[] columns = {ContactsContract.Contacts.PHOTO_URI};
        try (Cursor k = c.getContentResolver().query(ContactsContract.Contacts.CONTENT_URI, columns,
                ContactsContract.Contacts.DISPLAY_NAME + " = ? AND " + ContactsContract.Contacts.PHOTO_URI
                + " IS NOT NULL", new String[] {name}, null)) {
            return k != null && k.moveToFirst() ? photo(c, k.getString(0)) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] photo(Context c, Icon icon) {
        if (icon == null) return null;
        try {
            Drawable d = icon.loadDrawable(c);
            int w = Math.max(1, d.getIntrinsicWidth());
            int h = Math.max(1, d.getIntrinsicHeight());
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            b.eraseColor(0xFFFFFFFF);
            d.setBounds(0, 0, w, h);
            d.draw(new Canvas(b));
            return jpeg(b);
        } catch (Exception e) {
            return null;
        }
    }

    /** Without this exemption Android can block the network while the phone is idle. */
    static boolean batteryExempt(Context c) {
        return ((PowerManager) c.getSystemService(Context.POWER_SERVICE))
            .isIgnoringBatteryOptimizations(c.getPackageName());
    }

    static void report(Context c, String status, String number, String info) {
        String name = "";
        byte[] photo = null;
        if (number != null && !number.isEmpty() && granted(c, Manifest.permission.READ_CONTACTS)) {
            Uri u = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
            String[] columns = {ContactsContract.PhoneLookup.DISPLAY_NAME,
                ContactsContract.PhoneLookup.PHOTO_URI, ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI};
            try (Cursor k = c.getContentResolver().query(u, columns, null, null, null)) {
                if (k != null && k.moveToFirst()) {
                    if (k.getString(0) != null) name = k.getString(0);
                    boolean ringing = status.equals("ringing"); // no photo needed otherwise
                    if (ringing) photo = photo(c, k.getString(1));
                    if (ringing && photo == null) photo = photo(c, k.getString(2));
                }
            } catch (Exception e) {
                // contact not readable: fall back to the number
            }
        }
        if (name.isEmpty()) name = number == null || number.isEmpty() ? c.getString(R.string.unknown) : number;
        send(c, status, name, photo, info);
    }

    static void send(Context c, String status, String name, byte[] photo, String info) {
        Date start = new Date();
        Map<String, String> f = new LinkedHashMap<String, String>();
        f.put("status", status);
        f.put("name", name);
        f.put("device", device(c));
        f.put("info", info);
        StringBuilder attempts = new StringBuilder();
        // Android allows a broadcast receiver about 10 seconds
        int code = Sender.sendWithRetry(target(c), f, photo, key(c), 4500, attempts, new WifiConnector(c));
        String time = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(start);
        addToLog(c, time + "  " + statusText(c, status) + "  " + name
                + (photo != null ? "  (" + c.getString(R.string.with_photo) + ")" : "")
                + "\n  " + resultText(c, code) + "\n" + attempts + "  " + info);
    }

    /** Adds a line for troubleshooting to the log. */
    static void note(final Context c, final String text) {
        final String time = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
        THREAD.execute(new Runnable() {
            @Override public void run() { addToLog(c.getApplicationContext(), time + "  " + text); }
        });
    }

    /** Keeps the last reports, newest first. Runs on THREAD only. */
    private static void addToLog(Context c, String entry) {
        String[] old = prefs(c).getString("log", "").split("\n\n");
        StringBuilder t = new StringBuilder(entry);
        for (int i = 0; i < old.length && i < 19; i++) {
            if (!old[i].isEmpty()) t.append("\n\n").append(old[i]);
        }
        prefs(c).edit().remove("last").putString("log", t.toString()).commit();
    }

    private static String resultText(Context c, int code) {
        switch (code) {
            case Sender.NO_WIFI: return c.getString(R.string.result_no_wifi);
            case 0: return c.getString(R.string.result_unreachable);
            case 200: return c.getString(R.string.result_ok);
            case 401: return c.getString(R.string.result_password_missing);
            case 403: return c.getString(R.string.result_password_wrong);
            case 412: return c.getString(R.string.result_clock);
            case 428: return c.getString(R.string.result_password_unused);
            default: return "HTTP " + code;
        }
    }

    /** Status as shown in the app. The report itself always uses the English keyword. */
    private static String statusText(Context c, String status) {
        return c.getString(status.equals("ringing") ? R.string.status_ringing
            : status.equals("answered") ? R.string.status_answered : R.string.status_ended);
    }

    private static byte[] photo(Context c, String uri) {
        if (uri == null) return null;
        try (InputStream in = c.getContentResolver().openInputStream(Uri.parse(uri))) {
            Bitmap b = BitmapFactory.decodeStream(in);
            if (b == null) return null;
            return jpeg(b);
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] jpeg(Bitmap b) {
        int max = Math.max(b.getWidth(), b.getHeight());
        if (max > 400) {
            b = Bitmap.createScaledBitmap(b, Math.max(1, b.getWidth() * 400 / max),
                Math.max(1, b.getHeight() * 400 / max), true);
        }
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 88, o);
        return o.toByteArray();
    }
}
