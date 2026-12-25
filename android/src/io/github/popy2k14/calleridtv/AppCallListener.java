package io.github.popy2k14.calleridtv;

import android.app.Notification;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/** Detects WhatsApp calls by their notification. All other notifications are ignored. */
public class AppCallListener extends NotificationListenerService {
    private static final String CATEGORY_CALL = "call";
    private final AppCall call = new AppCall();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String name = "";
    private String lastSeen = "";

    private final Runnable checkGone = new Runnable() {
        @Override public void run() {
            try {
                StatusBarNotification[] active = getActiveNotifications();
                for (int i = 0; active != null && i < active.length; i++) {
                    if (isCall(active[i])) return; // e.g. replaced by the one of the running call
                }
            } catch (RuntimeException e) {
                // not connected any more: treat the call as ended
            }
            lastSeen = "";
            report(call.gone(), null);
        }
    };

    @Override
    public void onListenerConnected() {
        try {
            StatusBarNotification[] active = getActiveNotifications();
            for (int i = 0; active != null && i < active.length; i++) onNotificationPosted(active[i]);
        } catch (RuntimeException e) {
            // nothing to catch up on
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification s) {
        if (!isCall(s) || !Reporter.appCalls(this)) return;
        handler.removeCallbacks(checkGone);
        Notification n = s.getNotification();
        int type = n.extras.getInt("android.callType", 0);
        int actions = n.actions == null ? 0 : n.actions.length;
        boolean timer = n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false);
        boolean incoming = AppCall.isIncoming(type, n.fullScreenIntent != null, actions, timer);

        // For troubleshooting: only how the notification is built, never its content
        String seen = "type " + type + ", full screen " + (n.fullScreenIntent != null) + ", actions " + actions
            + ", timer " + timer + " -> " + (incoming ? "incoming" : "running or outgoing");
        if (!seen.equals(lastSeen)) Reporter.note(this, "WhatsApp: " + seen);
        lastSeen = seen;

        String status = call.shown(incoming);
        if ("ringing".equals(status)) {
            Reporter.appRinging();
            CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
            name = title == null ? "" : title.toString().trim();
        }
        report(status, "ringing".equals(status) ? n.getLargeIcon() : null);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification s) {
        if (!isCall(s)) return;
        // Accepting a call can replace the notification, so look again a moment later
        handler.removeCallbacks(checkGone);
        handler.postDelayed(checkGone, 1000);
    }

    private static boolean isCall(StatusBarNotification s) {
        String app = s.getPackageName();
        return ("com.whatsapp".equals(app) || "com.whatsapp.w4b".equals(app))
            && CATEGORY_CALL.equals(s.getNotification().category);
    }

    private void report(final String status, final Icon icon) {
        if (status == null) return;
        final String caller = name;
        Reporter.THREAD.execute(new Runnable() {
            @Override public void run() {
                Reporter.reportAppCall(getApplicationContext(), status, caller, icon);
            }
        });
    }
}
