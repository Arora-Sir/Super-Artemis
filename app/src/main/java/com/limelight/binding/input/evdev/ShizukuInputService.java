package com.limelight.binding.input.evdev;

import android.content.Context;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.Process;

import java.io.IOException;

public final class ShizukuInputService extends IShizukuInputService.Stub {
    static final int SHELL_UID = 2000;

    private final int clientUid;
    private boolean started;

    public ShizukuInputService(Context context) {
        if (Process.myUid() != SHELL_UID) {
            throw new SecurityException("Shizuku input capture requires ADB shell");
        }
        clientUid = context.getApplicationInfo().uid;
        System.loadLibrary("sa_inputgrab");
    }

    @Override
    public synchronized void start(ParcelFileDescriptor control, ParcelFileDescriptor events) {
        try {
            if (Binder.getCallingUid() != clientUid || started || control == null || events == null) {
                throw new SecurityException("Invalid input capture client or session");
            }
            started = true;
            int controlFd = control.detachFd();
            int eventFd = events.detachFd();
            new Thread(() -> {
                runCapture(controlFd, eventFd);
                Process.killProcess(Process.myPid());
            }, "sa-inputgrab-native").start();
        } finally {
            close(control);
            close(events);
        }
    }

    @Override
    public void destroy() {
        int caller = Binder.getCallingUid();
        if (caller == clientUid || caller == SHELL_UID) {
            Process.killProcess(Process.myPid());
        }
    }

    private static void close(ParcelFileDescriptor fd) {
        if (fd != null) {
            try {
                fd.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static native void runCapture(int controlFd, int eventFd);
}
