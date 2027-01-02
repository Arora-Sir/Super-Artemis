package com.limelight.gestures;

import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.KeyboardPacket;

public final class HostWheelZoom {
    private HostWheelZoom() {
    }

    public static void send(NvConnection connection, int modifiers, boolean controlAlreadyDown, short delta) {
        if (connection == null || (modifiers & ~KeyboardPacket.MODIFIER_CTRL) != 0) {
            return;
        }
        if (controlAlreadyDown || (modifiers & KeyboardPacket.MODIFIER_CTRL) != 0) {
            connection.sendMouseHighResScroll(delta);
            return;
        }

        short control = (short) (0x8000 | KeyboardTranslator.VK_LCONTROL);
        connection.sendKeyboardInput(control, KeyboardPacket.KEY_DOWN, KeyboardPacket.MODIFIER_CTRL, (byte) 0);
        try {
            connection.sendMouseHighResScroll(delta);
        } finally {
            connection.sendKeyboardInput(control, KeyboardPacket.KEY_UP, (byte) 0, (byte) 0);
        }
    }
}
