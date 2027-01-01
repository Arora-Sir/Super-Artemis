package com.limelight.binding.input.evdev;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import android.content.Context;
import android.os.Build;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

// Verifies API 21-23 compatibility: ShizukuBridge is never loaded and defaults stay safely off.
// Robolectric 4.16 drops the API 21/22 Android jars, so we run on SDK 23 and sweep SDK_INT=21..23.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23, shadows = {ShadowMoonBridge.class})
public class ShizukuApi21CompatTest {

    @Test
    public void api21To23ReportUnsupportedWithoutLoadingShizuku() {
        int originalSdk = Build.VERSION.SDK_INT;
        try {
            for (int sdk : new int[]{21, 22, 23}) {
                ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", sdk);
                assertFalse("Expected unsupported at SDK " + sdk, ShizukuInputCapture.isSupported());
                assertFalse(ShizukuInputCapture.isShizukuRunning());
                assertFalse(ShizukuInputCapture.hasPermission());
                assertEquals(-1, ShizukuInputCapture.getServerUid());
                ShizukuInputCapture.requestPermission(10042);
            }
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION.class, "SDK_INT", originalSdk);
        }

        Context context = ApplicationProvider.getApplicationContext();
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit();
        PreferenceConfiguration config = PreferenceConfiguration.readPreferences(context);
        assertFalse(config.enableShizukuKeyGrab);
        assertFalse(config.enableShizukuMouseGrab);
    }
}
