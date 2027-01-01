// SPDX-License-Identifier: GPL-3.0-or-later

package com.limelight.binding.input.evdev;

import android.content.Context;
import android.view.KeyEvent;

import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.preferences.PreferenceConfiguration;

/**
 * Coordinates {@link ShizukuInputCapture} translation, modifier mapping, and stream actions so
 * {@code Game.java} only handles lifecycle wiring.
 *
 * <p>Multi-device coexistence: we intentionally do NOT disable Android's InputCaptureProvider
 * when Shizuku grabs a mouse node, because other pointer devices (e.g. a second mouse or an
 * EV_ABS touchpad such as Samsung sec_touchpad) still rely on Android's capture path. Events
 * from any grabbed node are suppressed by kernel EVIOCGRAB and never double-deliver.
 */
public class ShizukuInputController implements ShizukuInputCapture.Listener {

    public interface Host {
        NvConnection getConnection();
        KeyboardTranslator getKeyboardTranslator();
        PreferenceConfiguration getPreferences();
        void onShizukuToggleGrab();
        void onShizukuQuitStream();
        void onShizukuToggleCursor();
    }

    private final Host host;
    private final ShizukuInputCapture capture;
    private boolean touchStopped;

    public ShizukuInputController(Context context, Host host) {
        this.host = host;
        this.capture = new ShizukuInputCapture(context, this);
        PreferenceConfiguration prefs = host.getPreferences();
        if (prefs != null) {
            this.capture.setRightAltAsMeta(prefs.rightAltAsMeta);
        }
    }

    /** Package-private constructor for deterministic JVM unit tests. */
    ShizukuInputController(Host host, ShizukuInputCapture capture) {
        this.host = host;
        this.capture = capture;
        PreferenceConfiguration prefs = host.getPreferences();
        if (prefs != null) {
            this.capture.setRightAltAsMeta(prefs.rightAltAsMeta);
        }
    }

    public static int computeMask(PreferenceConfiguration prefs) {
        if (prefs == null) {
            return 0;
        }
        return (prefs.enableShizukuKeyGrab ? ShizukuInputCapture.MASK_KEYBOARD : 0)
                | (prefs.enableShizukuMouseGrab ? ShizukuInputCapture.MASK_MOUSE : 0);
    }

    public void updateCapture(boolean connected, boolean grabbedInput, boolean hasFocus,
                              boolean inPip, boolean finishingOrDestroyed) {
        PreferenceConfiguration prefs = host.getPreferences();
        if (prefs != null) {
            capture.setRightAltAsMeta(prefs.rightAltAsMeta);
        }
        int mask = computeMask(prefs);
        boolean shouldCapture = !touchStopped && connected && grabbedInput && hasFocus
                && !inPip && !finishingOrDestroyed && mask != 0;
        capture.setCapture(shouldCapture, mask);
    }

    /** Allows the user to stop capture from the touch Quick Menu in mouse-only grab mode. */
    public void stopFromTouch() {
        touchStopped = true;
        capture.stop();
    }

    /** Re-enables automatic capture after a manual touch stop (e.g. next stream grab toggle). */
    public void clearTouchStop() {
        touchStopped = false;
    }

    public boolean isActive() {
        return capture.isCapturing() || capture.isKeyboardGrabbed() || capture.isMouseGrabbed();
    }

    public boolean isMouseGrabbed() {
        return capture.isMouseGrabbed();
    }

    public void pauseCapture() {
        capture.setCapture(false, 0);
    }

    public void destroy() {
        capture.destroy();
    }

    @Override
    public void onKeyEvent(int androidKeyCode, boolean down, byte modifierState) {
        NvConnection conn = host.getConnection();
        KeyboardTranslator translator = host.getKeyboardTranslator();
        PreferenceConfiguration prefs = host.getPreferences();
        if (conn == null || translator == null) {
            return;
        }
        boolean rightAltAsMeta = prefs != null && prefs.rightAltAsMeta;
        if (rightAltAsMeta && androidKeyCode == KeyEvent.KEYCODE_ALT_RIGHT) {
            // Right Alt acts solely as Left Win / Meta; never include MODIFIER_ALT.
            byte effectiveMod = (byte) (modifierState & ~KeyboardPacket.MODIFIER_ALT);
            if (down) {
                effectiveMod |= KeyboardPacket.MODIFIER_META;
            }
            conn.sendKeyboardInput((short) KeyboardTranslator.VK_LWIN,
                    down ? KeyboardPacket.KEY_DOWN : KeyboardPacket.KEY_UP,
                    effectiveMod, (byte) 0);
            return;
        }
        short translated = translator.translate(androidKeyCode, 0, -1);
        if (translated == 0) {
            return;
        }
        byte effectiveMod = modifierState;
        if (androidKeyCode == KeyEvent.KEYCODE_PLUS) {
            effectiveMod = (byte) (effectiveMod | KeyboardPacket.MODIFIER_SHIFT);
        }
        conn.sendKeyboardInput(translated,
                down ? KeyboardPacket.KEY_DOWN : KeyboardPacket.KEY_UP,
                effectiveMod, (byte) 0);
    }

    @Override
    public void onMouseMove(int deltaX, int deltaY) {
        NvConnection conn = host.getConnection();
        if (conn != null) {
            conn.sendMouseMove((short) deltaX, (short) deltaY);
        }
    }

    @Override
    public void onMouseButton(byte buttonIndex, boolean down) {
        NvConnection conn = host.getConnection();
        if (conn == null) {
            return;
        }
        if (down) {
            conn.sendMouseButtonDown(buttonIndex);
        } else {
            conn.sendMouseButtonUp(buttonIndex);
        }
    }

    @Override
    public void onMouseScroll(int vScroll, int hScroll) {
        NvConnection conn = host.getConnection();
        if (conn == null) {
            return;
        }
        if (vScroll != 0) {
            conn.sendMouseScroll((byte) vScroll);
        }
        if (hScroll != 0) {
            conn.sendMouseHScroll((byte) hScroll);
        }
    }

    @Override
    public void onGrabCountChanged(int kbdCount, int mouseCount) {
        // Intentionally leave Android InputCaptureProvider active so secondary mice and
        // EV_ABS touchpads continue working alongside the Shizuku-grabbed node(s).
    }

    @Override
    public void onToggleGrab() {
        host.onShizukuToggleGrab();
    }

    @Override
    public void onQuitStream() {
        host.onShizukuQuitStream();
    }

    @Override
    public void onToggleCursor() {
        host.onShizukuToggleCursor();
    }
}
