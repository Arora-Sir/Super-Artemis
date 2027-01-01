// SPDX-License-Identifier: GPL-3.0-or-later

package com.limelight.binding.input.evdev;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

import com.limelight.BuildConfig;
import com.limelight.LimeLog;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import rikka.shizuku.Shizuku;

/**
 * Lazy-loaded isolation boundary for all rikka.shizuku.* and UserService references.
 *
 * <p>Callers MUST check {@code Build.VERSION.SDK_INT >= Build.VERSION_CODES.N} before referencing
 * this class so API 21-23 devices never trigger class verification against Shizuku API 23/24 AARs.
 */
public final class ShizukuBridge {
    private static final long BIND_TIMEOUT_SECONDS = 5;
    private static final String PROCESS_SUFFIX = "inputgrab";

    public interface PermissionCallback {
        void onResult(int requestCode, boolean granted);
    }

    public static final class ListenerRegistration {
        private final Shizuku.OnRequestPermissionResultListener permListener;
        private final Shizuku.OnBinderReceivedListener receivedListener;
        private final Shizuku.OnBinderDeadListener deadListener;

        ListenerRegistration(
                Shizuku.OnRequestPermissionResultListener permListener,
                Shizuku.OnBinderReceivedListener receivedListener,
                Shizuku.OnBinderDeadListener deadListener) {
            this.permListener = permListener;
            this.receivedListener = receivedListener;
            this.deadListener = deadListener;
        }
    }

    private ShizukuBridge() {
    }

    public static boolean isRunning() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean hasPermission() {
        try {
            return Shizuku.pingBinder()
                    && !Shizuku.isPreV11()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static int getServerUid() {
        try {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                return Shizuku.getUid();
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    public static void requestPermission(int requestCode) {
        try {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                Shizuku.requestPermission(requestCode);
            }
        } catch (Throwable t) {
            LimeLog.warning("ShizukuBridge: requestPermission failed: " + t.getMessage());
        }
    }

    public static ListenerRegistration addListeners(
            PermissionCallback permCallback,
            Runnable onBinderReceived,
            Runnable onBinderDead) {
        Shizuku.OnRequestPermissionResultListener pl = (requestCode, grantResult) ->
                permCallback.onResult(requestCode, grantResult == PackageManager.PERMISSION_GRANTED);
        Shizuku.OnBinderReceivedListener rl = onBinderReceived::run;
        Shizuku.OnBinderDeadListener dl = onBinderDead::run;
        try {
            Shizuku.addRequestPermissionResultListener(pl);
            Shizuku.addBinderReceivedListenerSticky(rl);
            Shizuku.addBinderDeadListener(dl);
        } catch (Throwable t) {
            LimeLog.warning("ShizukuBridge: addListeners failed: " + t.getMessage());
            return null;
        }
        return new ListenerRegistration(pl, rl, dl);
    }

    public static void removeListeners(ListenerRegistration reg) {
        if (reg == null) {
            return;
        }
        try {
            Shizuku.removeRequestPermissionResultListener(reg.permListener);
            Shizuku.removeBinderReceivedListener(reg.receivedListener);
            Shizuku.removeBinderDeadListener(reg.deadListener);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Binds {@link ShizukuInputGrabUserService} via the supported Shizuku UserService API and
     * launches libsa_inputgrab.so. Works for both ADB (uid=2000) and root (uid=0) Shizuku.
     */
    static ShizukuInputCapture.HelperTransport launchHelperViaUserService(
            Context context, String exePath, Runnable onBinderLost) throws Exception {
        final Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                new ComponentName(context.getPackageName(), ShizukuInputGrabUserService.class.getName()))
                .daemon(false)
                .processNameSuffix(PROCESS_SUFFIX)
                .debuggable(BuildConfig.DEBUG)
                .version(BuildConfig.VERSION_CODE);

        final CountDownLatch connected = new CountDownLatch(1);
        final AtomicReference<IInputGrabService> serviceRef = new AtomicReference<>();
        final AtomicBoolean tornDown = new AtomicBoolean();

        final ServiceConnection conn = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder binder) {
                if (binder != null && binder.pingBinder()) {
                    serviceRef.set(IInputGrabService.Stub.asInterface(binder));
                }
                connected.countDown();
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                serviceRef.set(null);
                connected.countDown();
                if (!tornDown.get() && onBinderLost != null) {
                    onBinderLost.run();
                }
            }
        };

        final Shizuku.OnBinderDeadListener deadListener = () -> {
            if (!tornDown.get() && onBinderLost != null) {
                onBinderLost.run();
            }
        };
        Shizuku.addBinderDeadListener(deadListener);
        Shizuku.bindUserService(args, conn);

        boolean bound;
        try {
            bound = connected.await(BIND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            safeCleanup(args, conn, deadListener, null);
            throw e;
        }

        final IInputGrabService service = serviceRef.get();
        if (!bound || service == null) {
            safeCleanup(args, conn, deadListener, service);
            throw new IllegalStateException("Shizuku UserService failed to bind within " + BIND_TIMEOUT_SECONDS + "s");
        }

        final ParcelFileDescriptor[] fds;
        try {
            fds = service.startHelper(exePath);
        } catch (Throwable t) {
            safeCleanup(args, conn, deadListener, service);
            throw new IOException("UserService startHelper failed: " + t.getMessage(), t);
        }
        if (fds == null || fds.length < 2 || fds[0] == null || fds[1] == null) {
            safeCleanup(args, conn, deadListener, service);
            throw new IOException("UserService returned invalid pipe descriptors");
        }

        final InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fds[0]);
        final OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(fds[1]);

        return new ShizukuInputCapture.HelperTransport() {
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
                if (!tornDown.compareAndSet(false, true)) {
                    return;
                }
                safeCleanup(args, conn, deadListener, service);
                try {
                    in.close();
                } catch (IOException ignored) {
                }
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
        };
    }

    private static void safeCleanup(
            Shizuku.UserServiceArgs args,
            ServiceConnection conn,
            Shizuku.OnBinderDeadListener deadListener,
            IInputGrabService service) {
        try {
            Shizuku.removeBinderDeadListener(deadListener);
        } catch (Throwable ignored) {
        }
        if (service != null) {
            try {
                service.stopHelper();
            } catch (RemoteException ignored) {
            }
        }
        try {
            Shizuku.unbindUserService(args, conn, true);
        } catch (Throwable ignored) {
        }
    }
}
