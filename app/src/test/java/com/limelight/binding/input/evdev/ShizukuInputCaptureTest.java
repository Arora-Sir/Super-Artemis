package com.limelight.binding.input.evdev;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.nvstream.input.MouseButtonPacket;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ShizukuInputCaptureTest {

    private final List<String> events = new ArrayList<>();
    private ByteArrayOutputStream helperStdin;
    private boolean toggledGrab;
    private boolean quitStream;
    private int lastKbdCount = -1;
    private int lastMouseCount = -1;
    private ShizukuInputCapture capture;

    @Before
    public void setUp() {
        events.clear();
        toggledGrab = false;
        quitStream = false;
        lastKbdCount = -1;
        lastMouseCount = -1;
        helperStdin = new ByteArrayOutputStream();

        ShizukuInputCapture.Listener listener = new ShizukuInputCapture.Listener() {
            @Override
            public void onKeyEvent(int androidKeyCode, boolean down, byte modifierState) {
                events.add("K:" + androidKeyCode + ":" + (down ? 1 : 0) + ":" + modifierState);
            }

            @Override
            public void onMouseMove(int deltaX, int deltaY) {
                events.add("M:" + deltaX + ":" + deltaY);
            }

            @Override
            public void onMouseButton(byte buttonIndex, boolean down) {
                events.add("B:" + buttonIndex + ":" + (down ? 1 : 0));
            }

            @Override
            public void onMouseScroll(int vScroll, int hScroll) {
                events.add("W:" + vScroll + ":" + hScroll);
            }

            @Override
            public void onGrabCountChanged(int kbdCount, int mouseCount) {
                lastKbdCount = kbdCount;
                lastMouseCount = mouseCount;
            }

            @Override
            public void onToggleGrab() {
                toggledGrab = true;
            }

            @Override
            public void onQuitStream() {
                quitStream = true;
            }
        };

        ShizukuInputCapture.HelperLauncher launcher = exe -> new ShizukuInputCapture.HelperTransport() {
            @Override
            public InputStream getInputStream() {
                return new ByteArrayInputStream(new byte[0]);
            }

            @Override
            public OutputStream getOutputStream() {
                return helperStdin;
            }

            @Override
            public void destroy() {
            }
        };

        capture = new ShizukuInputCapture("/fake/libsa_inputgrab.so", listener, Runnable::run, launcher);
        capture.applyDesiredState(true, ShizukuInputCapture.MASK_ALL);
        // Wait for async launch thread to attach helper (readLoop exits immediately on EOF so test manually checks commands).
        waitUntil(() -> !capture.isCapturing() || helperStdin.size() > 0);
    }

    private void waitUntil(java.util.function.BooleanSupplier cond) {
        long deadline = System.currentTimeMillis() + 1000;
        while (!cond.getAsBoolean() && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException ignored) {
            }
        }
    }

    private ShizukuInputCapture createDeterministicCapture() {
        events.clear();
        toggledGrab = false;
        quitStream = false;
        lastKbdCount = -1;
        lastMouseCount = -1;

        ShizukuInputCapture.Listener listener = new ShizukuInputCapture.Listener() {
            @Override
            public void onKeyEvent(int androidKeyCode, boolean down, byte modifierState) {
                events.add("K:" + androidKeyCode + ":" + (down ? 1 : 0) + ":" + modifierState);
            }

            @Override
            public void onMouseMove(int deltaX, int deltaY) {
                events.add("M:" + deltaX + ":" + deltaY);
            }

            @Override
            public void onMouseButton(byte buttonIndex, boolean down) {
                events.add("B:" + buttonIndex + ":" + (down ? 1 : 0));
            }

            @Override
            public void onMouseScroll(int vScroll, int hScroll) {
                events.add("W:" + vScroll + ":" + hScroll);
            }

            @Override
            public void onGrabCountChanged(int kbdCount, int mouseCount) {
                lastKbdCount = kbdCount;
                lastMouseCount = mouseCount;
            }

            @Override
            public void onToggleGrab() {
                toggledGrab = true;
            }

            @Override
            public void onQuitStream() {
                quitStream = true;
            }
        };

        // Never start background readLoop EOF: just test synchronous protocol handling via applyDesiredState + handleLineForTest.
        return new ShizukuInputCapture("/fake/libsa_inputgrab.so", listener, Runnable::run, exe -> {
            throw new RuntimeException("no spawn");
        });
    }

    @Test
    public void mapsMouseButtonsIncludingSideAndBackForwardAliases() {
        assertEquals(MouseButtonPacket.BUTTON_LEFT, ShizukuInputCapture.mapLinuxMouseButton(ShizukuInputCapture.BTN_LEFT));
        assertEquals(MouseButtonPacket.BUTTON_RIGHT, ShizukuInputCapture.mapLinuxMouseButton(ShizukuInputCapture.BTN_RIGHT));
        assertEquals(MouseButtonPacket.BUTTON_MIDDLE, ShizukuInputCapture.mapLinuxMouseButton(ShizukuInputCapture.BTN_MIDDLE));
        assertEquals(MouseButtonPacket.BUTTON_X1, ShizukuInputCapture.mapLinuxMouseButton(ShizukuInputCapture.BTN_SIDE));
        assertEquals(MouseButtonPacket.BUTTON_X1, ShizukuInputCapture.mapLinuxMouseButton(ShizukuInputCapture.BTN_BACK));
        assertEquals(MouseButtonPacket.BUTTON_X2, ShizukuInputCapture.mapLinuxMouseButton(ShizukuInputCapture.BTN_EXTRA));
        assertEquals(MouseButtonPacket.BUTTON_X2, ShizukuInputCapture.mapLinuxMouseButton(ShizukuInputCapture.BTN_FORWARD));
        assertEquals(0, ShizukuInputCapture.mapLinuxMouseButton(999));
    }

    @Test
    public void forwardsChordsMotionScrollAndReleasesAllOnSessionEnd() {
        ShizukuInputCapture c = createDeterministicCapture();
        c.applyDesiredState(true, ShizukuInputCapture.MASK_ALL);
        c.handleLineForTest("n 1 2");
        assertEquals(1, lastKbdCount);
        assertEquals(2, lastMouseCount);

        // Dual side button chord + wheel + motion
        c.handleLineForTest("b 1 " + ShizukuInputCapture.BTN_SIDE + " 1");
        c.handleLineForTest("b 1 " + ShizukuInputCapture.BTN_EXTRA + " 1");
        c.handleLineForTest("m 1 12 -5");
        c.handleLineForTest("w 1 1 -1");
        // Keyboard Win key down
        c.handleLineForTest("k 1 125 1");

        assertTrue(events.contains("B:" + MouseButtonPacket.BUTTON_X1 + ":1"));
        assertTrue(events.contains("B:" + MouseButtonPacket.BUTTON_X2 + ":1"));
        assertTrue(events.contains("M:12:-5"));
        assertTrue(events.contains("W:1:-1"));
        assertTrue(events.contains("K:" + KeyEvent.KEYCODE_META_LEFT + ":1:" + KeyboardPacket.MODIFIER_META));

        // Stale session event must be ignored
        int countBefore = events.size();
        c.handleLineForTest("k 99 30 1");
        assertEquals(countBefore, events.size());

        // Ending session releases both mouse side buttons and the held Win key
        c.applyDesiredState(false, 0);
        assertTrue(events.contains("B:" + MouseButtonPacket.BUTTON_X1 + ":0"));
        assertTrue(events.contains("B:" + MouseButtonPacket.BUTTON_X2 + ":0"));
        assertTrue(events.contains("K:" + KeyEvent.KEYCODE_META_LEFT + ":0:0"));
        assertEquals(0, lastKbdCount);
        assertEquals(0, lastMouseCount);
    }

    @Test
    public void duplicateAliasesOnlyEmitSingleDownAndUp() {
        ShizukuInputCapture c = createDeterministicCapture();
        c.applyDesiredState(true, ShizukuInputCapture.MASK_MOUSE);

        c.handleLineForTest("b 1 " + ShizukuInputCapture.BTN_SIDE + " 1");
        c.handleLineForTest("b 1 " + ShizukuInputCapture.BTN_BACK + " 1");
        assertEquals(1, events.size());
        assertEquals("B:" + MouseButtonPacket.BUTTON_X1 + ":1", events.get(0));

        // Releasing one alias while the other is held must not emit UP
        c.handleLineForTest("b 1 " + ShizukuInputCapture.BTN_SIDE + " 0");
        assertEquals(1, events.size());

        // Releasing the second alias emits UP
        c.handleLineForTest("b 1 " + ShizukuInputCapture.BTN_BACK + " 0");
        assertEquals(2, events.size());
        assertEquals("B:" + MouseButtonPacket.BUTTON_X1 + ":0", events.get(1));
    }

    @Test
    public void escapeHotkeyToggleGrabReleasesHeldKeys() {
        ShizukuInputCapture c = createDeterministicCapture();
        c.applyDesiredState(true, ShizukuInputCapture.MASK_ALL);

        c.handleLineForTest("k 1 29 1"); // KEY_LEFTCTRL
        c.handleLineForTest("k 1 56 1"); // KEY_LEFTALT
        c.handleLineForTest("k 1 42 1"); // KEY_LEFTSHIFT
        c.handleLineForTest("k 1 44 1"); // KEY_Z

        assertTrue(toggledGrab);
        assertFalse(quitStream);
        assertFalse(c.isCapturing());
        // Z down must never reach host
        assertFalse(events.stream().anyMatch(e -> e.startsWith("K:" + KeyEvent.KEYCODE_Z + ":1:")));
        // Held modifiers must be released
        assertTrue(events.stream().anyMatch(e -> e.startsWith("K:" + KeyEvent.KEYCODE_CTRL_LEFT + ":0:")));
        assertTrue(events.stream().anyMatch(e -> e.startsWith("K:" + KeyEvent.KEYCODE_ALT_LEFT + ":0:")));
        assertTrue(events.stream().anyMatch(e -> e.startsWith("K:" + KeyEvent.KEYCODE_SHIFT_LEFT + ":0:")));
    }

    @Test
    public void escapeHotkeyQuitStreamReleasesAndSignalsQuit() {
        ShizukuInputCapture c = createDeterministicCapture();
        c.applyDesiredState(true, ShizukuInputCapture.MASK_ALL);

        c.handleLineForTest("k 1 29 1"); // KEY_LEFTCTRL
        c.handleLineForTest("k 1 56 1"); // KEY_LEFTALT
        c.handleLineForTest("k 1 42 1"); // KEY_LEFTSHIFT
        c.handleLineForTest("k 1 16 1"); // KEY_Q

        assertTrue(quitStream);
        assertFalse(toggledGrab);
        assertFalse(c.isCapturing());
        assertFalse(events.stream().anyMatch(e -> e.startsWith("K:" + KeyEvent.KEYCODE_Q + ":1:")));
    }

    @Test
    public void helperCommandUsesSessionAndMask() throws Exception {
        // Use a blocking stream so helper stays alive while we inspect stdin.
        ByteArrayOutputStream stdin = new ByteArrayOutputStream();
        java.io.PipedInputStream pipeIn = new java.io.PipedInputStream();
        java.io.PipedOutputStream pipeOut = new java.io.PipedOutputStream(pipeIn);

        ShizukuInputCapture c = new ShizukuInputCapture(
                "/fake/libsa_inputgrab.so",
                new ShizukuInputCapture.Listener() {
                    @Override public void onKeyEvent(int k, boolean d, byte m) {}
                    @Override public void onMouseMove(int dx, int dy) {}
                    @Override public void onMouseButton(byte b, boolean d) {}
                    @Override public void onMouseScroll(int v, int h) {}
                    @Override public void onGrabCountChanged(int k, int m) {}
                    @Override public void onToggleGrab() {}
                    @Override public void onQuitStream() {}
                },
                Runnable::run,
                exe -> new ShizukuInputCapture.HelperTransport() {
                    @Override public InputStream getInputStream() { return pipeIn; }
                    @Override public OutputStream getOutputStream() { return stdin; }
                    @Override public void destroy() {
                        try { pipeOut.close(); } catch (Exception ignored) {}
                    }
                }
        );

        c.applyDesiredState(true, ShizukuInputCapture.MASK_MOUSE);
        waitUntil(() -> stdin.size() > 0);
        assertEquals("g 1 2\n", stdin.toString(StandardCharsets.US_ASCII.name()));

        c.applyDesiredState(false, 0);
        assertEquals("g 1 2\nr\n", stdin.toString(StandardCharsets.US_ASCII.name()));
        c.destroy();
    }
}
