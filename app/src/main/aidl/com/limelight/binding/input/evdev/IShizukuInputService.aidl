package com.limelight.binding.input.evdev;

import android.os.ParcelFileDescriptor;

interface IShizukuInputService {
    void start(in ParcelFileDescriptor control, in ParcelFileDescriptor events) = 0;
    void destroy() = 16777114;
}
