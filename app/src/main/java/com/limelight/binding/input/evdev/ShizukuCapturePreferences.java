package com.limelight.binding.input.evdev;

import android.content.Context;
import android.content.SharedPreferences;

public final class ShizukuCapturePreferences {
    public static final String FILE = "ShizukuInputConsent";

    private ShizukuCapturePreferences() {
    }

    public static SharedPreferences local(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
}
