package io.github.popy2k14.calleridtv;

/** State of a call in an app such as WhatsApp. Plain Java, no Android classes. */
final class AppCall {
    /** Values of Notification.EXTRA_CALL_TYPE (Android 12 and newer), 0 if missing. */
    static final int TYPE_INCOMING = 1;

    private boolean ringing;
    private boolean answered;

    /** Does not depend on the language: only a ringing call can be accepted. */
    static boolean isIncoming(int callType, boolean fullScreen, int actions, boolean timer) {
        if (callType != 0) return callType == TYPE_INCOMING;
        return !timer && (fullScreen || actions >= 2);
    }

    /** A call notification was shown or updated. Returns the status to report or null. */
    String shown(boolean incoming) {
        if (incoming) {
            if (ringing || answered) return null;
            ringing = true;
            return "ringing";
        }
        if (!ringing) return null; // outgoing call, or already reported
        ringing = false;
        answered = true;
        return "answered";
    }

    /** No call notification is left. Returns the status to report or null. */
    String gone() {
        boolean active = ringing || answered;
        ringing = false;
        answered = false;
        return active ? "ended" : null;
    }
}
