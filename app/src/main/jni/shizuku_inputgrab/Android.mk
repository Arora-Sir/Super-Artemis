LOCAL_PATH := $(call my-dir)

ifneq ($(PRODUCT_FLAVOR),root)
include $(CLEAR_VARS)
LOCAL_MODULE := sa_inputgrab
LOCAL_SRC_FILES := inputgrab.c
include $(BUILD_SHARED_LIBRARY)
endif
