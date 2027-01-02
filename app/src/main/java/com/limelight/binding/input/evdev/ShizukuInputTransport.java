package com.limelight.binding.input.evdev;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import rikka.shizuku.Shizuku;

final class ShizukuInputTransport implements ShizukuInputCapture.HelperTransport {
    private final Shizuku.UserServiceArgs args;
    private final ServiceConnection connection;
    private final InputStream events;
    private final OutputStream control;

    static ShizukuInputTransport open(Context context) throws Exception {
        if (Shizuku.getUid() != ShizukuInputService.SHELL_UID) {
            throw new SecurityException("Shizuku input capture requires ADB shell");
        }

        Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                new ComponentName(context, ShizukuInputService.class))
                .tag("super-artemis-input-capture")
                .version(1)
                .processNameSuffix("input_capture")
                .daemon(false);
        CountDownLatch connected = new CountDownLatch(1);
        AtomicReference<IBinder> binder = new AtomicReference<>();
        ServiceConnection connection = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                binder.set(service);
                connected.countDown();
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                connected.countDown();
            }
        };

        ParcelFileDescriptor[] controlPipe = null;
        ParcelFileDescriptor[] eventPipe = null;
        boolean opened = false;
        try {
            Shizuku.bindUserService(args, connection);
            if (!connected.await(4, TimeUnit.SECONDS) || binder.get() == null) {
                throw new IOException("Shizuku input service did not connect");
            }

            controlPipe = ParcelFileDescriptor.createPipe();
            eventPipe = ParcelFileDescriptor.createPipe();
            IShizukuInputService.Stub.asInterface(binder.get()).start(controlPipe[0], eventPipe[1]);
            ShizukuInputTransport transport = new ShizukuInputTransport(args, connection,
                    new ParcelFileDescriptor.AutoCloseInputStream(eventPipe[0]),
                    new ParcelFileDescriptor.AutoCloseOutputStream(controlPipe[1]));
            opened = true;
            return transport;
        } finally {
            if (controlPipe != null) {
                close(controlPipe[0]);
                if (!opened) close(controlPipe[1]);
            }
            if (eventPipe != null) {
                close(eventPipe[1]);
                if (!opened) close(eventPipe[0]);
            }
            if (!opened) unbind(args, connection);
        }
    }

    private ShizukuInputTransport(Shizuku.UserServiceArgs args, ServiceConnection connection,
                                  InputStream events, OutputStream control) {
        this.args = args;
        this.connection = connection;
        this.events = events;
        this.control = control;
    }

    @Override
    public InputStream getInputStream() {
        return events;
    }

    @Override
    public OutputStream getOutputStream() {
        return control;
    }

    @Override
    public void destroy() {
        close(events);
        unbind(args, connection);
    }

    private static void unbind(Shizuku.UserServiceArgs args, ServiceConnection connection) {
        try {
            Shizuku.unbindUserService(args, connection, true);
        } catch (RuntimeException ignored) {
        }
    }

    private static void close(java.io.Closeable fd) {
        try {
            fd.close();
        } catch (IOException ignored) {
        }
    }
}
