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
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ShizukuInputCaptureTest {

    private final List<String> events = new ArrayList<>();
    private final List<Runnable> delayedTasks = new ArrayList<>();
    private final List<Long> delayedMs = new ArrayList<>();
    private boolean toggledGrab;
    private boolean quitStream;
    private boolean toggledCursor;
    private int lastKbdCount = -1;
    private int lastMouseCount = -1;

    private final ShizukuInputCapture.Dispatcher inlineDispatcher = new ShizukuInputCapture.Dispatcher() {
        @Override
        public void post(Runnable r) {
            r.run();
        }

        @Override
        public void postDelayed(Runnable r, long delayMs) {
            delayedTasks.add(r);
            delayedMs.add(delayMs);
        }

        @Override
        public void removeCallbacks(Runnable r) {
            for (int i = delayedTasks.size() - 1; i >= 0; i--) {
                if (delayedTasks.get(i) == r) {
                    delayedTasks.remove(i);
                    delayedMs.remove(i);
                }
            }
        }
    };

    private ShizukuInputCapture.Listener newListener() {
        return new ShizukuInputCapture.Listener() {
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

            @Override
            public void onToggleCursor() {
                toggledCursor = true;
            }
        };
    }

    @Before
    public void setUp() {
        events.clear();
        delayedTasks.clear();
        delayedMs.clear();
        toggledGrab = false;
        quitStream = false;
        toggledCursor = false;
        lastKbdCount = -1;
        lastMouseCount = -1;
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
        return new ShizukuInputCapture("/fake/libsa_inputgrab.so", newListener(), inlineDispatcher,
                (exe, onBinderLost) -> {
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
        assertTrue(ShizukuInputCapture.isAnyActive());
        assertEquals(1, ShizukuInputCapture.getActiveKbdCount());
        assertEquals(2, ShizukuInputCapture.getActiveMouseCount());

        // Dual side button chord + wheel + motion
        c.handleLineForTest("b 1 " + ShizukuInputCapture.BTN_SIDE + " 1");
        c.handleLineForTest("b 1 " + ShizukuInputCapture.BTN_EXTRA + " 1");
        c.handleLineForTest("m 1 12 -5");
        c.handleLineForTest("w 1 1 -1");
        c.handleLineForTest("k 1 125 1"); // KEY_LEFTMETA

        assertTrue(events.contains("B:" + MouseButtonPacket.BUTTON_X1 + ":1"));
        assertTrue(events.contains("B:" + MouseButtonPacket.BUTTON_X2 + ":1"));
        assertTrue(events.contains("M:12:-5"));
        assertTrue(events.contains("W:1:-1"));
        assertTrue(events.contains("K:" + KeyEvent.KEYCODE_META_LEFT + ":1:" + KeyboardPacket.MODIFIER_META));

        // Stale session event must be ignored
        int countBefore = events.size();
        c.handleLineForTest("k 99 30 1");
        assertEquals(countBefore, events.size());

        // Ending session releases both mouse side buttons and held Win key
        c.applyDesiredState(false, 0);
        assertTrue(events.contains("B:" + MouseButtonPacket.BUTTON_X1 + ":0"));
        assertTrue(events.contains("B:" + MouseButtonPacket.BUTTON_X2 + ":0"));
        assertTrue(events.contains("K:" + KeyEvent.KEYCODE_META_LEFT + ":0:0"));
        assertEquals(0, lastKbdCount);
        assertEquals(0, lastMouseCount);
        assertFalse(ShizukuInputCapture.isAnyActive());
    }

    @Test
    public void duplicateAliasesOnlyEmitSingleDownAndUp() {
        ShizukuInputCapture c = createDeterministicCapture();
        c.applyDesiredState(true, ShizukuInputCapture.MASK_MOUSE);

        c.handleLineForTest("b 1 " + ShizukuInputCapture.BTN_SIDE + " 1");
        c.handleLineForTest("b 1 " + ShizukuInputCapture.BTN_BACK + " 1");
        assertEquals(1, events.size());
        assertEquals("B:" + MouseButtonPacket.BUTTON_X1 + ":1", events.get(0));

        c.handleLineForTest("b 1 " + ShizukuInputCapture.BTN_SIDE + " 0");
        assertEquals(1, events.size());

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
        assertFalse(toggledCursor);
        assertFalse(c.isCapturing());
        assertFalse(events.stream().anyMatch(e -> e.startsWith("K:" + KeyEvent.KEYCODE_Z + ":1:")));
        assertTrue(events.stream().anyMatch(e -> e.startsWith("K:" + KeyEvent.KEYCODE_CTRL_LEFT + ":0:")));
        assertTrue(events.stream().anyMatch(e -> e.startsWith("K:" + KeyEvent.KEYCODE_ALT_LEFT + ":0:")));
        assertTrue(events.stream().anyMatch(e -> e.startsWith("K:" + KeyEvent.KEYCODE_SHIFT_LEFT + ":0:")));
    }

    @Test
    public void escapeHotkeyQuitStreamReleasesAndSignalsQuit() {
        ShizukuInputCapture c = createDeterministicCapture();
        c.applyDesiredState(true, ShizukuInputCapture.MASK_ALL);

        c.handleLineForTest("k 1 29 1");
        c.handleLineForTest("k 1 56 1");
        c.handleLineForTest("k 1 42 1");
        c.handleLineForTest("k 1 16 1"); // KEY_Q

        assertTrue(quitStream);
        assertFalse(toggledGrab);
        assertFalse(toggledCursor);
        assertFalse(c.isCapturing());
        assertFalse(events.stream().anyMatch(e -> e.startsWith("K:" + KeyEvent.KEYCODE_Q + ":1:")));
    }

    @Test
    public void escapeHotkeyToggleCursorKeepsCaptureActiveAndReleasesModifiers() {
        ShizukuInputCapture c = createDeterministicCapture();
        c.applyDesiredState(true, ShizukuInputCapture.MASK_ALL);

        c.handleLineForTest("k 1 29 1"); // KEY_LEFTCTRL
        c.handleLineForTest("k 1 56 1"); // KEY_LEFTALT
        c.handleLineForTest("k 1 42 1"); // KEY_LEFTSHIFT
        c.handleLineForTest("k 1 46 1"); // KEY_C

        assertTrue(toggledCursor);
        assertFalse(toggledGrab);
        assertFalse(quitStream);
        assertTrue(c.isCapturing());
        assertFalse(events.stream().anyMatch(e -> e.startsWith("K:" + KeyEvent.KEYCODE_C + ":1:")));
        assertTrue(events.stream().anyMatch(e -> e.startsWith("K:" + KeyEvent.KEYCODE_CTRL_LEFT + ":0:")));
    }

    @Test
    public void rightAltAsMetaMapsOnlyMetaWithoutAltPollution() {
        ShizukuInputCapture c = createDeterministicCapture();
        c.setRightAltAsMeta(true);
        c.applyDesiredState(true, ShizukuInputCapture.MASK_KEYBOARD);

        c.handleLineForTest("k 1 100 1"); // KEY_RIGHTALT
        c.handleLineForTest("k 1 30 1");  // KEY_A

        assertTrue(events.contains("K:" + KeyEvent.KEYCODE_ALT_RIGHT + ":1:" + KeyboardPacket.MODIFIER_META));
        assertTrue(events.contains("K:" + KeyEvent.KEYCODE_A + ":1:" + KeyboardPacket.MODIFIER_META));
        assertFalse(events.stream().anyMatch(e -> e.endsWith(":" + (KeyboardPacket.MODIFIER_META | KeyboardPacket.MODIFIER_ALT))));
    }

    @Test
    public void sustainedHighRateMouseMotionStillReleasesImmediately() {
        ShizukuInputCapture c = createDeterministicCapture();
        c.applyDesiredState(true, ShizukuInputCapture.MASK_MOUSE);
        c.handleLineForTest("b 1 " + ShizukuInputCapture.BTN_SIDE + " 1");
        for (int i = 0; i < 500; i++) {
            c.handleLineForTest("m 1 1 0");
        }
        c.applyDesiredState(false, 0);
        // Any motion tagged with session 1 after release must be dropped.
        int countAfter = events.size();
        c.handleLineForTest("m 1 5 5");
        assertEquals(countAfter, events.size());
        assertTrue(events.contains("B:" + MouseButtonPacket.BUTTON_X1 + ":0"));
        assertFalse(c.isCapturing());
    }

    @Test
    public void helperCommandUsesSessionMaskAndSendsHeartbeat() throws Exception {
        ByteArrayOutputStream stdin = new ByteArrayOutputStream();
        PipedInputStream pipeIn = new PipedInputStream();
        PipedOutputStream pipeOut = new PipedOutputStream(pipeIn);

        ShizukuInputCapture c = new ShizukuInputCapture(
                "/fake/libsa_inputgrab.so",
                newListener(),
                inlineDispatcher,
                (exe, onBinderLost) -> new ShizukuInputCapture.HelperTransport() {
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
        assertFalse(delayedTasks.isEmpty());
        assertEquals(ShizukuInputCapture.HEARTBEAT_INTERVAL_MS, (long) delayedMs.get(0));

        // Fire scheduled heartbeat once.
        Runnable hb = delayedTasks.remove(0);
        delayedMs.remove(0);
        hb.run();
        assertEquals("g 1 2\nh\n", stdin.toString(StandardCharsets.US_ASCII.name()));

        c.applyDesiredState(false, 0);
        assertEquals("g 1 2\nh\nr\n", stdin.toString(StandardCharsets.US_ASCII.name()));
        assertTrue(delayedTasks.isEmpty());
        c.destroy();
    }

    @Test
    public void binderLostAndHelperEofReleaseAllHeldInputs() throws Exception {
        ByteArrayOutputStream stdin = new ByteArrayOutputStream();
        PipedInputStream pipeIn = new PipedInputStream();
        PipedOutputStream pipeOut = new PipedOutputStream(pipeIn);

        ShizukuInputCapture c = new ShizukuInputCapture(
                "/fake/libsa_inputgrab.so",
                newListener(),
                inlineDispatcher,
                (exe, onBinderLost) -> new ShizukuInputCapture.HelperTransport() {
                    @Override public InputStream getInputStream() { return pipeIn; }
                    @Override public OutputStream getOutputStream() { return stdin; }
                    @Override public void destroy() {
                        try { pipeOut.close(); } catch (Exception ignored) {}
                    }
                }
        );

        c.applyDesiredState(true, ShizukuInputCapture.MASK_ALL);
        waitUntil(() -> stdin.size() > 0);
        c.handleLineForTest("n 1 1");
        c.handleLineForTest("b 1 " + ShizukuInputCapture.BTN_EXTRA + " 1");
        c.handleLineForTest("k 1 125 1");

        // Simulate Shizuku shutdown / binder death.
        c.simulateBinderLostForTest();
        assertTrue(events.contains("B:" + MouseButtonPacket.BUTTON_X2 + ":0"));
        assertTrue(events.contains("K:" + KeyEvent.KEYCODE_META_LEFT + ":0:0"));
        assertEquals(0, lastKbdCount);
        assertEquals(0, lastMouseCount);
        assertFalse(ShizukuInputCapture.isAnyActive());

        // Simulate stdin EOF on a fresh helper instance.
        events.clear();
        ShizukuInputCapture c2 = new ShizukuInputCapture(
                "/fake/libsa_inputgrab.so",
                newListener(),
                inlineDispatcher,
                (exe, onBinderLost) -> new ShizukuInputCapture.HelperTransport() {
                    @Override public InputStream getInputStream() { return new ByteArrayInputStream(new byte[0]); }
                    @Override public OutputStream getOutputStream() { return new ByteArrayOutputStream(); }
                    @Override public void destroy() {}
                }
        );
        c2.applyDesiredState(true, ShizukuInputCapture.MASK_ALL);
        waitUntil(() -> !c2.isCapturing() || lastKbdCount == 0);
        c2.destroy();
    }
}
