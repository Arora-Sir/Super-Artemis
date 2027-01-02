package com.limelight.gestures;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.InputDevice;
import android.view.MotionEvent;

import com.limelight.nvstream.jni.MoonBridge;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {com.limelight.shadows.ShadowMoonBridge.class})
public class StreamPinchGestureTest implements StreamPinchGesture.Target {
    private final List<String> events = new ArrayList<>();
    private final StreamPinchGesture gesture = new StreamPinchGesture(12, this);
    private boolean nativeTouch = true;
    private final List<Float> nativeDownX = new ArrayList<>();
    private float wheelFocalX;

    @Override public void claim(MotionEvent event) { events.add("claim"); }
    @Override public void viewport(float oldX, float oldY, float x, float y, float scale) { events.add("local"); }
    @Override public void cancelHostTouch() { events.add("cancel"); }
    @Override public void hostWheelZoom(short delta, boolean controlDown, float x, float y) {
        events.add("wheel:" + delta);
        wheelFocalX = x;
    }
    @Override public boolean hostTouch(byte action, int id, float x, float y, float pressure) {
        if (nativeTouch) {
            events.add(action + ":" + id);
            if (action == MoonBridge.LI_TOUCH_EVENT_DOWN) {
                nativeDownX.add(x);
            }
        }
        return nativeTouch;
    }

    @Test
    public void twoFingerTranslationStaysWithTheTrackpad() {
        fingerDown(100, 160);
        assertFalse(send(MotionEvent.ACTION_MOVE, 160, 220));
        assertFalse(send(MotionEvent.ACTION_MOVE, 155, 255));
        assertTrue(events.isEmpty());
    }

    @Test
    public void twoFingerPinchSendsBalancedContactsWithoutZoomingTheViewport() {
        fingerDown(100, 160);
        assertTrue(send(MotionEvent.ACTION_MOVE, 60, 200));
        assertTrue(send(MotionEvent.ACTION_MOVE, 55, 205));
        assertTrue(send(MotionEvent.ACTION_POINTER_UP, 55, 205));
        assertTrue(send(MotionEvent.ACTION_UP, 55));
        assertEquals(Arrays.asList("claim", packet(MoonBridge.LI_TOUCH_EVENT_DOWN, 0),
                packet(MoonBridge.LI_TOUCH_EVENT_DOWN, 1), packet(MoonBridge.LI_TOUCH_EVENT_MOVE, 0),
                packet(MoonBridge.LI_TOUCH_EVENT_MOVE, 1), packet(MoonBridge.LI_TOUCH_EVENT_MOVE, 0),
                packet(MoonBridge.LI_TOUCH_EVENT_MOVE, 1), packet(MoonBridge.LI_TOUCH_EVENT_UP, 0),
                packet(MoonBridge.LI_TOUCH_EVENT_UP, 1)), events);
        assertEquals(Arrays.asList(100f, 160f), nativeDownX);
    }

    @Test
    public void unsupportedNativeTouchUsesWheelZoomAndNoDanglingContacts() {
        nativeTouch = false;
        fingerDown(100, 160);
        assertTrue(send(MotionEvent.ACTION_MOVE, 60, 200));
        assertTrue(events.get(1).startsWith("wheel:"));
        assertEquals(130f, wheelFocalX, 0f);
        gesture.cancel();
        assertFalse(events.contains("cancel"));
    }

    @Test
    public void threeFingerMovementUsesOnlyLocalViewportAndDrainsRemainingFingers() {
        fingerDown(100, 160);
        assertFalse(send(MotionEvent.ACTION_POINTER_DOWN, 100, 160, 220));
        assertFalse(send(MotionEvent.ACTION_MOVE, 100, 160, 220));
        assertTrue(send(MotionEvent.ACTION_MOVE, 50, 160, 270));
        assertTrue(send(MotionEvent.ACTION_POINTER_UP, 50, 160, 270));
        assertTrue(send(MotionEvent.ACTION_MOVE, 40, 170));
        assertTrue(send(MotionEvent.ACTION_UP, 40));
        assertEquals(Arrays.asList("claim", "local"), events);
    }

    @Test
    public void oneStationaryFingerStillAllowsAnOffCenterPinch() {
        fingerDown(100, 160);
        assertTrue(send(MotionEvent.ACTION_MOVE, 100, 220));
        assertEquals(Arrays.asList(100f, 160f), nativeDownX);
        assertTrue(events.contains(packet(MoonBridge.LI_TOUCH_EVENT_MOVE, 1)));
    }

    @Test
    public void thirdFingerCanTakeOverAnEarlyHostPinch() {
        fingerDown(100, 160);
        assertTrue(send(MotionEvent.ACTION_MOVE, 60, 200));
        assertTrue(sendAt(360, MotionEvent.ACTION_POINTER_DOWN, 60, 200, 280));
        assertEquals("cancel", events.get(events.size() - 1));
        assertTrue(sendAt(390, MotionEvent.ACTION_MOVE, 20, 200, 360));
        assertEquals("local", events.get(events.size() - 1));
    }

    @Test
    public void cancellationReleasesNativeContacts() {
        fingerDown(100, 160);
        assertTrue(send(MotionEvent.ACTION_MOVE, 60, 200));
        assertTrue(send(MotionEvent.ACTION_CANCEL, 60, 200));
        assertEquals("cancel", events.get(events.size() - 1));
        assertFalse(gesture.ownsTouch());
    }

    private void fingerDown(float first, float second) {
        assertFalse(send(MotionEvent.ACTION_DOWN, first));
        assertFalse(send(MotionEvent.ACTION_POINTER_DOWN, first, second));
    }

    private static String packet(byte action, int id) {
        return action + ":" + id;
    }

    private boolean send(int action, float... x) {
        return sendAt(50, action, x);
    }

    private boolean sendAt(long time, int action, float... x) {
        MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[x.length];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[x.length];
        for (int i = 0; i < x.length; i++) {
            properties[i] = new MotionEvent.PointerProperties();
            properties[i].id = i;
            properties[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = x[i];
            coords[i].y = 100;
            coords[i].pressure = 1;
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
            action |= (x.length - 1) << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
        }
        MotionEvent event = MotionEvent.obtain(0, time, action, x.length, properties, coords,
                0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        try {
            return gesture.onTouch(event, true, true);
        } finally {
            event.recycle();
        }
    }
}
