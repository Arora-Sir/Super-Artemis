package com.limelight.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.limelight.R;
import com.limelight.actions.StreamActionRegistry;
import com.limelight.customkeys.CustomKeyEditor;
import com.limelight.menu.GameMenuEditor;
import com.limelight.menu.GameMenuLayout;
import com.limelight.menu.QuickBarEditor;
import com.limelight.menu.QuickBarLook;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class})
public class EditorSafetyTest {
    private AppCompatActivity activity;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        activity = Robolectric.buildActivity(AppCompatActivity.class).setup().get();
        activity.setTheme(R.style.AppTheme_MaterialYou);
        prefs = PreferenceManager.getDefaultSharedPreferences(activity);
        prefs.edit().clear().commit();
    }

    @Test
    public void resettingTheMenuStaysInDraftAndUndoKeepsTheSavedOrder() {
        String mouseBack = StreamActionRegistry.ID_MOUSE_BACK;
        GameMenuLayout.setQuickItems(prefs, Collections.singletonList(mouseBack));
        GameMenuEditor.show(activity, prefs, null);
        AlertDialog dialog = latest();
        ArrayList<View> reset = new ArrayList<>();
        dialog.getWindow().getDecorView().findViewsWithText(reset, activity.getString(R.string.game_menu_editor_reset),
                View.FIND_VIEWS_WITH_TEXT | View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        reset.get(0).performClick();
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertEquals(Collections.singletonList(mouseBack), GameMenuLayout.getQuickItems(prefs));
        assertTrue(dialog.isShowing());
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        assertEquals(Collections.singletonList(mouseBack), GameMenuLayout.getQuickItems(prefs));
    }

    @Test
    public void theBarStyleCanBeUndoneAndDirtyCancelAsksBeforeClosing() {
        QuickBarEditor.show(activity, prefs, null);
        AlertDialog dialog = latest();
        dialog.findViewById(R.id.quick_bar_style_round).performClick();
        assertEquals(QuickBarLook.STYLE_RAIL, QuickBarLook.read(activity));
        assertTrue(dialog.getButton(AlertDialog.BUTTON_NEUTRAL) != null);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        assertTrue(dialog.findViewById(R.id.quick_bar_style_rail).isSelected());
        dialog.findViewById(R.id.quick_bar_style_round).performClick();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        confirmDiscard(dialog);
        assertEquals(QuickBarLook.STYLE_RAIL, QuickBarLook.read(activity));
    }

    @Test
    public void customKeyBackAndOutsideTapsGuardTheDraft() {
        CustomKeyEditor.show(activity, null, key -> { throw new AssertionError("Canceled key saved"); });
        AlertDialog dialog = latest();
        EditText name = dialog.findViewById(R.id.custom_key_name);
        name.setText("Draft key");
        dialog.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK));
        dialog.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK));

        AlertDialog first = latest();
        assertNotSame(dialog, first);
        assertTrue(dialog.isShowing());
        first.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("Draft key", name.getText().toString());

        MotionEvent outside = MotionEvent.obtain(0, 0, MotionEvent.ACTION_OUTSIDE, -40, -40, 0);
        dialog.getWindow().getCallback().dispatchTouchEvent(outside);
        outside.recycle();
        confirmDiscard(dialog);
    }

    private static void confirmDiscard(AlertDialog editor) {
        AlertDialog prompt = latest();
        assertNotSame(editor, prompt);
        assertTrue(editor.isShowing());
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertFalse(editor.isShowing());
    }

    private static AlertDialog latest() {
        ShadowLooper.idleMainLooper();
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }
}
