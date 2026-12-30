package com.limelight.gestures;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.actions.StreamActionRegistry;
import com.limelight.customkeys.BuiltInKeys;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class})
public class GesturesTest {
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().clear().commit();
    }

    @Test
    public void rawPresetBindingUsesTheMatchingKeysPickerLabel() {
        Context context = ApplicationProvider.getApplicationContext();
        GestureBindingStore.applyWindowsPreset(prefs);
        GestureBindingStore.Slot slot = new GestureBindingStore.Slot(4, GestureBindingStore.Kind.SWIPE_LEFT);
        String saved = GestureBindingStore.get(prefs, slot);
        com.limelight.customkeys.CustomKey key = new com.limelight.customkeys.CustomKey(
                "desktop_right", "Next desktop", false, "keyboard", Arrays.asList(0xA2, 0x5B, 0x27));
        List<GestureEditor.Option> choices = GestureEditor.options(context, Collections.singletonList(key));

        GestureEditor.Option selected = GestureEditor.optionFor(choices, saved, context);

        assertEquals(GestureBindingStore.customKeyBinding(key.id), selected.binding);
        assertEquals(com.limelight.customkeys.KeyLabels.pickerLabel(context, key), selected.label);
        assertEquals(saved, GestureBindingStore.get(prefs, slot));
    }

    @Test
    public void presetAndUndoAreDraftChangesUntilSave() {
        androidx.appcompat.app.AppCompatActivity activity = org.robolectric.Robolectric
                .buildActivity(androidx.appcompat.app.AppCompatActivity.class).setup().get();
        activity.setTheme(com.limelight.R.style.AppTheme_MaterialYou);
        GestureBindingStore.Slot slot = new GestureBindingStore.Slot(4, GestureBindingStore.Kind.SWIPE_LEFT);
        GestureEditor.show(activity, prefs);
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        android.app.AlertDialog editor = (android.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        ArrayList<android.view.View> presetViews = new ArrayList<>();
        editor.getWindow().getDecorView().findViewsWithText(presetViews,
                activity.getString(com.limelight.R.string.gesture_windows_preset),
                android.view.View.FIND_VIEWS_WITH_TEXT);
        android.view.View preset = presetViews.get(0);
        while (!preset.hasOnClickListeners()) {
            preset = (android.view.View) preset.getParent();
        }

        preset.performClick();
        assertEquals(GestureBindingStore.NONE, GestureBindingStore.get(prefs, slot));
        assertTrue(editor.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).isEnabled());
        editor.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick();
        assertFalse(editor.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).isEnabled());
        preset.performClick();
        editor.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        org.robolectric.shadows.ShadowLooper.idleMainLooper();

        assertEquals(GestureBindingStore.combo(0xA2, 0x5B, 0x27), GestureBindingStore.get(prefs, slot));
    }

    @Test
    public void movingWindowsBetweenMonitorsHasBothDirections() {
        Context context = ApplicationProvider.getApplicationContext();
        BuiltInKeys.Def left = BuiltInKeys.find(BuiltInKeys.PREFIX + "win_shift_left");
        BuiltInKeys.Def right = BuiltInKeys.find(BuiltInKeys.PREFIX + "win_shift_right");
        assertEquals(Arrays.asList(0x5B, 0xA0, 0x25), left.keys);
        org.junit.Assert.assertNotNull(right);
        assertEquals(Arrays.asList(0x5B, 0xA0, 0x27), right.keys);
        assertTrue(context.getString(left.nameRes).contains("monitor"));
        assertTrue(context.getString(right.nameRes).contains("monitor"));
    }

    @Test
    public void aNamedShortcutDoesNotRepeatItsKeysInThePicker() {
        Context context = ApplicationProvider.getApplicationContext();
        com.limelight.customkeys.CustomKey key = new com.limelight.customkeys.CustomKey(
                "custom-task-view", "Win + Tab (Recent Apps)", false, "keyboard", Arrays.asList(0x5B, 0x09));
        String label = com.limelight.customkeys.KeyLabels.pickerLabel(context, key);
        assertEquals(context.getString(com.limelight.R.string.quick_bar_custom_key, key.name), label);
    }

    private static GestureBindingStore.Slot tap(int fingers) {
        return new GestureBindingStore.Slot(fingers, false);
    }

    private static GestureBindingStore.Slot doubleTap(int fingers) {
        return new GestureBindingStore.Slot(fingers, true);
    }

    @Test
    public void defaultsMatchTheGesturesArtemisAlwaysHad() {
        assertEquals(StreamActionRegistry.ID_TOGGLE_KEYBOARD, GestureBindingStore.get(prefs, tap(3)));
        assertEquals(StreamActionRegistry.ID_TOGGLE_FULL_KEYBOARD, GestureBindingStore.get(prefs, tap(4)));
        assertEquals(GestureBindingStore.QUICK_MENU, GestureBindingStore.get(prefs, tap(5)));
        for (int fingers : GestureBindingStore.DOUBLE_TAP_FINGER_COUNTS) {
            assertEquals(GestureBindingStore.NONE, GestureBindingStore.get(prefs, doubleTap(fingers)));
        }
    }

    @Test
    public void oneAndTwoFingerGesturesStartAsNothingSoTheMouseKeepsWorking() {
        assertEquals(GestureBindingStore.NONE, GestureBindingStore.get(prefs, tap(2)));
        assertEquals(GestureBindingStore.NONE, GestureBindingStore.get(prefs, tap(1)));
        assertEquals(GestureBindingStore.NONE, GestureBindingStore.get(prefs, doubleTap(1)));
        assertFalse(GestureBindingStore.hasSwipe(prefs, 2));
    }

    @Test
    public void theQuickBarToggleCanBeBoundToAGesture() {
        GestureBindingStore.set(prefs, doubleTap(1), StreamActionRegistry.ID_TOGGLE_QUICK_BAR);
        assertEquals(StreamActionRegistry.ID_TOGGLE_QUICK_BAR, GestureBindingStore.get(prefs, doubleTap(1)));
    }

    @Test
    public void oldFiveFingerSwitchOffMigratesToNothing() {
        prefs.edit().putBoolean(GestureBindingStore.LEGACY_FIVE_FINGER_MENU, false).commit();
        assertEquals(GestureBindingStore.NONE, GestureBindingStore.get(prefs, tap(5)));
    }

    @Test
    public void bindingsRoundTripAndSessionActionsAreRefused() {
        GestureBindingStore.set(prefs, doubleTap(3), GestureBindingStore.MIDDLE_CLICK);
        GestureBindingStore.set(prefs, tap(4), "key:k1");
        GestureBindingStore.set(prefs, tap(5), StreamActionRegistry.ID_QUIT);
        assertEquals(GestureBindingStore.MIDDLE_CLICK, GestureBindingStore.get(prefs, doubleTap(3)));
        assertEquals("k1", GestureBindingStore.customKeyId(GestureBindingStore.get(prefs, tap(4))));
        assertEquals(GestureBindingStore.NONE, GestureBindingStore.get(prefs, tap(5)));

        GestureBindingStore.reset(prefs);
        assertEquals(StreamActionRegistry.ID_TOGGLE_FULL_KEYBOARD, GestureBindingStore.get(prefs, tap(4)));
    }

    @Test
    public void slotKeysAreUnique() {
        Set<String> keys = new HashSet<>();
        for (GestureBindingStore.Slot slot : GestureBindingStore.SLOTS) {
            assertTrue(keys.add(slot.prefKey()));
        }
        // Taps with 2 to 5 fingers, double taps and holds with 1 to 5 fingers, and swipes in four directions with 2 to 4 fingers
        assertEquals(26, keys.size());
        assertEquals("gesture_hold_4", new GestureBindingStore.Slot(4, GestureBindingStore.Kind.HOLD).prefKey());
        assertEquals("gesture_tap_3", tap(3).prefKey());
        assertEquals("gesture_double_5", doubleTap(5).prefKey());
    }

    @Test
    public void swipesStartAsNothingSoTheirFingerCountsStayWithThePc() {
        for (GestureBindingStore.Slot slot : GestureBindingStore.SLOTS) {
            if (slot.kind.isSwipe()) {
                assertEquals(GestureBindingStore.NONE, GestureBindingStore.get(prefs, slot));
            }
        }
        assertFalse(GestureBindingStore.hasSwipe(prefs, 3));
        GestureBindingStore.set(prefs, new GestureBindingStore.Slot(3, GestureBindingStore.Kind.SWIPE_UP), GestureBindingStore.QUICK_MENU);
        assertTrue(GestureBindingStore.hasSwipe(prefs, 3));
        assertFalse(GestureBindingStore.hasSwipe(prefs, 4));
    }

    @Test
    public void windowsPresetBindsKeyCombosThatParseBack() {
        GestureBindingStore.applyWindowsPreset(prefs);
        String up = GestureBindingStore.get(prefs, new GestureBindingStore.Slot(3, GestureBindingStore.Kind.SWIPE_UP));
        assertEquals(Arrays.asList(0x5B, 0x09), GestureBindingStore.comboKeys(up));
        // As on a Windows touchpad, a swipe to the left shows the desktop on the right
        String left = GestureBindingStore.get(prefs, new GestureBindingStore.Slot(4, GestureBindingStore.Kind.SWIPE_LEFT));
        assertEquals(Arrays.asList(0xA2, 0x5B, 0x27), GestureBindingStore.comboKeys(left));
        String right = GestureBindingStore.get(prefs, new GestureBindingStore.Slot(4, GestureBindingStore.Kind.SWIPE_RIGHT));
        assertEquals(Arrays.asList(0xA2, 0x5B, 0x25), GestureBindingStore.comboKeys(right));
        assertTrue(GestureBindingStore.hasSwipe(prefs, 4));
        // Taps keep their own bindings
        assertEquals(StreamActionRegistry.ID_TOGGLE_KEYBOARD, GestureBindingStore.get(prefs, tap(3)));
    }

    @Test
    public void everyPresetShortcutIsAlsoABuiltInKeyThatCanBePicked() {
        GestureBindingStore.applyWindowsPreset(prefs);
        for (GestureBindingStore.Slot slot : GestureBindingStore.SLOTS) {
            List<Integer> combo = slot.kind.isSwipe() ? GestureBindingStore.comboKeys(GestureBindingStore.get(prefs, slot)) : null;
            if (combo == null) {
                continue;
            }
            boolean builtIn = false;
            for (BuiltInKeys.Def def : BuiltInKeys.ALL) {
                builtIn |= def.keys.equals(combo);
            }
            assertTrue("no built-in key sends " + combo, builtIn);
        }
    }

    @Test
    public void holdsStartAsNothingAndTheirDurationStaysOnTheOfferedChoices() {
        for (int fingers : GestureBindingStore.HOLD_FINGER_COUNTS) {
            assertEquals(GestureBindingStore.NONE, GestureBindingStore.get(prefs, new GestureBindingStore.Slot(fingers, GestureBindingStore.Kind.HOLD)));
        }
        assertFalse(GestureBindingStore.Kind.HOLD.isSwipe());
        assertEquals(500, GestureBindingStore.holdDurationMs(prefs));
        GestureBindingStore.setHoldDurationMs(prefs, 2000);
        assertEquals(2000, GestureBindingStore.holdDurationMs(prefs));
        GestureBindingStore.setHoldDurationMs(prefs, 1234);
        assertEquals(500, GestureBindingStore.holdDurationMs(prefs));
        GestureBindingStore.setHoldDurationMs(prefs, 1000);
        GestureBindingStore.reset(prefs);
        assertEquals(500, GestureBindingStore.holdDurationMs(prefs));
    }

    @Test
    public void malformedCombosAreRefused() {
        GestureBindingStore.Slot slot = new GestureBindingStore.Slot(3, GestureBindingStore.Kind.SWIPE_DOWN);
        for (String bad : Arrays.asList("combo:", "combo:ZZ", "combo:00", "combo:1FF", "combo:01+02+03+04+05+06+07+08+09")) {
            GestureBindingStore.set(prefs, slot, bad);
            assertEquals(bad, GestureBindingStore.NONE, GestureBindingStore.get(prefs, slot));
        }
    }

    // Records gestures and lets the test fire scheduled callbacks by hand
    private static final class Harness implements MultiFingerTapDetector.Scheduler, MultiFingerTapDetector.Listener {
        final List<String> fired = new ArrayList<>();
        final List<Runnable> scheduled = new ArrayList<>();

        @Override
        public void schedule(Runnable runnable, long delayMs) {
            assertEquals(MultiFingerTapDetector.DOUBLE_TAP_WINDOW_MS, delayMs);
            scheduled.add(runnable);
        }

        @Override
        public void cancel(Runnable runnable) {
            scheduled.remove(runnable);
        }

        @Override
        public void onGesture(int fingers, boolean doubleTap) {
            fired.add(fingers + (doubleTap ? "x2" : "x1"));
        }

        void elapse() {
            for (Runnable runnable : new ArrayList<>(scheduled)) {
                scheduled.remove(runnable);
                runnable.run();
            }
        }
    }

    @Test
    public void singleTapFiresAtOnceWhenNoDoubleTapIsBound() {
        Harness harness = new Harness();
        MultiFingerTapDetector detector = new MultiFingerTapDetector(harness, harness, fingers -> false);
        detector.onTap(3, 1000);
        assertEquals(Collections.singletonList("3x1"), harness.fired);
        assertTrue(harness.scheduled.isEmpty());
    }

    @Test
    public void secondTapInsideTheWindowIsADoubleTap() {
        Harness harness = new Harness();
        MultiFingerTapDetector detector = new MultiFingerTapDetector(harness, harness, fingers -> fingers == 3);
        detector.onTap(3, 1000);
        assertTrue(harness.fired.isEmpty());
        detector.onTap(3, 1250);
        assertEquals(Collections.singletonList("3x2"), harness.fired);
        harness.elapse();
        assertEquals(Collections.singletonList("3x2"), harness.fired);
    }

    @Test
    public void singleTapFiresAfterTheWindowWhenNoSecondTapComes() {
        Harness harness = new Harness();
        MultiFingerTapDetector detector = new MultiFingerTapDetector(harness, harness, fingers -> fingers == 3);
        detector.onTap(3, 1000);
        harness.elapse();
        assertEquals(Collections.singletonList("3x1"), harness.fired);
    }

    @Test
    public void lateSecondTapCountsAsTwoSingleTaps() {
        Harness harness = new Harness();
        MultiFingerTapDetector detector = new MultiFingerTapDetector(harness, harness, fingers -> fingers == 3);
        detector.onTap(3, 1000);
        detector.onTap(3, 1000 + MultiFingerTapDetector.DOUBLE_TAP_WINDOW_MS + 1);
        harness.elapse();
        assertEquals(Arrays.asList("3x1", "3x1"), harness.fired);
    }

    @Test
    public void tapWithOtherFingerCountFlushesThePendingSingleTap() {
        Harness harness = new Harness();
        MultiFingerTapDetector detector = new MultiFingerTapDetector(harness, harness, fingers -> fingers == 3);
        detector.onTap(3, 1000);
        detector.onTap(4, 1100);
        assertEquals(Arrays.asList("3x1", "4x1"), harness.fired);
    }
}
