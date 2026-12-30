package com.limelight.ui;

import static org.junit.Assert.assertNotNull;

import android.content.Context;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.widget.FrameLayout;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.R;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

// Every layout of the round 2 design inflates in standard and AMOLED Material, which proves each color role and style it uses resolves in each theme
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class})
public class StyleLayoutsTest {
    private static final int[] LAYOUTS = {
            R.layout.sa_dialog_header, R.layout.row_profile, R.layout.activity_profiles, R.layout.dialog_support, R.layout.sa_link_row, R.layout.credit_card, R.layout.sa_chip,
            R.layout.settings_section_item, R.layout.activity_stream_settings, R.layout.dialog_quick_bar_editor,
            R.layout.custom_key_row, R.layout.special_keys_header, R.layout.dialog_icon_picker, R.layout.custom_key_icon_item,
            R.layout.gesture_row, R.layout.sa_choice_row, R.layout.dialog_app_style,
            R.layout.dialog_game_menu_editor, R.layout.game_menu_editor_item, R.layout.dialog_custom_key_editor,
    };

    private static void inflateAll(Context context) {
        FrameLayout parent = new FrameLayout(context);
        for (int layout : LAYOUTS) {
            assertNotNull(LayoutInflater.from(context).inflate(layout, parent, false));
        }
    }

    @Test
    public void amoledMaterialStyle() {
        Context base = ApplicationProvider.getApplicationContext();
        inflateAll(new ContextThemeWrapper(new ContextThemeWrapper(base, R.style.AppTheme_MaterialYou), R.style.ThemeOverlay_SuperArtemis_Amoled));
    }

    @Test
    public void amoledMaterialDialogTheme() {
        Context base = ApplicationProvider.getApplicationContext();
        Context amoled = new ContextThemeWrapper(new ContextThemeWrapper(base, R.style.AppTheme_MaterialYou), R.style.ThemeOverlay_SuperArtemis_Amoled);
        inflateAll(new ContextThemeWrapper(amoled, R.style.Theme_SuperArtemis_Dialog_MaterialYou));
    }

    @Test
    public void materialYouStyle() {
        Context base = ApplicationProvider.getApplicationContext();
        Context materialYou = new ContextThemeWrapper(base, R.style.AppTheme_MaterialYou);
        inflateAll(materialYou);
        inflateAll(new ContextThemeWrapper(materialYou, R.style.Theme_SuperArtemis_Dialog_MaterialYou));
    }
}
