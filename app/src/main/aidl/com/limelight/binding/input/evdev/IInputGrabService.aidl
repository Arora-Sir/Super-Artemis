// SPDX-License-Identifier: GPL-3.0-or-later

package com.limelight.binding.input.evdev;

import android.os.ParcelFileDescriptor;

interface IInputGrabService {
    void destroy() = 16777114;
    int getUid() = 1;
    ParcelFileDescriptor[] startHelper(String exePath) = 2;
    void stopHelper() = 3;
}
