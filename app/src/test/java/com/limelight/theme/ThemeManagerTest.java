package com.limelight.theme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Checkable;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.R;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class})
public class ThemeManagerTest {
    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().clear().commit();
    }

    @Test
    public void materialIsTheDefaultAndUnknownValuesNormalizeToMaterial() {
        assertEquals(ThemeManager.MATERIAL_YOU, ThemeManager.currentStyle(context));
        prefs.edit().putString(ThemeManager.PREF_KEY, "neon").commit();
        assertEquals(ThemeManager.MATERIAL_YOU, ThemeManager.currentStyle(context));
        assertEquals(ThemeManager.MATERIAL_YOU, prefs.getString(ThemeManager.PREF_KEY, null));
    }

    @Test
    public void aSavedClassicChoiceUpdatesOnlyTheStylePreference() {
        prefs.edit().putString(ThemeManager.PREF_KEY, "classic")
                .putBoolean("app_style_chosen", true)
                .putString(ThemeManager.PREF_SCHEME, ThemeManager.SCHEME_CUSTOM)
                .putString(ThemeManager.PREF_CUSTOM_COLOR, "#112233")
                .putBoolean(ThemeManager.PREF_AMOLED, true)
                .putInt("bitrate", 22000)
                .commit();
        java.util.Map<String, Object> expected = new java.util.HashMap<>(prefs.getAll());
        expected.put(ThemeManager.PREF_KEY, ThemeManager.MATERIAL_YOU);
        assertEquals(ThemeManager.MATERIAL_YOU, ThemeManager.currentStyle(context));
        assertEquals(expected, prefs.getAll());
        assertEquals(ThemeManager.MATERIAL_YOU, ThemeManager.currentStyle(context));
        assertEquals(expected, prefs.getAll());
    }

    @Test
    public void materialYouIsUsedOnAndroid12AndNoticedAsAChange() {
        prefs.edit().putString(ThemeManager.PREF_KEY, ThemeManager.MATERIAL_YOU).commit();
        assertTrue(ThemeManager.isMaterialYou(context));
        assertTrue(ThemeManager.needsRecreate(context, "classic"));
        // What an activity applied includes the color scheme, so a scheme change also rebuilds it
        assertFalse(ThemeManager.needsRecreate(context, ThemeManager.MATERIAL_YOU + ":" + ThemeManager.SCHEME_WALLPAPER));
    }

    @Test
    @Config(sdk = 30)
    public void staticMaterialAlsoMigratesClassicBeforeAndroid12() {
        prefs.edit().putString(ThemeManager.PREF_KEY, "classic").commit();
        assertFalse(ThemeManager.isSupported());
        assertTrue(ThemeManager.isMaterialYou(context));
        assertEquals(ThemeManager.MATERIAL_YOU, prefs.getString(ThemeManager.PREF_KEY, null));
        Context themed = ThemeManager.dialogContext(context);
        assertTrue(themed.getTheme().resolveAttribute(com.google.android.material.R.attr.colorSurface, new android.util.TypedValue(), true));
    }

    @Test
    public void settingsSwitchInflatesAsACheckableUnderMaterialYou() {
        Context themed = new ContextThemeWrapper(context, R.style.AppTheme_MaterialYou);
        View view = LayoutInflater.from(themed).inflate(R.layout.preference_widget_material_switch, null);
        assertTrue(view instanceof Checkable);
        assertEquals(android.R.id.checkbox, view.getId());
    }
}
