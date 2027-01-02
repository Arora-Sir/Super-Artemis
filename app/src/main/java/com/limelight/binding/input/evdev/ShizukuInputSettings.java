package com.limelight.binding.input.evdev;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.widget.Toast;

import androidx.preference.CheckBoxPreference;
import androidx.preference.Preference;

import com.limelight.R;

import rikka.shizuku.Shizuku;

public final class ShizukuInputSettings implements AutoCloseable {
    private static final int PERMISSION_REQUEST = 10042;

    private final Context context;
    private final SharedPreferences local;
    private final CheckBoxPreference keyboard;
    private final CheckBoxPreference mouse;
    private CheckBoxPreference awaitingPermission;
    private final Shizuku.OnBinderReceivedListener received = this::refresh;
    private final Shizuku.OnBinderDeadListener dead = this::refresh;
    private final Shizuku.OnRequestPermissionResultListener permission = this::permissionResult;

    public ShizukuInputSettings(Context context, CheckBoxPreference keyboard, CheckBoxPreference mouse) {
        this.context = context;
        this.local = ShizukuCapturePreferences.local(context);
        this.keyboard = keyboard;
        this.mouse = mouse;
        keyboard.setChecked(local.getBoolean(keyboard.getKey(), false));
        mouse.setChecked(local.getBoolean(mouse.getKey(), false));
        keyboard.setOnPreferenceChangeListener(this::change);
        mouse.setOnPreferenceChangeListener(this::change);
        Shizuku.addRequestPermissionResultListener(permission);
        Shizuku.addBinderReceivedListenerSticky(received);
        Shizuku.addBinderDeadListener(dead);
        refresh();
    }

    private boolean change(Preference preference, Object value) {
        boolean enabled = Boolean.TRUE.equals(value);
        if (!enabled || ShizukuInputCapture.hasPermission()) {
            local.edit().putBoolean(preference.getKey(), enabled).apply();
            return true;
        }

        if (!ShizukuInputCapture.isShizukuRunning() || !ShizukuInputCapture.isAdbBackend()) {
            Toast.makeText(context, status(), Toast.LENGTH_SHORT).show();
        } else if (awaitingPermission == null) {
            awaitingPermission = (CheckBoxPreference) preference;
            if (!ShizukuInputCapture.requestPermission(PERMISSION_REQUEST)) awaitingPermission = null;
        }
        return false;
    }

    private void permissionResult(int request, int result) {
        if (request != PERMISSION_REQUEST) return;
        CheckBoxPreference preference = awaitingPermission;
        awaitingPermission = null;
        if (preference != null && result == PackageManager.PERMISSION_GRANTED
                && ShizukuInputCapture.hasPermission()) {
            local.edit().putBoolean(preference.getKey(), true).apply();
            preference.setChecked(true);
        }
        refresh();
    }

    private int status() {
        if (!ShizukuInputCapture.isShizukuRunning()) return R.string.shizuku_status_not_running;
        if (!ShizukuInputCapture.isAdbBackend()) return R.string.shizuku_status_requires_adb;
        if (!ShizukuInputCapture.hasPermission()) return R.string.shizuku_status_not_granted;
        return R.string.shizuku_status_ready;
    }

    public void refresh() {
        if (!ShizukuInputCapture.isShizukuRunning()) awaitingPermission = null;
        if (ShizukuInputCapture.isAdbBackend() && !ShizukuInputCapture.hasPermission()) {
            local.edit().remove(keyboard.getKey()).remove(mouse.getKey()).apply();
            keyboard.setChecked(false);
            mouse.setChecked(false);
        }
        String status = context.getString(status());
        keyboard.setSummary(context.getString(R.string.summary_shizuku_key_grab) + "\n" + status);
        mouse.setSummary(context.getString(R.string.summary_shizuku_mouse_grab) + "\n" + status);
    }

    @Override
    public void close() {
        Shizuku.removeRequestPermissionResultListener(permission);
        Shizuku.removeBinderReceivedListener(received);
        Shizuku.removeBinderDeadListener(dead);
    }
}
