package io.github.popy2k14.calleridtv;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.ContactsContract;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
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
        int code = Sender.sendWithRetry(target(c), f, photo, key(c), 5500, attempts);
        String time = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(start);
        addToLog(c, time + "  " + statusText(c, status) + "  " + name
                + (photo != null ? "  (" + c.getString(R.string.with_photo) + ")" : "")
                + "\n  " + resultText(c, code) + "\n" + attempts + "  " + info);
    }

    /** Keeps the last reports, newest first. */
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
            int max = Math.max(b.getWidth(), b.getHeight());
            if (max > 400) {
                b = Bitmap.createScaledBitmap(b, Math.max(1, b.getWidth() * 400 / max),
                    Math.max(1, b.getHeight() * 400 / max), true);
            }
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 88, o);
            return o.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }
}
