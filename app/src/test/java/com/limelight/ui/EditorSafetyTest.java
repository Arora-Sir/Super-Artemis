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
import com.limelight.gestures.GestureBindingStore;
import com.limelight.gestures.GestureEditor;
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

    @Test
    public void gestureEditorUndoesThreeChangesIncludingResetInOrder() {
        GestureBindingStore.Slot slot = new GestureBindingStore.Slot(4, GestureBindingStore.Kind.SWIPE_LEFT);
        String saved = "combo:1B";
        prefs.edit().putString(slot.prefKey(), saved).commit();
        GestureEditor.show(activity, prefs);
        AlertDialog editor = latest();
        View preset = gestureView(editor, activity.getString(R.string.gesture_windows_preset));
        View reset = gestureView(editor, activity.getString(R.string.game_menu_editor_reset));
        View row = gestureView(editor, activity.getString(R.string.gesture_swipe_left, 4));
        android.widget.TextView action = row.findViewById(R.id.gesture_row_action);
        String original = action.getText().toString();

        preset.performClick();
        String presetBinding = action.getText().toString();
        reset.performClick();
        String defaultBinding = action.getText().toString();
        preset.performClick();
        assertEquals(presetBinding, action.getText().toString());
        org.junit.Assert.assertNotEquals(original, presetBinding);
        org.junit.Assert.assertNotEquals(defaultBinding, presetBinding);
        org.junit.Assert.assertNotEquals(original, defaultBinding);

        for (int actionButton : new int[] {AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            org.junit.Assert.assertNull(editor.getButton(actionButton).getBackgroundTintList());
        }
        View undo = editor.getButton(AlertDialog.BUTTON_NEUTRAL);
        for (String previous : new String[] {defaultBinding, presetBinding, original}) {
            assertTrue(undo.isEnabled());
            undo.performClick();
            assertEquals(previous, action.getText().toString());
        }
        assertFalse(undo.isEnabled());
        assertEquals(saved, GestureBindingStore.get(prefs, slot));
    }

    @Test
    public void gestureHeadingRemainsVisibleInPortraitAndOnTablets() {
        for (String viewport : new String[] {"sw390dp-w390dp-h780dp-port", "sw700dp-w960dp-h460dp-land"}) {
            org.robolectric.RuntimeEnvironment.setQualifiers(viewport);
            GestureEditor.show(activity, prefs);
            AlertDialog editor = latest();
            assertTrue(editor.findViewById(R.id.sa_dialog_compact_title).isShown());
            assertTrue(editor.findViewById(R.id.sa_dialog_compact_icon).isShown());
            editor.dismiss();
        }
    }

    @Test
    public void shortLandscapeShowsGestureRowsAndCancelProtectsDrafts() {
        org.robolectric.RuntimeEnvironment.setQualifiers("sw350dp-w832dp-h350dp-land-xxhdpi");
        GestureEditor.show(activity, prefs);
        AlertDialog editor = latest();
        View decor = editor.getWindow().getDecorView();
        android.util.DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        decor.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.AT_MOST));
        decor.layout(0, 0, decor.getMeasuredWidth(), decor.getMeasuredHeight());
        View rows = editor.findViewById(R.id.gesture_editor_scroll);
        View heading = (View) editor.findViewById(R.id.sa_dialog_compact_title).getParent();
        assertEquals(View.GONE, heading.getVisibility());
        assertEquals(activity.getString(R.string.title_gestures),
                androidx.core.view.ViewCompat.getAccessibilityPaneTitle(rows));
        org.junit.Assert.assertNull(editor.findViewById(R.id.dialog_return_action));
        View cancel = editor.getButton(AlertDialog.BUTTON_NEGATIVE);
        assertTrue(rows.getHeight() >= Dialogs.dp(activity, 104));
        assertTrue(cancel.getWidth() >= Dialogs.dp(activity, 48));
        View reset = gestureView(editor, activity.getString(R.string.game_menu_editor_reset));
        View undo = editor.getButton(AlertDialog.BUTTON_NEUTRAL);
        org.junit.Assert.assertSame(undo.getParent(), reset.getParent());
        View save = editor.getButton(AlertDialog.BUTTON_POSITIVE);
        View footer = (View) reset.getParent();
        int gutter = (int) Dialogs.dp(activity, 8);
        assertTrue(undo.getLeft() - reset.getRight() >= gutter);
        assertTrue(save.getLeft() - cancel.getRight() >= gutter);
        assertTrue(footer.getPaddingTop() >= gutter);
        assertTrue(footer.getPaddingBottom() >= gutter);
        int undoCenter = undo.getTop() + undo.getHeight() / 2;
        int resetCenter = reset.getTop() + reset.getHeight() / 2;
        assertTrue(Math.abs(undoCenter - resetCenter) <= Dialogs.dp(activity, 2));

        gestureView(editor, activity.getString(R.string.gesture_windows_preset)).performClick();
        cancel.performClick();
        AlertDialog prompt = latest();
        assertNotSame(editor, prompt);
        assertTrue(editor.isShowing());
        prompt.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(editor.isShowing());
        assertTrue(editor.getButton(AlertDialog.BUTTON_NEUTRAL).isEnabled());
        cancel.performClick();
        confirmDiscard(editor);
    }

    private static View gestureView(AlertDialog editor, String text) {
        ArrayList<View> matches = new ArrayList<>();
        editor.getWindow().getDecorView().findViewsWithText(matches, text, View.FIND_VIEWS_WITH_TEXT);
        View view = matches.get(0);
        while (!view.hasOnClickListeners()) {
            view = (View) view.getParent();
        }
        return view;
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
