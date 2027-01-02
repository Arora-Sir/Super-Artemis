package com.limelight.binding.input.evdev;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public final class ShizukuSmokeInstrumentation extends Instrumentation {
    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        try {
            Context target = getTargetContext();
            int providerEnabled = target.getResources().getIdentifier(
                    "shizuku_provider_enabled", "bool", target.getPackageName());
            if (providerEnabled == 0 || target.getResources().getBoolean(providerEnabled)
                    != ShizukuInputCapture.isSupported()) {
                throw new AssertionError("Provider availability does not match the API level");
            }
            long deadline = SystemClock.elapsedRealtime() + 6000;
            while (!ShizukuInputCapture.hasPermission() && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(100);
            }
            if (!ShizukuInputCapture.hasPermission()) {
                throw new AssertionError("The emulator needs a running ADB Shizuku server and app permission");
            }

            ShizukuInputTransport transport = ShizukuInputTransport.open(getTargetContext());
            try {
                FutureTask<Void> test = new FutureTask<>(() -> {
                    BufferedReader events = new BufferedReader(new InputStreamReader(
                            transport.getInputStream(), StandardCharsets.US_ASCII));
                    transport.getOutputStream().write("g 1 1\n".getBytes(StandardCharsets.US_ASCII));
                    String line;
                    boolean challenged = false;
                    while ((line = events.readLine()) != null) {
                        if (line.equals("p 1 1")) challenged = true;
                    }
                    if (!challenged) throw new AssertionError("The shell helper never sent a challenge");
                    return null;
                });
                new Thread(test, "shizuku-emulator-lease-test").start();
                test.get(5, TimeUnit.SECONDS);
                result.putString("stream", "\nPASS shell UserService, JNI load, challenge and lease expiry\n");
            } finally {
                transport.getOutputStream().close();
                transport.destroy();
            }
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("stream", "\nFAIL " + error + "\n");
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
