// SPDX-License-Identifier: GPL-3.0-or-later

package com.limelight.binding.input.evdev;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.KeyEvent;

import com.limelight.LimeLog;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.nvstream.input.MouseButtonPacket;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.BitSet;
import java.util.concurrent.atomic.AtomicBoolean;

import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;

/**
 * Exclusive evdev keyboard & mouse capture via Shizuku (uid=2000) using libsa_inputgrab.so.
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

    private static final String HELPER_BINARY = "libsa_inputgrab.so";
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
        HelperTransport launch(String exePath) throws Exception;
    }

    public static boolean isShizukuRunning() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return false;
        }
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean hasPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return false;
        }
        try {
            if (!Shizuku.pingBinder()) {
                return false;
            }
            if (Shizuku.isPreV11()) {
                return false;
            }
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void requestPermission(int requestCode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return;
        }
        try {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                Shizuku.requestPermission(requestCode);
            }
        } catch (Throwable t) {
            LimeLog.warning("ShizukuInputCapture: requestPermission failed: " + t.getMessage());
        }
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

    private final String exePath;
    private final Listener listener;
    private final Dispatcher dispatcher;
    private final HelperLauncher launcher;

    private boolean wanted;
    private int wantedMask;
    private boolean destroyed;
    private boolean launching;
    private int launchGen;
    private int nextSession;
    private volatile int activeSession;
    private int kbdCount;
    private int mouseCount;

    private Helper helper;
    private final BitSet pressedKeys = new BitSet();
    private final BitSet pressedMouseButtons = new BitSet();
    private byte modifierState;

    public ShizukuInputCapture(Context context, Listener listener) {
        this(
                new File(context.getApplicationInfo().nativeLibraryDir, HELPER_BINARY).getPath(),
                listener,
                new Handler(Looper.getMainLooper())::post,
                ShizukuInputCapture::launchViaShizuku
        );
    }

    ShizukuInputCapture(String exePath, Listener listener, Dispatcher dispatcher, HelperLauncher launcher) {
        this.exePath = exePath;
        this.listener = listener;
        this.dispatcher = dispatcher;
        this.launcher = launcher;
    }

    private static HelperTransport launchViaShizuku(String exePath) throws Exception {
        IShizukuService service = IShizukuService.Stub.asInterface(Shizuku.getBinder());
        if (service == null) {
            throw new IllegalStateException("Shizuku binder unavailable");
        }
        IRemoteProcess proc = service.newProcess(new String[]{exePath}, null, null);
        InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(proc.getInputStream());
        OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(proc.getOutputStream());
        return new HelperTransport() {
            @Override
            public InputStream getInputStream() {
                return in;
            }

            @Override
            public OutputStream getOutputStream() {
                return out;
            }

            @Override
            public void destroy() {
                try {
                    proc.destroy();
                } catch (Exception ignored) {
                }
            }
        };
    }

    /** Call on main thread. Updates desired capture state and device mask. */
    public void setCapture(boolean capture, int mask) {
        if (destroyed) {
            return;
        }
        int effectiveMask = capture ? (mask & MASK_ALL) : 0;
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
            endSession();
        }
        reconcile();
    }

    /** Stops capture and releases all held keys/buttons without destroying the instance. */
    public void stop() {
        applyDesiredState(false, 0);
        closeHelper();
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
        if (destroyed) {
            return;
        }
        if (helper != null) {
            if (!helper.sendSession(activeSession, wantedMask)) {
                closeHelper();
            }
        } else if (wanted && !launching) {
            startHelper();
        }
    }

    private void startHelper() {
        launching = true;
        final int gen = ++launchGen;
        new Thread(() -> {
            Helper h = null;
            try {
                h = new Helper(launcher.launch(exePath));
            } catch (Throwable t) {
                LimeLog.warning("ShizukuInputCapture: failed to launch helper: " + t.getMessage());
            }
            final Helper started = h;
            dispatcher.post(() -> {
                if (gen == launchGen) {
                    launching = false;
                }
                if (started == null) {
                    return;
                }
                if (destroyed || gen != launchGen || helper != null) {
                    started.close();
                    return;
                }
                helper = started;
                new Thread(() -> readLoop(started), "sa-inputgrab").start();
                reconcile();
            });
        }, "sa-inputgrab-start").start();
    }

    private void readLoop(Helper h) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(h.transport.getInputStream(), StandardCharsets.US_ASCII))) {
            String line;
            while ((line = r.readLine()) != null) {
                processLineAsync(h, line);
            }
        } catch (IOException e) {
            LimeLog.warning("ShizukuInputCapture: helper stream ended: " + e.getMessage());
        } finally {
            h.close();
        }
        dispatcher.post(() -> {
            if (helper != h) {
                return;
            }
            helper = null;
            endSession();
        });
    }

    private void processLineAsync(Helper h, String line) {
        if (line.isEmpty()) {
            return;
        }
        char tag = line.charAt(0);
        if (tag == 's') {
            return;
        }
        if (tag == 'n') {
            String[] f = line.split(" ");
            if (f.length == 3) {
                try {
                    final int k = Integer.parseInt(f[1]);
                    final int m = Integer.parseInt(f[2]);
                    dispatcher.post(() -> {
                        if (helper != h) {
                            return;
                        }
                        updateGrabCounts(k, m);
                    });
                } catch (NumberFormatException ignored) {
                }
            }
            return;
        }
        // Event lines ("k", "b", "m", "w") require matching active session before posting.
        String[] f = line.split(" ");
        if (f.length != 4) {
            return;
        }
        try {
            final int sess = Integer.parseInt(f[1]);
            if (sess != activeSession) {
                return;
            }
            final int a = Integer.parseInt(f[2]);
            final int b = Integer.parseInt(f[3]);
            dispatcher.post(() -> deliverEvent(h, tag, sess, a, b));
        } catch (NumberFormatException ignored) {
        }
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

    private void handleKey(int evCode, boolean down) {
        if (evCode < 0) {
            return;
        }
        short androidKeyCode = EvdevTranslator.translateEvdevKeyCode((short) evCode);
        if (androidKeyCode == 0) {
            return;
        }
        if (!down && !pressedKeys.get(evCode)) {
            return;
        }
        // Built-in escape chords release EVIOCGRAB immediately and never reach Windows.
        if (down && (modifierState & ESCAPE_MODIFIERS) == ESCAPE_MODIFIERS) {
            if (androidKeyCode == KeyEvent.KEYCODE_Z) {
                releaseAndNotifyEscape(true);
                return;
            } else if (androidKeyCode == KeyEvent.KEYCODE_Q) {
                releaseAndNotifyEscape(false);
                return;
            }
        }
        if (down) {
            pressedKeys.set(evCode);
        } else {
            pressedKeys.clear(evCode);
        }
        recomputeModifierState();
        listener.onKeyEvent(androidKeyCode, down, modifierState);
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
            short ak = EvdevTranslator.translateEvdevKeyCode((short) evCode);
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
        wanted = false;
        wantedMask = 0;
        if (helper != null) {
            helper.sendSession(0, 0);
        }
        endSession();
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
            short ak = EvdevTranslator.translateEvdevKeyCode((short) evCode);
            pressedKeys.clear(evCode);
            recomputeModifierState();
            if (ak != 0) {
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

    private static final class Helper {
        final HelperTransport transport;
        private final AtomicBoolean closed = new AtomicBoolean();
        private int sentSession;
        private int sentMask;

        Helper(HelperTransport transport) {
            this.transport = transport;
        }

        boolean sendSession(int session, int mask) {
            int effMask = session != 0 ? mask : 0;
            if (session == sentSession && effMask == sentMask) {
                return true;
            }
            String cmd = session != 0 ? ("g " + session + " " + effMask + "\n") : "r\n";
            try {
                OutputStream out = transport.getOutputStream();
                out.write(cmd.getBytes(StandardCharsets.US_ASCII));
                out.flush();
                sentSession = session;
                sentMask = effMask;
                return true;
            } catch (IOException e) {
                LimeLog.warning("ShizukuInputCapture: helper write failed: " + e.getMessage());
                return false;
            }
        }

        void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            try {
                transport.getOutputStream().close();
            } catch (IOException ignored) {
            }
            transport.destroy();
        }
    }
}
