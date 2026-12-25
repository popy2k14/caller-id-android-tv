package io.github.popy2k14.calleridtv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.telephony.TelephonyManager;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Android reports every state twice: once without and once with the number.
 * While ringing, only the one with the number counts.
 */
public class CallReceiver extends BroadcastReceiver {
    private static final AtomicInteger EVENTS = new AtomicInteger();
    private static final Object LOCK = new Object();

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(intent.getAction())) return;
        String state = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
        if (state == null) return;
        final Context app = context.getApplicationContext();
        final String number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER);
        final String info = info(app, intent.hasExtra(TelephonyManager.EXTRA_INCOMING_NUMBER), number);

        if (TelephonyManager.EXTRA_STATE_RINGING.equals(state)
                && !intent.hasExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
                && Reporter.granted(app, Reporter.PERMISSIONS[1])) {
            // The broadcast with the number follows shortly. No goAsync here: Android delivers it
            // only after this one has finished. Report "Unknown" only if it never arrives.
            final int seen = EVENTS.get();
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() {
                    if (EVENTS.get() == seen) process(app, "ringing", null, info, null);
                }
            }, 2500);
            return;
        }
        final PendingResult pending = goAsync();
        EVENTS.incrementAndGet();
        process(app, TelephonyManager.EXTRA_STATE_RINGING.equals(state) ? "ringing"
            : TelephonyManager.EXTRA_STATE_OFFHOOK.equals(state) ? "answered" : "ended", number, info, pending);
    }

    /** For troubleshooting: granted permissions and whether Android passed a number (not the number itself). */
    private static String info(Context c, boolean hasField, String number) {
        return "Android " + Build.VERSION.SDK_INT
            + entry(c, R.string.permission_phone, Reporter.granted(c, Reporter.PERMISSIONS[0]))
            + entry(c, R.string.permission_call_log, Reporter.granted(c, Reporter.PERMISSIONS[1]))
            + entry(c, R.string.permission_contacts, Reporter.granted(c, Reporter.PERMISSIONS[2]))
            + entry(c, R.string.number_field, hasField)
            + entry(c, R.string.number, number != null && !number.isEmpty());
    }

    private static String entry(Context c, int label, boolean b) {
        return ", " + c.getString(label) + ": " + c.getString(b ? R.string.yes : R.string.no);
    }

    private static void process(final Context app, final String status, String newNumber,
            final String info, final PendingResult pending) {
        final String number;
        synchronized (LOCK) {
            SharedPreferences p = Reporter.prefs(app);
            long age = System.currentTimeMillis() - p.getLong("state_time", 0);
            boolean hasNumber = newNumber != null && !newNumber.isEmpty();
            String stored = p.getString("number", "");
            // If the number arrives after the first report, report again with the name
            boolean late = status.equals("ringing") && hasNumber && stored.isEmpty();
            if (status.equals(p.getString("state", "")) && age >= 0 && age < 5000 && !late) {
                if (pending != null) pending.finish(); // same event, just broadcast twice
                return;
            }
            number = hasNumber ? newNumber : status.equals("ringing") ? "" : stored;
            p.edit().putString("state", status)
                .putString("number", status.equals("ended") ? "" : number)
                .putLong("state_time", System.currentTimeMillis()).commit();
        }
        Reporter.THREAD.execute(new Runnable() {
            @Override public void run() {
                try {
                    // WhatsApp calls arrive here too, but without a number. Its notification has the name.
                    boolean named = status.equals("ringing") && number.isEmpty() && Reporter.namedByApp(app);
                    if (!named) Reporter.report(app, status, number, info);
                } finally { if (pending != null) pending.finish(); }
            }
        });
    }
}
