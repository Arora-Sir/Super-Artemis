package com.limelight.menu;

import static org.junit.Assert.assertEquals;

import static org.junit.Assert.assertNull;

import android.graphics.PointF;
import android.graphics.RectF;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {com.limelight.shadows.ShadowMoonBridge.class})
public class FloatingMenuPlacementTest {
    @Test
    public void choosesNearestPositionClearOfIntersectingBars() {
        PointF position = FloatingMenuPlacement.nearestClearPosition(30, 30, 20, 20,
                new RectF(0, 0, 150, 150), Arrays.asList(
                        new RectF(0, 0, 170, 45), new RectF(0, 0, 55, 170)));
        assertEquals(55f, position.x, 0f);
        assertEquals(45f, position.y, 0f);
    }

    @Test
    public void reportsWhenNoClearPositionExists() {
        assertNull(FloatingMenuPlacement.nearestClearPosition(10, 10, 20, 20,
                new RectF(0, 0, 30, 30), Collections.singletonList(new RectF(0, 0, 50, 50))));
    }

    @Test
    public void repairsASavedOverlapAndResetClearsTheStoredIntent() {
        android.content.Context context = RuntimeEnvironment.getApplication();
        android.content.SharedPreferences prefs = context.getSharedPreferences("floating-menu-test", 0);
        prefs.edit().putBoolean(FloatingMenuPlacement.REMEMBER_POSITION, true)
                .putFloat("floating_menu_position_x", 0f).putFloat("floating_menu_position_y", 0f).commit();
        FrameLayout parent = new FrameLayout(context);
        View button = new View(context);
        parent.addView(button, new FrameLayout.LayoutParams(50, 50));
        parent.measure(View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, 300, 200);
        FloatingMenuPlacement placement = new FloatingMenuPlacement(button, prefs, () -> { },
                bounds -> bounds.add(new RectF(0, 0, 150, 50)));
        assertEquals(50f, button.getY(), 0f);
        assertEquals(0f, prefs.getFloat("floating_menu_position_y", -1f), 0f);
        placement.reset();
        assertEquals(-1f, prefs.getFloat("floating_menu_position_y", -1f), 0f);
        assertEquals(50f, button.getY(), 0f);
        placement.close();
    }
    @Test
    public void positionIsRelativeToTheSafeTravelAndClamped() {
        assertEquals(0.5f, FloatingMenuPlacement.fraction(60f, 20f, 100f), 0.001f);
        assertEquals(0f, FloatingMenuPlacement.fraction(-10f, 20f, 100f), 0f);
        assertEquals(1f, FloatingMenuPlacement.fraction(200f, 20f, 100f), 0f);
        assertEquals(0f, FloatingMenuPlacement.fraction(20f, 20f, 20f), 0f);
    }
}
