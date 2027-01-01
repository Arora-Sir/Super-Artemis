package com.limelight.binding.input.evdev;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyByte;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.view.KeyEvent;

import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.preferences.PreferenceConfiguration;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ShizukuInputControllerTest {

    private static final ShizukuInputCapture.Dispatcher INLINE = new ShizukuInputCapture.Dispatcher() {
        @Override public void post(Runnable r) { r.run(); }
        @Override public void postDelayed(Runnable r, long delayMs) {}
        @Override public void removeCallbacks(Runnable r) {}
    };

    private static class FakeHost implements ShizukuInputController.Host {
        final NvConnection conn = mock(NvConnection.class);
        final KeyboardTranslator translator = mock(KeyboardTranslator.class);
        final PreferenceConfiguration prefs = new PreferenceConfiguration();
        boolean grabToggled;
        boolean quitCalled;
        boolean cursorToggled;

        @Override public NvConnection getConnection() { return conn; }
        @Override public KeyboardTranslator getKeyboardTranslator() { return translator; }
        @Override public PreferenceConfiguration getPreferences() { return prefs; }
        @Override public void onShizukuToggleGrab() { grabToggled = true; }
        @Override public void onShizukuQuitStream() { quitCalled = true; }
        @Override public void onShizukuToggleCursor() { cursorToggled = true; }
    }

    @Test
    public void computeMaskCoversAllIndependentSwitchCombinations() {
        PreferenceConfiguration prefs = new PreferenceConfiguration();
        assertEquals(0, ShizukuInputController.computeMask(prefs));

        prefs.enableShizukuKeyGrab = true;
        assertEquals(ShizukuInputCapture.MASK_KEYBOARD, ShizukuInputController.computeMask(prefs));

        prefs.enableShizukuKeyGrab = false;
        prefs.enableShizukuMouseGrab = true;
        assertEquals(ShizukuInputCapture.MASK_MOUSE, ShizukuInputController.computeMask(prefs));

        prefs.enableShizukuKeyGrab = true;
        assertEquals(ShizukuInputCapture.MASK_ALL, ShizukuInputController.computeMask(prefs));
    }

    @Test
    public void rightAltAsMetaSendsWinKeyWithoutAltModifier() {
        FakeHost host = new FakeHost();
        host.prefs.enableShizukuKeyGrab = true;
        host.prefs.rightAltAsMeta = true;
        when(host.translator.translate(eq(KeyEvent.KEYCODE_A), eq(0), eq(-1))).thenReturn((short) 0x8041);

        ShizukuInputCapture capture = new ShizukuInputCapture(
                "/fake/libsa_inputgrab.so",
                mock(ShizukuInputCapture.Listener.class),
                INLINE,
                (exe, cb) -> { throw new RuntimeException("no spawn"); });
        ShizukuInputController controller = new ShizukuInputController(host, capture);

        controller.onKeyEvent(KeyEvent.KEYCODE_ALT_RIGHT, true,
                (byte) (KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_META));
        verify(host.conn).sendKeyboardInput((short) KeyboardTranslator.VK_LWIN,
                KeyboardPacket.KEY_DOWN, KeyboardPacket.MODIFIER_META, (byte) 0);

        controller.onKeyEvent(KeyEvent.KEYCODE_A, true, KeyboardPacket.MODIFIER_META);
        verify(host.conn).sendKeyboardInput((short) 0x8041,
                KeyboardPacket.KEY_DOWN, KeyboardPacket.MODIFIER_META, (byte) 0);
    }

    @Test
    public void touchStopAndLifecycleGatingHandleFocusPipDisconnectAndResume() {
        FakeHost host = new FakeHost();
        host.prefs.enableShizukuMouseGrab = true;
        ShizukuInputCapture capture = mock(ShizukuInputCapture.class);
        ShizukuInputController controller = new ShizukuInputController(host, capture);

        // Focus lost / PiP / disconnected / finishing must all disable capture.
        controller.updateCapture(true, true, false, false, false);
        verify(capture).setCapture(false, ShizukuInputCapture.MASK_MOUSE);

        controller.updateCapture(true, true, true, true, false);
        controller.updateCapture(false, true, true, false, false);
        controller.updateCapture(true, true, true, false, true);

        // Active stream + focus + not PiP engages mouse-only capture.
        controller.updateCapture(true, true, true, false, false);
        verify(capture).setCapture(true, ShizukuInputCapture.MASK_MOUSE);

        // Manual stop from touch menu stops capture until cleared.
        controller.stopFromTouch();
        verify(capture).stop();

        controller.updateCapture(true, true, true, false, false);
        controller.clearTouchStop();
        controller.updateCapture(true, true, true, false, false);
    }

    @Test
    public void mouseGrabCallbackDoesNotInterfereWithSecondaryPointersOrAccessibility() {
        FakeHost host = new FakeHost();
        host.prefs.enableShizukuMouseGrab = true;
        ShizukuInputCapture capture = mock(ShizukuInputCapture.class);
        ShizukuInputController controller = new ShizukuInputController(host, capture);

        // Grabbing a mouse reports count changes without sending spurious input or disabling capture.
        controller.onGrabCountChanged(0, 1);
        controller.onMouseButton(MouseButtonPacket.BUTTON_X1, true);
        controller.onMouseScroll(1, -1);
        verify(host.conn).sendMouseButtonDown(MouseButtonPacket.BUTTON_X1);
        verify(host.conn).sendMouseScroll((byte) 1);
        verify(host.conn).sendMouseHScroll((byte) -1);
        verify(host.conn, never()).sendKeyboardInput(anyShort(), anyByte(), anyByte(), anyByte());

        controller.onToggleCursor();
        controller.onToggleGrab();
        controller.onQuitStream();
        assertTrue(host.cursorToggled);
        assertTrue(host.grabToggled);
        assertTrue(host.quitCalled);
        assertFalse(controller.isMouseGrabbed());
    }
}
