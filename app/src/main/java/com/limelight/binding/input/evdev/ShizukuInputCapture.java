// SPDX-License-Identifier: GPL-3.0-or-later

package com.limelight.binding.input.evdev;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;

import com.limelight.BuildConfig;
import com.limelight.LimeLog;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.nvstream.input.MouseButtonPacket;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.BitSet;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import rikka.shizuku.Shizuku;

/**
 * Exclusive physical input capture through a Shizuku ADB shell service.
 *
 * <p>Follows the session-tagged line protocol derived from tiann/iDroid's KeyboardCapture, extended
 * with relative mouse motion, scroll wheels and side buttons (XButton1/XButton2) with zero click
 * synthesis or delay so AutoHotkey holds and dual-side-button chords match a physical PC.
 */
public class ShizukuInputCapture {
    public static final int MASK_KEYBOARD = 1;
    public static final int MASK_MOUSE = 2;
    public static final int MASK_ALL = MASK_KEYBOARD | MASK_MOUSE;

    public static final int BTN_LEFT = 272;
    public static final int BTN_RIGHT = 273;
    public static final int BTN_MIDDLE = 274;
    public static final int BTN_SIDE = 275;
    public static final int BTN_EXTRA = 276;
    public static final int BTN_FORWARD = 277;
    public static final int BTN_BACK = 278;

    private static final int MAX_QUEUED_EVENTS = 512;
    private static final ExecutorService CONTROL = Executors.newSingleThreadExecutor(
            task -> new Thread(task, "sa-inputgrab-control"));
    private static final int ESCAPE_MODIFIERS =
            KeyboardPacket.MODIFIER_CTRL | KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_SHIFT;

    public interface Listener {
        void onKeyEvent(int androidKeyCode, boolean down, byte modifierState);
        void onMouseMove(int deltaX, int deltaY);
        void onMouseButton(byte buttonIndex, boolean down);
        void onMouseScroll(int vScroll, int hScroll);
        void onGrabCountChanged(int kbdCount, int mouseCount);
        void onToggleGrab();
        void onQuitStream();
        default void onToggleCursor() {}
        default void onCaptureLost() {}
    }

    interface Dispatcher {
        void post(Runnable r);
    }

    interface HelperTransport {
        InputStream getInputStream();
        OutputStream getOutputStream();
        void destroy();
    }

    interface HelperLauncher {
        HelperTransport launch() throws Exception;
    }

    public static boolean isSupported() {
        return !BuildConfig.ROOT_BUILD && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N;
    }

