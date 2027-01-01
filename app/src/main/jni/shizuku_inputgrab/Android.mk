# Android.mk for Super Artemis Shizuku input grabber (libsa_inputgrab.so)
LOCAL_PATH := $(call my-dir)

# Build for both nonRoot and root flavors so Shizuku EVIOCGRAB works in nonRoot_game.
include $(CLEAR_VARS)
LOCAL_MODULE    := sa_inputgrab
LOCAL_SRC_FILES := inputgrab.c

# Package executable with libXXX.so naming so Android unpacks it into nativeLibraryDir.
LOCAL_BUILD_SCRIPT := BUILD_EXECUTABLE
LOCAL_MAKEFILE     := $(local-makefile)

$(call check-defined-LOCAL_MODULE,$(LOCAL_BUILD_SCRIPT))
$(call check-LOCAL_MODULE,$(LOCAL_MAKEFILE))
$(call check-LOCAL_MODULE_FILENAME)

my := TARGET_

$(call handle-module-filename,lib,$(TARGET_SONAME_EXTENSION))
$(call handle-module-built)

LOCAL_MODULE_CLASS := EXECUTABLE
include $(BUILD_SYSTEM)/build-module.mk
