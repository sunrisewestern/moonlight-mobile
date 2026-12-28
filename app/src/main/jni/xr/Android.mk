# The immersive view for Meta Quest headsets, all of which are arm64
LOCAL_PATH := $(call my-dir)

ifeq ($(TARGET_ARCH_ABI),arm64-v8a)
# The folder comes from build.gradle
include $(CLEAR_VARS)
LOCAL_MODULE    := openxr_loader
LOCAL_SRC_FILES := $(OPENXR_DIR)/jni/arm64-v8a/libopenxr_loader.so
LOCAL_EXPORT_C_INCLUDES := $(OPENXR_DIR)/prefab/modules/headers/include
include $(PREBUILT_SHARED_LIBRARY)

include $(CLEAR_VARS)
LOCAL_MODULE    := thumblight-xr
LOCAL_SRC_FILES := xr.c
LOCAL_CFLAGS    := -Wall -Wextra -Wno-unused-parameter -Wno-missing-field-initializers
LOCAL_SHARED_LIBRARIES := openxr_loader
LOCAL_LDLIBS    := -llog -landroid -ljnigraphics -lEGL -lGLESv3
LOCAL_BRANCH_PROTECTION := standard
include $(BUILD_SHARED_LIBRARY)
endif