    public static boolean isShizukuRunning() {
        if (!isSupported()) {
            return false;
        }
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isAdbBackend() {
        if (!isSupported()) return false;
        try {
            return Shizuku.getUid() == ShizukuInputService.SHELL_UID;
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    public static boolean hasPermission() {
        if (!isSupported()) {
            return false;
        }
        try {
            if (!Shizuku.pingBinder()) {
                return false;
            }
            if (Shizuku.isPreV11()) {
                return false;
            }
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
                    && Shizuku.getUid() == ShizukuInputService.SHELL_UID;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean requestPermission(int requestCode) {
        if (!isSupported()) return false;
        try {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                Shizuku.requestPermission(requestCode);
                return true;
            }
        } catch (RuntimeException | LinkageError e) {
            LimeLog.warning("Shizuku input permission request failed");
        }
        return false;
    }

    public static byte mapLinuxMouseButton(int linuxButtonCode) {
        switch (linuxButtonCode) {
            case BTN_LEFT:
                return MouseButtonPacket.BUTTON_LEFT;
            case BTN_RIGHT:
                return MouseButtonPacket.BUTTON_RIGHT;
            case BTN_MIDDLE:
                return MouseButtonPacket.BUTTON_MIDDLE;
            case BTN_SIDE:
            case BTN_BACK:
                return MouseButtonPacket.BUTTON_X1;
            case BTN_EXTRA:
            case BTN_FORWARD:
                return MouseButtonPacket.BUTTON_X2;
            default:
                return 0;
        }
    }

    private final boolean rightAltAsMeta;
    private final Listener listener;
    private final Dispatcher dispatcher;
    private final HelperLauncher launcher;
    private final Executor control;

    private boolean wanted;
    private int wantedMask;
    private boolean destroyed;
    private boolean launching;
    private boolean suspended;
    private int launchGen;
    private int nextSession;
    private volatile int activeSession;
    private int kbdCount;
    private int mouseCount;

    private Helper helper;
    private final BitSet pressedKeys = new BitSet();
    private final BitSet pressedMouseButtons = new BitSet();
    private byte modifierState;

    public ShizukuInputCapture(Context context, Listener listener, boolean rightAltAsMeta) {
        this(listener, new Handler(Looper.getMainLooper())::post,
                () -> ShizukuInputTransport.open(context.getApplicationContext()), rightAltAsMeta, CONTROL);
    }

    ShizukuInputCapture(Listener listener, Dispatcher dispatcher, HelperLauncher launcher,
                        boolean rightAltAsMeta, Executor control) {
        this.listener = listener;
        this.dispatcher = dispatcher;
        this.launcher = launcher;
        this.control = control;
        this.rightAltAsMeta = rightAltAsMeta;
    }

    public void releaseForStream() {
        suspended = true;
        stop();
    }

    public void allowForStream() {
        suspended = false;
    }

    public boolean isSuspended() {
        return suspended;
    }

    /** Call on main thread. Updates desired capture state and device mask. */
    public void setCapture(boolean capture, int mask) {
        if (destroyed) {
            return;
        }
        int effectiveMask = capture && !suspended ? (mask & MASK_ALL) : 0;
        boolean want = effectiveMask != 0;
        if (want && !hasPermission()) {
            want = false;
            effectiveMask = 0;
        }
        applyDesiredState(want, effectiveMask);
    }

    /** Package-private for unit tests bypassing Shizuku binder checks. */
    void applyDesiredState(boolean want, int effectiveMask) {
        if (want != wanted || effectiveMask != wantedMask) {
            wanted = want;
            wantedMask = effectiveMask;
            launchGen++;
            closeHelper();
        }
        reconcile();
    }

    /** Stops capture and releases all held keys/buttons without destroying the instance. */
    public void stop() {
        applyDesiredState(false, 0);
    }

    /** Destroys the helper process permanently and releases all held keys/buttons. */
    public void destroy() {
        destroyed = true;
        wanted = false;
        wantedMask = 0;
        launchGen++;
        closeHelper();
    }

    public int getGrabbedKeyboardCount() {
        return kbdCount;
    }

    public int getGrabbedMouseCount() {
        return mouseCount;
    }

    public boolean isCapturing() {
        return wanted && activeSession != 0;
    }

    public boolean isKeyboardGrabbed() {
        return kbdCount > 0;
    }

    public boolean isMouseGrabbed() {
        return mouseCount > 0;
    }

    private void reconcile() {
        if (wanted && !destroyed && helper == null && !launching) {
            startHelper();
        }
    }

    private void startHelper() {
        launching = true;
        final int gen = launchGen;
        control.execute(() -> {
            Helper started = null;
            try {
                started = new Helper(launcher.launch());
            } catch (Exception | LinkageError e) {
                LimeLog.warning("Shizuku input service unavailable: " + e.getClass().getSimpleName());
            }
            Helper result = started;
            dispatcher.post(() -> {
                launching = false;
                if (destroyed || gen != launchGen || !wanted) {
                    if (result != null) result.close();
                    reconcile();
                    return;
                }
                if (result == null) {
                    captureLost();
                    return;
                }
                helper = result;
                send(result, "g " + activeSession + " " + wantedMask + "\n");
                new Thread(() -> readLoop(result), "sa-inputgrab-events").start();
            });
        });
    }

    private void captureLost() {
        releaseForStream();
        listener.onCaptureLost();
    }

    private void send(Helper target, String line) {
        control.execute(() -> {
            if (!target.write(line)) {
                dispatcher.post(() -> {
                    if (target == helper) captureLost();
                });
            }
        });
    }

    private void readLoop(Helper h) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                h.transport.getInputStream(), StandardCharsets.US_ASCII))) {
            String line;
            while (!h.closed.get() && (line = r.readLine()) != null) {
                if (!processLineAsync(h, line)) break;
            }
        } catch (IOException e) {
            LimeLog.warning("Shizuku input event transport closed");
        } finally {
            h.close();
            dispatcher.post(() -> {
                if (helper == h) captureLost();
            });
        }
    }

