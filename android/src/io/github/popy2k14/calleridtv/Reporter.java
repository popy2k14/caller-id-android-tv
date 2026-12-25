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
import android.provider.ContactsContract;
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

    static boolean granted(Context c, String permission) {
        return c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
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
        Map<String, String> f = new LinkedHashMap<String, String>();
        f.put("status", status);
        f.put("name", name);
        f.put("device", device(c));
        f.put("info", info);
        String result = "";
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                int code = Sender.send(target(c), f, photo);
                result = "HTTP " + code;
                break;
            } catch (Exception e) {
                result = c.getString(R.string.error, e.getMessage());
            }
        }
        String time = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
        prefs(c).edit().putString("last",
            time + "  " + statusText(c, status) + "  " + name
                + (photo != null ? "  (" + c.getString(R.string.with_photo) + ")" : "") + "\n" + result + "\n" + info).apply();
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
