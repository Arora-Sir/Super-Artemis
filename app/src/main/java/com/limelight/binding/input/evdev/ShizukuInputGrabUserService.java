// SPDX-License-Identifier: GPL-3.0-or-later

package com.limelight.binding.input.evdev;

import android.os.Build;
import android.os.ParcelFileDescriptor;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Shizuku UserService running inside Shizuku's privileged process to spawn and manage
 * libsa_inputgrab.so without relying on the deprecated IShizukuService.newProcess() API.
 *
 * <p>Supports both standard ADB-backed Shizuku (uid=2000) and root-backed Shizuku (uid=0).
 * When the client closes its stdin pipe end (including on app crash or force-stop), the
 * pump thread closes the helper's stdin and tears down the native process immediately so
 * the kernel releases all EVIOCGRAB holds.
 */
public class ShizukuInputGrabUserService extends IInputGrabService.Stub {

    private Process process;

    public ShizukuInputGrabUserService() {
    }

    @Override
    public int getUid() {
        return android.os.Process.myUid();
    }

    @Override
    public synchronized ParcelFileDescriptor[] startHelper(String exePath) {
        stopHelper();
        try {
            Process p = new ProcessBuilder(exePath).start();
            process = p;

            ParcelFileDescriptor[] outPipe = ParcelFileDescriptor.createPipe();
            ParcelFileDescriptor[] inPipe = ParcelFileDescriptor.createPipe();

            final InputStream procOut = p.getInputStream();
            final OutputStream procIn = p.getOutputStream();
            final ParcelFileDescriptor outWrite = outPipe[1];
            final ParcelFileDescriptor inRead = inPipe[0];

            // Helper stdout -> client read end.
            Thread stdoutPump = new Thread(() -> {
                byte[] buf = new byte[4096];
                try (OutputStream clientOut = new ParcelFileDescriptor.AutoCloseOutputStream(outWrite)) {
                    int n;
                    while ((n = procOut.read(buf)) >= 0) {
                        if (n > 0) {
                            clientOut.write(buf, 0, n);
                            clientOut.flush();
                        }
                    }
                } catch (IOException ignored) {
                } finally {
                    terminateProcess(p);
                }
            }, "sa-usersvc-out");
            stdoutPump.setDaemon(true);
            stdoutPump.start();

            // Client write end -> helper stdin. EOF here immediately terminates the helper.
            Thread stdinPump = new Thread(() -> {
                byte[] buf = new byte[1024];
                try (InputStream clientIn = new ParcelFileDescriptor.AutoCloseInputStream(inRead)) {
                    int n;
                    while ((n = clientIn.read(buf)) >= 0) {
                        if (n > 0) {
                            procIn.write(buf, 0, n);
                            procIn.flush();
                        }
                    }
                } catch (IOException ignored) {
                } finally {
                    try {
                        procIn.close();
                    } catch (IOException ignored) {
                    }
                    terminateProcess(p);
                }
            }, "sa-usersvc-in");
            stdinPump.setDaemon(true);
            stdinPump.start();

            return new ParcelFileDescriptor[]{outPipe[0], inPipe[1]};
        } catch (IOException e) {
            stopHelper();
            throw new IllegalStateException("Failed to start " + exePath + ": " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized void stopHelper() {
        Process p = process;
        process = null;
        if (p != null) {
            terminateProcess(p);
        }
    }

    @Override
    public void destroy() {
        stopHelper();
        System.exit(0);
    }

    private static void terminateProcess(Process p) {
        try {
            p.getOutputStream().close();
        } catch (IOException ignored) {
        }
        try {
            p.getInputStream().close();
        } catch (IOException ignored) {
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                p.destroyForcibly();
            } else {
                p.destroy();
            }
        } catch (Throwable ignored) {
        }
    }
}