    private boolean processLineAsync(Helper h, String line) {
        if (line.isEmpty()) return true;
        if (h.queued.incrementAndGet() > MAX_QUEUED_EVENTS) return false;
        dispatcher.post(() -> {
            h.queued.decrementAndGet();
            if (helper != h || h.closed.get() || !wanted) return;
            String[] parts = line.split(" ");
            try {
                switch (parts[0]) {
                    case "p":
                        if (parts.length == 3 && Integer.parseInt(parts[1]) == activeSession) {
                            if (!hasPermission()) {
                                captureLost();
                                return;
                            }
                            long challenge = Long.parseLong(parts[2]);
                            send(h, "a " + activeSession + " " + challenge + "\n");
                        }
                        break;
                    case "n":
                        if (parts.length == 3) {
                            updateGrabCounts(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
                        }
                        break;
                    default:
                        if (parts.length == 4 && parts[0].length() == 1) {
                            deliverEvent(h, parts[0].charAt(0), Integer.parseInt(parts[1]),
                                    Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
                        }
                        break;
                }
            } catch (NumberFormatException ignored) {
            }
        });
        return true;
    }

    /** Package-private helper for synchronous protocol testing on JVM. */
    void handleLineForTest(String line) {
        if (line == null || line.isEmpty()) {
            return;
        }
        String[] f = line.split(" ");
        char tag = line.charAt(0);
        if (tag == 'n' && f.length == 3) {
            updateGrabCounts(Integer.parseInt(f[1]), Integer.parseInt(f[2]));
        } else if ((tag == 'k' || tag == 'b' || tag == 'm' || tag == 'w') && f.length == 4) {
            int sess = Integer.parseInt(f[1]);
            int a = Integer.parseInt(f[2]);
            int b = Integer.parseInt(f[3]);
            deliverEvent(helper, tag, sess, a, b);
        }
    }

    private void deliverEvent(Helper h, char tag, int sess, int a, int b) {
        if (h != helper || !wanted || sess != activeSession) {
            return;
        }
        switch (tag) {
            case 'k':
                handleKey(a, b != 0);
                break;
            case 'b':
                handleMouseButton(a, b != 0);
                break;
            case 'm':
                listener.onMouseMove(a, b);
                break;
            case 'w':
                if (a != 0 || b != 0) {
                    listener.onMouseScroll(a, b);
                }
                break;
            default:
                break;
        }
    }

    private short keyForHost(int evCode) {
        short key = EvdevTranslator.translateEvdevKeyCode((short) evCode);
        if (rightAltAsMeta && key == KeyEvent.KEYCODE_ALT_RIGHT) return KeyEvent.KEYCODE_META_LEFT;
        return key;
    }

    private boolean isHostKeyHeld(short key) {
        for (int code = pressedKeys.nextSetBit(0); code >= 0; code = pressedKeys.nextSetBit(code + 1)) {
            if (keyForHost(code) == key) return true;
        }
        return false;
    }

    private void handleKey(int evCode, boolean down) {
        if (evCode < 0 || evCode > 255) return;
        short key = keyForHost(evCode);
        if (key == 0 || pressedKeys.get(evCode) == down) return;
        if (down && (modifierState & ESCAPE_MODIFIERS) == ESCAPE_MODIFIERS) {
            if (key == KeyEvent.KEYCODE_Z || key == KeyEvent.KEYCODE_Q) {
                releaseAndNotifyEscape(key == KeyEvent.KEYCODE_Z);
                return;
            }
            if (key == KeyEvent.KEYCODE_C) {
                listener.onToggleCursor();
                return;
            }
        }
        boolean held = isHostKeyHeld(key);
        pressedKeys.set(evCode, down);
        recomputeModifierState();
        if (held != isHostKeyHeld(key)) listener.onKeyEvent(key, down, modifierState);
    }

    private void handleMouseButton(int linuxBtnCode, boolean down) {
        byte mapped = mapLinuxMouseButton(linuxBtnCode);
        if (mapped == 0) {
            return;
        }
        if (!down && !pressedMouseButtons.get(linuxBtnCode)) {
            return;
        }
        if (down) {
            boolean alreadyDown = isMappedButtonDown(mapped);
            pressedMouseButtons.set(linuxBtnCode);
            if (!alreadyDown) {
                listener.onMouseButton(mapped, true);
            }
        } else {
            pressedMouseButtons.clear(linuxBtnCode);
            if (!isMappedButtonDown(mapped)) {
                listener.onMouseButton(mapped, false);
            }
        }
    }

    private boolean isMappedButtonDown(byte mapped) {
        for (int code = pressedMouseButtons.nextSetBit(0); code >= 0; code = pressedMouseButtons.nextSetBit(code + 1)) {
            if (mapLinuxMouseButton(code) == mapped) {
                return true;
            }
        }
        return false;
    }

    private void recomputeModifierState() {
        byte state = 0;
        for (int evCode = pressedKeys.nextSetBit(0); evCode >= 0; evCode = pressedKeys.nextSetBit(evCode + 1)) {
            short ak = keyForHost(evCode);
            if (ak == KeyEvent.KEYCODE_CTRL_LEFT || ak == KeyEvent.KEYCODE_CTRL_RIGHT) {
                state |= KeyboardPacket.MODIFIER_CTRL;
            } else if (ak == KeyEvent.KEYCODE_SHIFT_LEFT || ak == KeyEvent.KEYCODE_SHIFT_RIGHT) {
                state |= KeyboardPacket.MODIFIER_SHIFT;
            } else if (ak == KeyEvent.KEYCODE_ALT_LEFT || ak == KeyEvent.KEYCODE_ALT_RIGHT) {
                state |= KeyboardPacket.MODIFIER_ALT;
            } else if (ak == KeyEvent.KEYCODE_META_LEFT || ak == KeyEvent.KEYCODE_META_RIGHT) {
                state |= KeyboardPacket.MODIFIER_META;
            }
        }
        modifierState = state;
    }

    private void releaseAndNotifyEscape(boolean toggleGrab) {
        releaseForStream();
        if (toggleGrab) {
            listener.onToggleGrab();
        } else {
            listener.onQuitStream();
        }
    }

    private void updateGrabCounts(int kbd, int mouse) {
        if (kbd != kbdCount || mouse != mouseCount) {
            kbdCount = kbd;
            mouseCount = mouse;
            listener.onGrabCountChanged(kbdCount, mouseCount);
        }
    }

    private void endSession() {
        activeSession = wanted ? ++nextSession : 0;
        releaseAllHeld();
        updateGrabCounts(0, 0);
    }

    private void releaseAllHeld() {
        // Release mouse buttons first, then keyboard keys (non-modifiers before modifiers).
        BitSet releasedMapped = new BitSet();
        for (int code = pressedMouseButtons.nextSetBit(0); code >= 0; code = pressedMouseButtons.nextSetBit(code + 1)) {
            byte mapped = mapLinuxMouseButton(code);
            if (mapped != 0 && !releasedMapped.get(mapped)) {
                releasedMapped.set(mapped);
                listener.onMouseButton(mapped, false);
            }
        }
        pressedMouseButtons.clear();

        for (int evCode = pressedKeys.nextSetBit(0); evCode >= 0; evCode = pressedKeys.nextSetBit(evCode + 1)) {
            short ak = keyForHost(evCode);
            pressedKeys.clear(evCode);
            recomputeModifierState();
            if (ak != 0 && !isHostKeyHeld(ak)) {
                listener.onKeyEvent(ak, false, modifierState);
            }
        }
        pressedKeys.clear();
        modifierState = 0;
    }

    private void closeHelper() {
        if (helper != null) {
            helper.close();
            helper = null;
        }
        endSession();
    }

    private final class Helper {
        final HelperTransport transport;
        final AtomicBoolean closed = new AtomicBoolean();
        final AtomicInteger queued = new AtomicInteger();

        Helper(HelperTransport transport) {
            this.transport = transport;
        }

        boolean write(String line) {
            if (closed.get()) return false;
            try {
                OutputStream out = transport.getOutputStream();
                out.write(line.getBytes(StandardCharsets.US_ASCII));
                out.flush();
                return true;
            } catch (IOException e) {
                return false;
            }
        }

        void close() {
            if (!closed.compareAndSet(false, true)) return;
            control.execute(() -> {
                try {
                    transport.getOutputStream().close();
                } catch (IOException ignored) {
                }
                transport.destroy();
            });
        }
    }
}
