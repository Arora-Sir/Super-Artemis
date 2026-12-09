package com.limelight.theme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.accessibility.AccessibilityNodeInfo;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.TestLogSuppressor;

import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@RunWith(RobolectricTestRunner.class)
public class HsvPickerViewTest {
    @BeforeClass
    public static void suppressLogs() {
        TestLogSuppressor.install();
    }

    private static HsvPickerView picker(float hue) {
        HsvPickerView view = new HsvPickerView(ApplicationProvider.getApplicationContext());
        view.setColor(AccentColors.fromHsv(hue, 1f, 1f));
        return view;
    }

    private static AccessibilityNodeInfo node(HsvPickerView view) {
        AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain();
        view.onInitializeAccessibilityNodeInfo(info);
        return info;
    }

    @Test
    public void screenReaderSeesAHueRange() {
        AccessibilityNodeInfo info = node(picker(120f));

        assertEquals(0f, info.getRangeInfo().getMin(), 0f);
        assertEquals(360f, info.getRangeInfo().getMax(), 0f);
        assertEquals(120f, info.getRangeInfo().getCurrent(), 1f);
        assertTrue(info.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD));
        assertTrue(info.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD));
    }

    @Test
    public void increaseAndDecreaseMoveTheHueAndReportTheColor() {
        HsvPickerView view = picker(120f);
        List<Integer> reported = new ArrayList<>();
        view.setOnColorChanged((color, fromUser) -> reported.add(color));

        assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null));
        assertEquals(130f, AccentColors.toHsv(view.getColor())[0], 1f);
        assertTrue(view.getContentDescription().toString().contains("130"));

        assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null));
        assertEquals(120f, AccentColors.toHsv(view.getColor())[0], 1f);
        assertEquals(2, reported.size());
        assertEquals(view.getColor(), (int) reported.get(1));
    }

    @Test
    public void theHueStopsAtTheEndOfTheBar() {
        HsvPickerView view = picker(0f);

        assertFalse(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null));
        assertFalse(node(view).getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD));
    }
}
