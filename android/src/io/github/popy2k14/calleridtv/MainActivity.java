package io.github.popy2k14.calleridtv;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity
        implements SharedPreferences.OnSharedPreferenceChangeListener {
    private EditText target;
    private EditText device;
    private EditText password;
    private TextView info;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(pad, pad, pad, pad);

        l.addView(text(getString(R.string.label_target)));
        target = field(Reporter.target(this), InputType.TYPE_TEXT_VARIATION_URI);
        l.addView(target);
        l.addView(text(getString(R.string.label_device)));
        device = field(Reporter.device(this), InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        l.addView(device);
        l.addView(text(getString(R.string.label_password)));
        password = field(Reporter.password(this), InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setTransformationMethod(PasswordTransformationMethod.getInstance());
        l.addView(password);
        CheckBox show = new CheckBox(this);
        show.setText(getString(R.string.show_password));
        show.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) {
                password.setTransformationMethod(on ? null : PasswordTransformationMethod.getInstance());
                password.setSelection(password.getText().length());
            }
        });
        l.addView(show);
        CheckBox calls = new CheckBox(this);
        calls.setText(getString(R.string.app_calls));
        calls.setChecked(Reporter.appCalls(this));
        calls.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) {
                Reporter.prefs(MainActivity.this).edit().putBoolean("app_calls", on).apply();
            }
        });
        if (Reporter.hasListener(this)) l.addView(calls);

        l.addView(button(getString(R.string.button_save), new Runnable() {
            public void run() { save(); }
        }));
        l.addView(button(getString(R.string.button_permissions), new Runnable() {
            public void run() { requestPermissions(Reporter.PERMISSIONS, 1); }
        }));
        l.addView(button(getString(R.string.button_battery), new Runnable() {
            public void run() {
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.fromParts("package", getPackageName(), null)));
            }
        }));
        if (Reporter.hasListener(this)) l.addView(button(getString(R.string.button_notifications), new Runnable() {
            public void run() { startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }
        }));
        l.addView(button(getString(R.string.button_app_settings), new Runnable() {
            public void run() {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
            }
        }));
        l.addView(button(getString(R.string.button_test_ringing), new Runnable() {
            public void run() { test("ringing"); }
        }));
        l.addView(button(getString(R.string.button_test_ended), new Runnable() {
            public void run() { test("ended"); }
        }));
        info = text("");
        info.setPadding(0, pad, 0, 0);
        info.setTextIsSelectable(true);
        l.addView(info);

        ScrollView s = new ScrollView(this);
        s.addView(l);
        setContentView(s);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Reporter.prefs(this).registerOnSharedPreferenceChangeListener(this);
        refresh();
    }

    @Override
    protected void onPause() {
        Reporter.prefs(this).unregisterOnSharedPreferenceChangeListener(this);
        save();
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) { refresh(); }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        runOnUiThread(new Runnable() { public void run() { refresh(); } });
    }

    private void save() {
        String t = target.getText().toString().trim();
        String d = device.getText().toString().trim();
        SharedPreferences.Editor e = Reporter.prefs(this).edit();
        if (!t.isEmpty()) e.putString("target", t);
        if (!d.isEmpty()) e.putString("device", d);
        e.apply();
        Reporter.setPassword(getApplicationContext(), password.getText().toString().trim());
    }

    private void test(final String status) {
        save();
        Reporter.THREAD.execute(new Runnable() {
            public void run() { Reporter.send(getApplicationContext(), status, getString(R.string.test_call), null, getString(R.string.test)); }
        });
    }

    private void refresh() {
        int[] names = {R.string.permission_phone, R.string.permission_call_log, R.string.permission_contacts};
        StringBuilder t = new StringBuilder();
        t.append(getString(R.string.title_permissions)).append('\n');
        for (int i = 0; i < names.length; i++) {
            t.append(Reporter.granted(this, Reporter.PERMISSIONS[i]) ? "\u2713 " : "\u2717 ").append(getString(names[i])).append('\n');
        }
        t.append(Reporter.batteryExempt(this) ? "\u2713 " : "\u2717 ").append(getString(R.string.battery_exempt)).append('\n');
        if (Reporter.hasListener(this)) t.append(Reporter.notificationAccess(this) ? "\u2713 " : "\u2717 ").append(getString(R.string.notification_access)).append('\n');
        t.append('\n').append(getString(R.string.title_target)).append('\n').append(Sender.url(Reporter.target(this)))
            .append('\n').append(getString(Reporter.password(this).isEmpty() ? R.string.not_encrypted : R.string.encrypted));
        t.append("\n\n").append(getString(R.string.title_last)).append('\n')
            .append(Reporter.prefs(this).getString("log", getString(R.string.none_yet)));
        info.setText(t.toString());
    }

    private TextView text(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        return t;
    }

    private EditText field(String s, int type) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | type);
        e.setSingleLine(true);
        e.setText(s);
        return e;
    }

    private Button button(String s, final Runnable r) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { r.run(); }
        });
        return b;
    }
}
