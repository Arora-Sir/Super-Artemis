package com.limelight.binding.input.evdev;

import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.KeyboardPacket;

import java.util.function.Supplier;

public final class ShizukuStreamInput implements ShizukuInputCapture.Listener {
    public interface KeyModifiers {
        byte apply(int key, byte modifiers);
    }

    public interface CaptureState {
        void changed(boolean captured);
    }

    private final Supplier<NvConnection> connection;
    private final Supplier<KeyboardTranslator> translator;
    private final KeyModifiers keyModifiers;
    private final CaptureState captureState;
    private final Runnable release;
    private final Runnable cursor;
    private final Runnable quit;
    private final Runnable failure;

    public ShizukuStreamInput(Supplier<NvConnection> connection, Supplier<KeyboardTranslator> translator,
                             KeyModifiers keyModifiers, CaptureState captureState,
                             Runnable release, Runnable cursor, Runnable quit, Runnable failure) {
        this.connection = connection;
        this.translator = translator;
        this.keyModifiers = keyModifiers;
        this.captureState = captureState;
        this.release = release;
        this.cursor = cursor;
        this.quit = quit;
        this.failure = failure;
    }

    @Override
    public void onKeyEvent(int key, boolean down, byte modifiers) {
        NvConnection conn = connection.get();
        KeyboardTranslator keys = translator.get();
        if (conn == null || keys == null) return;
        short translated = keys.translate(key, 0, -1);
        if (translated != 0) {
            conn.sendKeyboardInput(translated, down ? KeyboardPacket.KEY_DOWN : KeyboardPacket.KEY_UP,
                    keyModifiers.apply(key, modifiers), (byte) 0);
        }
    }

    @Override
    public void onMouseMove(int dx, int dy) {
        NvConnection conn = connection.get();
        if (conn != null) conn.sendMouseMove(toShort(dx), toShort(dy));
    }

    @Override
    public void onMouseButton(byte button, boolean down) {
        NvConnection conn = connection.get();
        if (conn == null) return;
        if (down) conn.sendMouseButtonDown(button);
        else conn.sendMouseButtonUp(button);
    }

    @Override
    public void onMouseScroll(int vertical, int horizontal) {
        NvConnection conn = connection.get();
        if (conn == null) return;
        if (vertical != 0) conn.sendMouseScroll(toScrollByte(vertical));
        if (horizontal != 0) conn.sendMouseHScroll(toScrollByte(horizontal));
    }

    private static short toShort(int value) {
        return (short) Math.min(Short.MAX_VALUE, Math.max(Short.MIN_VALUE, value));
    }

    private static byte toScrollByte(int value) {
        return (byte) Math.min(Byte.MAX_VALUE, Math.max(Byte.MIN_VALUE, value));
    }

    @Override
    public void onGrabCountChanged(int keyboards, int mice) {
        captureState.changed(keyboards > 0 || mice > 0);
    }

    @Override
    public void onToggleGrab() {
        release.run();
    }

    @Override
    public void onQuitStream() {
        quit.run();
    }

    @Override
    public void onToggleCursor() {
        cursor.run();
    }

    @Override
    public void onCaptureLost() {
        failure.run();
    }
}
