package com.limelight.binding.input.evdev;

import static org.junit.Assert.assertEquals;

import android.view.KeyEvent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class EvdevTranslatorTest {

    @Test
    public void translatesCoreSystemAndFunctionKeys() {
        assertEquals(KeyEvent.KEYCODE_ESCAPE, EvdevTranslator.translateEvdevKeyCode((short) 1));
        assertEquals(KeyEvent.KEYCODE_TAB, EvdevTranslator.translateEvdevKeyCode((short) 15));
        assertEquals(KeyEvent.KEYCODE_F1, EvdevTranslator.translateEvdevKeyCode((short) 59));
        assertEquals(KeyEvent.KEYCODE_F10, EvdevTranslator.translateEvdevKeyCode((short) 68));
        assertEquals(KeyEvent.KEYCODE_F11, EvdevTranslator.translateEvdevKeyCode((short) 87));
        assertEquals(KeyEvent.KEYCODE_F12, EvdevTranslator.translateEvdevKeyCode((short) 88));
        assertEquals(KeyEvent.KEYCODE_SYSRQ, EvdevTranslator.translateEvdevKeyCode((short) 99));
        assertEquals(KeyEvent.KEYCODE_BREAK, EvdevTranslator.translateEvdevKeyCode((short) 119));
    }

    @Test
    public void translatesMetaComposeAndF13ToF24() {
        assertEquals(KeyEvent.KEYCODE_META_LEFT, EvdevTranslator.translateEvdevKeyCode((short) 125));
        assertEquals(KeyEvent.KEYCODE_META_RIGHT, EvdevTranslator.translateEvdevKeyCode((short) 126));
        assertEquals(KeyEvent.KEYCODE_MENU, EvdevTranslator.translateEvdevKeyCode((short) 127));
        for (int i = 0; i < 12; i++) {
            assertEquals(KeyEvent.KEYCODE_F13 + i, EvdevTranslator.translateEvdevKeyCode((short) (183 + i)));
        }
    }

    @Test
    public void handlesNegativeAndUnknownCodesSafely() {
        assertEquals(0, EvdevTranslator.translateEvdevKeyCode((short) -1));
        assertEquals(0, EvdevTranslator.translateEvdevKeyCode((short) -100));
        assertEquals(0, EvdevTranslator.translateEvdevKeyCode((short) 0));
        assertEquals(0, EvdevTranslator.translateEvdevKeyCode((short) 150));
        assertEquals(0, EvdevTranslator.translateEvdevKeyCode((short) 500));
    }
}
