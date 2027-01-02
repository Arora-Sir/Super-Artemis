package com.limelight.menu;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import com.limelight.customkeys.CustomKey;
import com.limelight.customkeys.KeyStep;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {com.limelight.shadows.ShadowMoonBridge.class})
public class RepeatKeyButtonTest {
    private final AtomicInteger clicks = new AtomicInteger();
    private final AtomicInteger contextActions = new AtomicInteger();
    private RepeatKeyButton button;
    private long downTime;

    @Before
    public void attachButton() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        Activity activity = controller.get();
        button = new RepeatKeyButton(activity, pressed -> { });
        button.setOnClickListener(view -> clicks.incrementAndGet());
        button.setOnLongClickListener(view -> {
            contextActions.incrementAndGet();
            return true;
        });
        activity.setContentView(button);
        controller.windowFocusChanged(true);
        button.layout(0, 0, 80, 80);
    }

    @Test
    public void shortTapClicksOnce() {
        touch(MotionEvent.ACTION_DOWN, 40);
        touch(MotionEvent.ACTION_UP, 40);
        elapseHold();
        assertEquals(1, clicks.get());
    }

    @Test
    public void holdRepeatsWithoutInvokingContextAndReleaseStopsIt() {
        touch(MotionEvent.ACTION_DOWN, 40);
        elapseHold();
        assertTrue(clicks.get() >= 2);
        assertEquals(0, contextActions.get());
        int count = clicks.get();
        touch(MotionEvent.ACTION_UP, 40);
        elapseHold();
        assertEquals(count, clicks.get());
        assertTrue(button.performLongClick());
        assertEquals(1, contextActions.get());
    }

    @Test
    public void cancellationAndLeavingTheButtonPreventClickAndRepeat() {
        touch(MotionEvent.ACTION_DOWN, 40);
        touch(MotionEvent.ACTION_MOVE, 100);
        touch(MotionEvent.ACTION_UP, 40);
        elapseHold();
        touch(MotionEvent.ACTION_DOWN, 40);
        button.setVisibility(View.INVISIBLE);
        elapseHold();
        assertEquals(0, clicks.get());
    }

    @Test
    public void onlyIndividualBackspaceAndDeleteShortcutsRepeat() {
        assertTrue(RepeatKeyButton.supports(key(KeyStep.combo(Collections.singletonList(0x08)))));
        assertTrue(RepeatKeyButton.supports(key(KeyStep.combo(Collections.singletonList(0x2E)))));
        assertFalse(RepeatKeyButton.supports(key(KeyStep.combo(Arrays.asList(0xA2, 0x2E)))));
        assertFalse(RepeatKeyButton.supports(key(KeyStep.combo(Collections.singletonList(0x41)))));
        assertFalse(RepeatKeyButton.supports(key(KeyStep.hold(0x2E))));
    }

    private static CustomKey key(KeyStep step) {
        return CustomKey.withSteps("test", "Test", false, "keyboard", Collections.singletonList(step));
    }

    private void elapseHold() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(
                ViewConfiguration.getLongPressTimeout() + ViewConfiguration.getKeyRepeatDelay() * 2));
    }

    private void touch(int action, int x) {
        if (action == MotionEvent.ACTION_DOWN) {
            downTime = SystemClock.uptimeMillis();
        }
        MotionEvent event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, 40, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            button.onTouchEvent(event);
        } finally {
            event.recycle();
        }
    }
}
