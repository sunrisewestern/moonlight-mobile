/*
 * The calls to OpenXR behind com.limelight.xr.XrNative. All of them come from the same thread.
 *
 * The headset shows two flat pictures: the stream, which the video decoder draws directly on a surface
 * of the headset, and a panel with text, which is copied from a bitmap. OpenGL is only here for that copy
 * and because a session needs a graphics API.
 */
#include <jni.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include <android/bitmap.h>
#include <android/log.h>
#include <EGL/egl.h>
#include <GLES3/gl3.h>

#define XR_USE_PLATFORM_ANDROID
#define XR_USE_GRAPHICS_API_OPENGL_ES
#include <openxr/openxr.h>
#include <openxr/openxr_platform.h>
#include <openxr/openxr_reflection.h>

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "thumblight-xr", __VA_ARGS__)
#define LOG_ERROR(...) __android_log_print(ANDROID_LOG_ERROR, "thumblight-xr", __VA_ARGS__)

#define COUNT(array) (sizeof(array) / sizeof((array)[0]))

/* The same as in XrDriver.java */
enum { RUNNING = 1, FOCUSED = 2, STOPPING = 4, ENDED = 8, RECENTRED = 16 };

/* The same as in TouchState.java */
enum { HEAD_KNOWN = 15, HEAD = 16, STATE_SIZE = 23 };

/* The same as in Placement.java */
enum { LAYER_VISIBLE, LAYER_POSITION, LAYER_ORIENTATION = 4, LAYER_WIDTH = 8, LAYER_HEIGHT, LAYER_SIZE, LAYERS = 2 };

/* A vibration has to be renewed before it ends */
#define RUMBLE_NS 300000000LL
#define RUMBLE_RENEW_NS 100000000LL
/* Between two looks at the events while the headset shows nothing */
#define IDLE_US 10000

/* The buttons of the Touch controllers. The index is that in TouchState.java, sticks also use the next one. */
static const struct {
    const char *name;
    XrActionType type;
    const char *path;
    int index;
} CONTROLS[] = {
    {"left_stick", XR_ACTION_TYPE_VECTOR2F_INPUT, "/user/hand/left/input/thumbstick", 0},
    {"right_stick", XR_ACTION_TYPE_VECTOR2F_INPUT, "/user/hand/right/input/thumbstick", 2},
    {"left_trigger", XR_ACTION_TYPE_FLOAT_INPUT, "/user/hand/left/input/trigger/value", 4},
    {"right_trigger", XR_ACTION_TYPE_FLOAT_INPUT, "/user/hand/right/input/trigger/value", 5},
    {"left_grip", XR_ACTION_TYPE_FLOAT_INPUT, "/user/hand/left/input/squeeze/value", 6},
    {"right_grip", XR_ACTION_TYPE_FLOAT_INPUT, "/user/hand/right/input/squeeze/value", 7},
    {"a", XR_ACTION_TYPE_BOOLEAN_INPUT, "/user/hand/right/input/a/click", 8},
    {"b", XR_ACTION_TYPE_BOOLEAN_INPUT, "/user/hand/right/input/b/click", 9},
    {"x", XR_ACTION_TYPE_BOOLEAN_INPUT, "/user/hand/left/input/x/click", 10},
    {"y", XR_ACTION_TYPE_BOOLEAN_INPUT, "/user/hand/left/input/y/click", 11},
    {"menu", XR_ACTION_TYPE_BOOLEAN_INPUT, "/user/hand/left/input/menu/click", 12},
    {"left_stick_click", XR_ACTION_TYPE_BOOLEAN_INPUT, "/user/hand/left/input/thumbstick/click", 13},
    {"right_stick_click", XR_ACTION_TYPE_BOOLEAN_INPUT, "/user/hand/right/input/thumbstick/click", 14},
};

static const struct {
    const char *name;
    const char *path;
} RUMBLES[] = {
    {"left_rumble", "/user/hand/left/output/haptic"},
    {"right_rumble", "/user/hand/right/output/haptic"},
};

typedef struct {
    XrAction action;
    float strength;
    XrTime renewed;
} Rumble;

typedef struct {
    char error[256];
    jobject activity;

    EGLDisplay display;
    EGLConfig config;
    EGLContext context;
    EGLSurface pbuffer;

    XrInstance instance;
    XrSystemId system;
    XrSession session;
    XrSpace room;
    XrSpace head;
    XrActionSet actions;
    XrAction controls[COUNT(CONTROLS)];
    Rumble rumbles[COUNT(RUMBLES)];

    XrSwapchain stream;
    XrExtent2Di streamSize;
    XrSwapchain panel;
    XrExtent2Di panelSize;
    XrSwapchainImageOpenGLESKHR *panelImages;
    /* Whether the panel has a picture yet */
    int panelDrawn;

    int hasRefreshRates;
    int canFlip;
    XrSessionState state;
    /* Between xrBeginSession and xrEndSession */
    int begun;
    int ended;
    /* When the new centre counts, or 0 */
    XrTime recentred;
    /* Failures of frames are only logged when they change */
    XrResult frameResult;
} Xr;

static const char *resultName(XrResult result) {
    switch (result) {
#define RESULT_CASE(name, value) case name: return #name;
        XR_LIST_ENUM_XrResult(RESULT_CASE)
#undef RESULT_CASE
        default: return "unknown result";
    }
}

/* Keeps the first failure, which is the one to tell the user. Returns whether the call was successful. */
static int check(Xr *xr, XrResult result, const char *call) {
    if (XR_SUCCEEDED(result)) {
        return 1;
    }
    LOG_ERROR("%s: %s (%d)", call, resultName(result), result);
    if (!xr->error[0]) {
        snprintf(xr->error, sizeof(xr->error), "%s: %s", call, resultName(result));
    }
    return 0;
}

static int fail(Xr *xr, const char *reason) {
    LOG_ERROR("%s", reason);
    if (!xr->error[0]) {
        snprintf(xr->error, sizeof(xr->error), "%s", reason);
    }
    return 0;
}

static int createGraphics(Xr *xr) {
    static const EGLint CONFIG[] = {EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
                                    EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_NONE};
    static const EGLint CONTEXT[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    static const EGLint PBUFFER[] = {EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE};
    EGLint count = 0;
    xr->display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (!eglInitialize(xr->display, NULL, NULL)
            || !eglChooseConfig(xr->display, CONFIG, &xr->config, 1, &count) || count < 1) {
        return fail(xr, "EGL: no configuration");
    }
    xr->context = eglCreateContext(xr->display, xr->config, EGL_NO_CONTEXT, CONTEXT);
    xr->pbuffer = eglCreatePbufferSurface(xr->display, xr->config, PBUFFER);
    if (xr->context == EGL_NO_CONTEXT || xr->pbuffer == EGL_NO_SURFACE
            || !eglMakeCurrent(xr->display, xr->pbuffer, xr->pbuffer, xr->context)) {
        return fail(xr, "EGL: no context");
    }
    return 1;
}

static int hasExtension(const XrExtensionProperties *extensions, uint32_t count, const char *name) {
    for (uint32_t i = 0; i < count; i++) {
        if (!strcmp(extensions[i].extensionName, name)) {
            return 1;
        }
    }
    return 0;
}

/* The loader keeps the pointer, so this one is never freed */
static jobject application;

static int createInstance(Xr *xr, JavaVM *vm) {
    PFN_xrInitializeLoaderKHR initializeLoader = NULL;
    xrGetInstanceProcAddr(XR_NULL_HANDLE, "xrInitializeLoaderKHR", (PFN_xrVoidFunction *) &initializeLoader);
    if (!initializeLoader) {
        return fail(xr, "xrInitializeLoaderKHR is missing");
    }
    XrLoaderInitInfoAndroidKHR loader = {XR_TYPE_LOADER_INIT_INFO_ANDROID_KHR};
    loader.applicationVM = vm;
    loader.applicationContext = application;
    if (!check(xr, initializeLoader((XrLoaderInitInfoBaseHeaderKHR *) &loader), "xrInitializeLoaderKHR")) {
        return 0;
    }

    uint32_t count = 0;
    if (!check(xr, xrEnumerateInstanceExtensionProperties(NULL, 0, &count, NULL), "xrEnumerateInstanceExtensionProperties")) {
        return 0;
    }
    XrExtensionProperties *offered = calloc(count + 1, sizeof(*offered));
    if (!offered) {
        return fail(xr, "out of memory");
    }
    for (uint32_t i = 0; i < count; i++) {
        offered[i].type = XR_TYPE_EXTENSION_PROPERTIES;
    }
    XrResult listed = xrEnumerateInstanceExtensionProperties(NULL, count, &count, offered);

    const char *extensions[5] = {XR_KHR_ANDROID_CREATE_INSTANCE_EXTENSION_NAME, XR_KHR_OPENGL_ES_ENABLE_EXTENSION_NAME,
                                 XR_KHR_ANDROID_SURFACE_SWAPCHAIN_EXTENSION_NAME};
    uint32_t used = 3;
    const char *missing = NULL;
    if (XR_SUCCEEDED(listed)) {
        for (uint32_t i = 0; i < used; i++) {
            if (!hasExtension(offered, count, extensions[i])) {
                missing = extensions[i];
            }
        }
        if (hasExtension(offered, count, XR_FB_DISPLAY_REFRESH_RATE_EXTENSION_NAME)) {
            xr->hasRefreshRates = 1;
            extensions[used++] = XR_FB_DISPLAY_REFRESH_RATE_EXTENSION_NAME;
        }
        if (hasExtension(offered, count, XR_FB_COMPOSITION_LAYER_IMAGE_LAYOUT_EXTENSION_NAME)) {
            xr->canFlip = 1;
            extensions[used++] = XR_FB_COMPOSITION_LAYER_IMAGE_LAYOUT_EXTENSION_NAME;
        } else {
            LOG_ERROR("the headset cannot flip the stream");
        }
    }
    free(offered);
    if (!check(xr, listed, "xrEnumerateInstanceExtensionProperties")) {
        return 0;
    }
    if (missing) {
        char reason[160];
        snprintf(reason, sizeof(reason), "%s is missing", missing);
        return fail(xr, reason);
    }

    XrInstanceCreateInfoAndroidKHR android = {XR_TYPE_INSTANCE_CREATE_INFO_ANDROID_KHR};
    android.applicationVM = vm;
    android.applicationActivity = xr->activity;
    XrInstanceCreateInfo info = {XR_TYPE_INSTANCE_CREATE_INFO, &android};
    strcpy(info.applicationInfo.applicationName, "Thumblight");
    info.applicationInfo.applicationVersion = 1;
    info.applicationInfo.apiVersion = XR_API_VERSION_1_0;
    info.enabledExtensionCount = used;
    info.enabledExtensionNames = extensions;
    if (!check(xr, xrCreateInstance(&info, &xr->instance), "xrCreateInstance")) {
        return 0;
    }
    XrInstanceProperties properties = {XR_TYPE_INSTANCE_PROPERTIES};
    if (XR_SUCCEEDED(xrGetInstanceProperties(xr->instance, &properties))) {
        LOG("runtime %s %u.%u.%u", properties.runtimeName, (unsigned) XR_VERSION_MAJOR(properties.runtimeVersion),
            (unsigned) XR_VERSION_MINOR(properties.runtimeVersion), (unsigned) XR_VERSION_PATCH(properties.runtimeVersion));
    }
    XrSystemGetInfo system = {XR_TYPE_SYSTEM_GET_INFO};
    system.formFactor = XR_FORM_FACTOR_HEAD_MOUNTED_DISPLAY;
    return check(xr, xrGetSystem(xr->instance, &system, &xr->system), "xrGetSystem");
}

static int createSession(Xr *xr) {
    /* This has to be asked before a session is created */
    PFN_xrGetOpenGLESGraphicsRequirementsKHR getRequirements = NULL;
    XrGraphicsRequirementsOpenGLESKHR requirements = {XR_TYPE_GRAPHICS_REQUIREMENTS_OPENGL_ES_KHR};
    if (!check(xr, xrGetInstanceProcAddr(xr->instance, "xrGetOpenGLESGraphicsRequirementsKHR",
                                         (PFN_xrVoidFunction *) &getRequirements), "xrGetInstanceProcAddr")
            || !check(xr, getRequirements(xr->instance, xr->system, &requirements), "xrGetOpenGLESGraphicsRequirementsKHR")) {
        return 0;
    }

    XrGraphicsBindingOpenGLESAndroidKHR graphics = {XR_TYPE_GRAPHICS_BINDING_OPENGL_ES_ANDROID_KHR};
    graphics.display = xr->display;
    graphics.config = xr->config;
    graphics.context = xr->context;
    XrSessionCreateInfo info = {XR_TYPE_SESSION_CREATE_INFO, &graphics};
    info.systemId = xr->system;
    if (!check(xr, xrCreateSession(xr->instance, &info, &xr->session), "xrCreateSession")) {
        return 0;
    }

    XrReferenceSpaceCreateInfo space = {XR_TYPE_REFERENCE_SPACE_CREATE_INFO};
    space.poseInReferenceSpace.orientation.w = 1;
    space.referenceSpaceType = XR_REFERENCE_SPACE_TYPE_LOCAL;
    if (!check(xr, xrCreateReferenceSpace(xr->session, &space, &xr->room), "xrCreateReferenceSpace")) {
        return 0;
    }
    space.referenceSpaceType = XR_REFERENCE_SPACE_TYPE_VIEW;
    return check(xr, xrCreateReferenceSpace(xr->session, &space, &xr->head), "xrCreateReferenceSpace");
}

static int createAction(Xr *xr, const char *name, XrActionType type, const char *path,
                        XrAction *action, XrActionSuggestedBinding *binding) {
    XrActionCreateInfo info = {XR_TYPE_ACTION_CREATE_INFO};
    strcpy(info.actionName, name);
    strcpy(info.localizedActionName, name);
    info.actionType = type;
    if (!check(xr, xrCreateAction(xr->actions, &info, action), "xrCreateAction")) {
        return 0;
    }
    binding->action = *action;
    return check(xr, xrStringToPath(xr->instance, path, &binding->binding), "xrStringToPath");
}

static int createActions(Xr *xr) {
    XrActionSetCreateInfo set = {XR_TYPE_ACTION_SET_CREATE_INFO};
    strcpy(set.actionSetName, "gamepad");
    strcpy(set.localizedActionSetName, "Gamepad");
    if (!check(xr, xrCreateActionSet(xr->instance, &set, &xr->actions), "xrCreateActionSet")) {
        return 0;
    }
    XrActionSuggestedBinding bindings[COUNT(CONTROLS) + COUNT(RUMBLES)];
    uint32_t count = 0;
    for (size_t i = 0; i < COUNT(CONTROLS); i++) {
        if (!createAction(xr, CONTROLS[i].name, CONTROLS[i].type, CONTROLS[i].path, &xr->controls[i], &bindings[count++])) {
            return 0;
        }
    }
    for (size_t i = 0; i < COUNT(RUMBLES); i++) {
        if (!createAction(xr, RUMBLES[i].name, XR_ACTION_TYPE_VIBRATION_OUTPUT, RUMBLES[i].path,
                          &xr->rumbles[i].action, &bindings[count++])) {
            return 0;
        }
    }
    /* Newer controllers understand this profile as well */
    XrInteractionProfileSuggestedBinding profile = {XR_TYPE_INTERACTION_PROFILE_SUGGESTED_BINDING};
    xrStringToPath(xr->instance, "/interaction_profiles/oculus/touch_controller", &profile.interactionProfile);
    profile.countSuggestedBindings = count;
    profile.suggestedBindings = bindings;
    if (!check(xr, xrSuggestInteractionProfileBindings(xr->instance, &profile), "xrSuggestInteractionProfileBindings")) {
        return 0;
    }
    XrSessionActionSetsAttachInfo attach = {XR_TYPE_SESSION_ACTION_SETS_ATTACH_INFO};
    attach.countActionSets = 1;
    attach.actionSets = &xr->actions;
    return check(xr, xrAttachSessionActionSets(xr->session, &attach), "xrAttachSessionActionSets");
}

/*
 * The decoder draws on this surface, and the headset takes the newest picture from it. A stream of another
 * size replaces it.
 */
static jobject createStream(Xr *xr, int width, int height) {
    if (xr->stream) {
        check(xr, xrDestroySwapchain(xr->stream), "xrDestroySwapchain");
        xr->stream = XR_NULL_HANDLE;
    }
    PFN_xrCreateSwapchainAndroidSurfaceKHR createSwapchain = NULL;
    if (!check(xr, xrGetInstanceProcAddr(xr->instance, "xrCreateSwapchainAndroidSurfaceKHR",
                                         (PFN_xrVoidFunction *) &createSwapchain), "xrGetInstanceProcAddr")) {
        return NULL;
    }
    /* Everything else has to be 0 for a surface */
    XrSwapchainCreateInfo info = {XR_TYPE_SWAPCHAIN_CREATE_INFO};
    info.usageFlags = XR_SWAPCHAIN_USAGE_SAMPLED_BIT | XR_SWAPCHAIN_USAGE_COLOR_ATTACHMENT_BIT;
    info.width = width;
    info.height = height;
    jobject surface = NULL;
    if (!check(xr, createSwapchain(xr->session, &info, &xr->stream, &surface), "xrCreateSwapchainAndroidSurfaceKHR")) {
        return NULL;
    }
    if (!surface) {
        fail(xr, "xrCreateSwapchainAndroidSurfaceKHR: no surface");
    }
    xr->streamSize = (XrExtent2Di) {width, height};
    return surface;
}

static int createPanel(Xr *xr, int width, int height) {
    XrSwapchainCreateInfo info = {XR_TYPE_SWAPCHAIN_CREATE_INFO};
    info.usageFlags = XR_SWAPCHAIN_USAGE_SAMPLED_BIT | XR_SWAPCHAIN_USAGE_COLOR_ATTACHMENT_BIT | XR_SWAPCHAIN_USAGE_TRANSFER_DST_BIT;
    info.format = GL_SRGB8_ALPHA8;
    info.sampleCount = 1;
    info.width = width;
    info.height = height;
    info.faceCount = 1;
    info.arraySize = 1;
    info.mipCount = 1;
    if (!check(xr, xrCreateSwapchain(xr->session, &info, &xr->panel), "xrCreateSwapchain")) {
        return 0;
    }
    uint32_t count = 0;
    if (!check(xr, xrEnumerateSwapchainImages(xr->panel, 0, &count, NULL), "xrEnumerateSwapchainImages")) {
        return 0;
    }
    xr->panelImages = calloc(count, sizeof(*xr->panelImages));
    if (!xr->panelImages) {
        return fail(xr, "out of memory");
    }
    for (uint32_t i = 0; i < count; i++) {
        xr->panelImages[i].type = XR_TYPE_SWAPCHAIN_IMAGE_OPENGL_ES_KHR;
    }
    xr->panelSize = (XrExtent2Di) {width, height};
    return check(xr, xrEnumerateSwapchainImages(xr->panel, count, &count, (XrSwapchainImageBaseHeader *) xr->panelImages),
                 "xrEnumerateSwapchainImages");
}

/* Copies the picture to the next image of the panel. Rows start at the bottom in OpenGL. */
static void copyToPanel(Xr *xr, const unsigned char *pixels, uint32_t stride) {
    int width = xr->panelSize.width;
    int height = xr->panelSize.height;
    unsigned char *flipped = malloc((size_t) width * height * 4);
    if (!flipped) {
        return;
    }
    for (int row = 0; row < height; row++) {
        memcpy(flipped + (size_t) (height - 1 - row) * width * 4, pixels + (size_t) row * stride, (size_t) width * 4);
    }
    uint32_t image = 0;
    if (check(xr, xrAcquireSwapchainImage(xr->panel, NULL, &image), "xrAcquireSwapchainImage")) {
        XrSwapchainImageWaitInfo wait = {XR_TYPE_SWAPCHAIN_IMAGE_WAIT_INFO};
        wait.timeout = XR_INFINITE_DURATION;
        if (check(xr, xrWaitSwapchainImage(xr->panel, &wait), "xrWaitSwapchainImage")) {
            glBindTexture(GL_TEXTURE_2D, xr->panelImages[image].image);
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, flipped);
            glBindTexture(GL_TEXTURE_2D, 0);
            glFlush();
            GLenum error = glGetError();
            if (error != GL_NO_ERROR) {
                LOG_ERROR("the panel could not be drawn: 0x%x", error);
            }
            if (check(xr, xrReleaseSwapchainImage(xr->panel, NULL), "xrReleaseSwapchainImage")) {
                xr->panelDrawn = 1;
            }
        }
    }
    free(flipped);
}

static void beginSession(Xr *xr) {
    XrSessionBeginInfo info = {XR_TYPE_SESSION_BEGIN_INFO};
    info.primaryViewConfigurationType = XR_VIEW_CONFIGURATION_TYPE_PRIMARY_STEREO;
    if (check(xr, xrBeginSession(xr->session, &info), "xrBeginSession")) {
        xr->begun = 1;
    } else {
        xr->ended = 1;
    }
}

static void readEvents(Xr *xr) {
    XrEventDataBuffer event = {XR_TYPE_EVENT_DATA_BUFFER};
    while (xrPollEvent(xr->instance, &event) == XR_SUCCESS) {
        if (event.type == XR_TYPE_EVENT_DATA_SESSION_STATE_CHANGED) {
            xr->state = ((const XrEventDataSessionStateChanged *) &event)->state;
            LOG("session state %d", xr->state);
            if (xr->state == XR_SESSION_STATE_READY && !xr->begun) {
                beginSession(xr);
            } else if (xr->state == XR_SESSION_STATE_EXITING || xr->state == XR_SESSION_STATE_LOSS_PENDING) {
                xr->ended = 1;
            }
        } else if (event.type == XR_TYPE_EVENT_DATA_INSTANCE_LOSS_PENDING) {
            xr->ended = 1;
        } else if (event.type == XR_TYPE_EVENT_DATA_REFERENCE_SPACE_CHANGE_PENDING) {
            const XrEventDataReferenceSpaceChangePending *change = (const XrEventDataReferenceSpaceChangePending *) &event;
            if (change->referenceSpaceType == XR_REFERENCE_SPACE_TYPE_LOCAL) {
                xr->recentred = change->changeTime > 0 ? change->changeTime : 1;
            }
        }
        event = (XrEventDataBuffer) {XR_TYPE_EVENT_DATA_BUFFER};
    }
}

static void readControls(Xr *xr, float *state) {
    XrActiveActionSet active = {xr->actions, XR_NULL_PATH};
    XrActionsSyncInfo sync = {XR_TYPE_ACTIONS_SYNC_INFO};
    sync.countActiveActionSets = 1;
    sync.activeActionSets = &active;
    if (xrSyncActions(xr->session, &sync) != XR_SUCCESS) {
        return; /* also when the session is not focused any more */
    }
    for (size_t i = 0; i < COUNT(CONTROLS); i++) {
        float *value = state + CONTROLS[i].index;
        XrActionStateGetInfo info = {XR_TYPE_ACTION_STATE_GET_INFO};
        info.action = xr->controls[i];
        if (CONTROLS[i].type == XR_ACTION_TYPE_VECTOR2F_INPUT) {
            XrActionStateVector2f stick = {XR_TYPE_ACTION_STATE_VECTOR2F};
            if (XR_SUCCEEDED(xrGetActionStateVector2f(xr->session, &info, &stick)) && stick.isActive) {
                value[0] = stick.currentState.x;
                value[1] = stick.currentState.y;
            }
        } else if (CONTROLS[i].type == XR_ACTION_TYPE_FLOAT_INPUT) {
            XrActionStateFloat trigger = {XR_TYPE_ACTION_STATE_FLOAT};
            if (XR_SUCCEEDED(xrGetActionStateFloat(xr->session, &info, &trigger)) && trigger.isActive) {
                *value = trigger.currentState;
            }
        } else {
            XrActionStateBoolean button = {XR_TYPE_ACTION_STATE_BOOLEAN};
            if (XR_SUCCEEDED(xrGetActionStateBoolean(xr->session, &info, &button)) && button.isActive) {
                *value = button.currentState ? 1 : 0;
            }
        }
    }
}

static void readHead(Xr *xr, XrTime time, float *state) {
    XrSpaceLocation location = {XR_TYPE_SPACE_LOCATION};
    const XrSpaceLocationFlags known = XR_SPACE_LOCATION_POSITION_VALID_BIT | XR_SPACE_LOCATION_ORIENTATION_VALID_BIT;
    if (XR_SUCCEEDED(xrLocateSpace(xr->head, xr->room, time, &location)) && (location.locationFlags & known) == known) {
        state[HEAD_KNOWN] = 1;
        memcpy(state + HEAD, &location.pose.position, 3 * sizeof(float));
        memcpy(state + HEAD + 3, &location.pose.orientation, 4 * sizeof(float));
    }
}

static void vibrate(Xr *xr, Rumble *rumble, float strength, XrTime now) {
    XrHapticActionInfo info = {XR_TYPE_HAPTIC_ACTION_INFO};
    info.action = rumble->action;
    if (strength <= 0) {
        if (rumble->strength > 0) {
            xrStopHapticFeedback(xr->session, &info);
        }
    } else if (strength != rumble->strength || now - rumble->renewed > RUMBLE_RENEW_NS) {
        XrHapticVibration vibration = {XR_TYPE_HAPTIC_VIBRATION};
        vibration.duration = RUMBLE_NS;
        vibration.frequency = XR_FREQUENCY_UNSPECIFIED;
        vibration.amplitude = fminf(strength, 1);
        xrApplyHapticFeedback(xr->session, &info, (const XrHapticBaseHeader *) &vibration);
        rumble->renewed = now;
    }
    rumble->strength = strength;
}

/* Describes one picture. Returns whether it can be seen. */
static int describeLayer(const Xr *xr, const float *numbers, int isPanel, XrCompositionLayerQuad *quad) {
    if (numbers[LAYER_VISIBLE] == 0 || (isPanel ? !xr->panelDrawn : !xr->stream)) {
        return 0;
    }
    *quad = (XrCompositionLayerQuad) {XR_TYPE_COMPOSITION_LAYER_QUAD};
    /* The colours of a bitmap are already multiplied with their opacity */
    quad->layerFlags = isPanel ? XR_COMPOSITION_LAYER_BLEND_TEXTURE_SOURCE_ALPHA_BIT : 0;
    quad->space = xr->room;
    quad->eyeVisibility = XR_EYE_VISIBILITY_BOTH;
    quad->subImage.swapchain = isPanel ? xr->panel : xr->stream;
    quad->subImage.imageRect.extent = isPanel ? xr->panelSize : xr->streamSize;
    memcpy(&quad->pose.position, numbers + LAYER_POSITION, 3 * sizeof(float));
    memcpy(&quad->pose.orientation, numbers + LAYER_ORIENTATION, 4 * sizeof(float));
    quad->size.width = numbers[LAYER_WIDTH];
    quad->size.height = numbers[LAYER_HEIGHT];
    return 1;
}

static int isUsable(XrResult result, Xr *xr, const char *call) {
    if (result != xr->frameResult) {
        xr->frameResult = result;
        if (XR_FAILED(result)) {
            LOG_ERROR("%s: %s", call, resultName(result));
        }
    }
    if (result == XR_ERROR_SESSION_LOST || result == XR_ERROR_INSTANCE_LOST) {
        xr->ended = 1;
    }
    return XR_SUCCEEDED(result);
}

static int showFrame(Xr *xr, float *state, const float *layers, const float *strengths) {
    XrFrameState frame = {XR_TYPE_FRAME_STATE};
    if (!isUsable(xrWaitFrame(xr->session, NULL, &frame), xr, "xrWaitFrame")
            || !isUsable(xrBeginFrame(xr->session, NULL), xr, "xrBeginFrame")) {
        usleep(IDLE_US);
        return 0;
    }
    int flags = 0;
    if (xr->recentred && frame.predictedDisplayTime >= xr->recentred) {
        xr->recentred = 0;
        flags |= RECENTRED;
    }
    readHead(xr, frame.predictedDisplayTime, state);
    int focused = xr->state == XR_SESSION_STATE_FOCUSED;
    if (focused) {
        readControls(xr, state);
    }
    for (size_t i = 0; i < COUNT(RUMBLES); i++) {
        vibrate(xr, &xr->rumbles[i], focused ? strengths[i] : 0, frame.predictedDisplayTime);
    }

    XrCompositionLayerQuad quads[LAYERS];
    /* The decoder writes the top row first, but the headset expects the bottom row, as in OpenGL */
    XrCompositionLayerImageLayoutFB flip = {XR_TYPE_COMPOSITION_LAYER_IMAGE_LAYOUT_FB};
    flip.flags = XR_COMPOSITION_LAYER_IMAGE_LAYOUT_VERTICAL_FLIP_BIT_FB;
    const XrCompositionLayerBaseHeader *visible[LAYERS];
    uint32_t count = 0;
    for (int i = 0; i < LAYERS && frame.shouldRender; i++) {
        if (describeLayer(xr, layers + i * LAYER_SIZE, i == 1, &quads[i])) {
            if (i == 0 && xr->canFlip) {
                quads[i].next = &flip;
            }
            visible[count++] = (const XrCompositionLayerBaseHeader *) &quads[i];
        }
    }
    XrFrameEndInfo end = {XR_TYPE_FRAME_END_INFO};
    end.displayTime = frame.predictedDisplayTime;
    end.environmentBlendMode = XR_ENVIRONMENT_BLEND_MODE_OPAQUE;
    end.layerCount = count;
    end.layers = visible;
    isUsable(xrEndFrame(xr->session, &end), xr, "xrEndFrame");
    return flags;
}

/* Java */

#define XR_FUNCTION(type, name) JNIEXPORT type JNICALL Java_com_limelight_xr_XrNative_##name

XR_FUNCTION(jlong, nativeNew)(JNIEnv *env, jclass clazz) {
    return (jlong) (intptr_t) calloc(1, sizeof(Xr));
}

XR_FUNCTION(jboolean, nativeCreate)(JNIEnv *env, jclass clazz, jlong handle, jobject context, jobject activity,
                                    jint panelWidth, jint panelHeight) {
    Xr *xr = (Xr *) (intptr_t) handle;
    if (!xr) {
        return JNI_FALSE;
    }
    JavaVM *vm;
    (*env)->GetJavaVM(env, &vm);
    if (!application) {
        application = (*env)->NewGlobalRef(env, context);
    }
    xr->activity = (*env)->NewGlobalRef(env, activity);
    return createGraphics(xr) && createInstance(xr, vm) && createSession(xr) && createActions(xr)
            && createPanel(xr, panelWidth, panelHeight);
}

XR_FUNCTION(jobject, nativeCreateStream)(JNIEnv *env, jclass clazz, jlong handle, jint width, jint height) {
    return createStream((Xr *) (intptr_t) handle, width, height);
}

XR_FUNCTION(jstring, nativeError)(JNIEnv *env, jclass clazz, jlong handle) {
    const Xr *xr = (const Xr *) (intptr_t) handle;
    return (*env)->NewStringUTF(env, xr ? xr->error : "out of memory");
}

XR_FUNCTION(jfloatArray, nativeRefreshRates)(JNIEnv *env, jclass clazz, jlong handle) {
    Xr *xr = (Xr *) (intptr_t) handle;
    PFN_xrEnumerateDisplayRefreshRatesFB enumerate = NULL;
    float rates[32];
    uint32_t count = 0;
    if (!xr->hasRefreshRates
            || XR_FAILED(xrGetInstanceProcAddr(xr->instance, "xrEnumerateDisplayRefreshRatesFB", (PFN_xrVoidFunction *) &enumerate))
            || XR_FAILED(enumerate(xr->session, COUNT(rates), &count, rates))) {
        count = 0;
    }
    jfloatArray result = (*env)->NewFloatArray(env, (jsize) count);
    if (result) {
        (*env)->SetFloatArrayRegion(env, result, 0, (jsize) count, rates);
    }
    return result;
}

XR_FUNCTION(void, nativeSetRefreshRate)(JNIEnv *env, jclass clazz, jlong handle, jfloat rate) {
    Xr *xr = (Xr *) (intptr_t) handle;
    PFN_xrRequestDisplayRefreshRateFB request = NULL;
    if (xr->hasRefreshRates
            && XR_SUCCEEDED(xrGetInstanceProcAddr(xr->instance, "xrRequestDisplayRefreshRateFB", (PFN_xrVoidFunction *) &request))) {
        LOG("refresh rate %.0f: %s", rate, resultName(request(xr->session, rate)));
    }
}

XR_FUNCTION(void, nativeShowPanel)(JNIEnv *env, jclass clazz, jlong handle, jobject picture) {
    Xr *xr = (Xr *) (intptr_t) handle;
    AndroidBitmapInfo info;
    void *pixels;
    if (AndroidBitmap_getInfo(env, picture, &info) != ANDROID_BITMAP_RESULT_SUCCESS
            || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888
            || (int) info.width != xr->panelSize.width || (int) info.height != xr->panelSize.height
            || AndroidBitmap_lockPixels(env, picture, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        LOG_ERROR("the picture of the panel cannot be used");
        return;
    }
    copyToPanel(xr, pixels, info.stride);
    AndroidBitmap_unlockPixels(env, picture);
}

XR_FUNCTION(jint, nativeFrame)(JNIEnv *env, jclass clazz, jlong handle, jfloatArray stateArray, jfloatArray layerArray,
                               jfloat leftRumble, jfloat rightRumble) {
    Xr *xr = (Xr *) (intptr_t) handle;
    float state[STATE_SIZE] = {0};
    float layers[LAYERS * LAYER_SIZE] = {0};
    const float strengths[COUNT(RUMBLES)] = {leftRumble, rightRumble};
    int flags = 0;
    readEvents(xr);
    if (!xr->ended && xr->begun && xr->state != XR_SESSION_STATE_STOPPING) {
        (*env)->GetFloatArrayRegion(env, layerArray, 0, LAYERS * LAYER_SIZE, layers);
        flags = showFrame(xr, state, layers, strengths);
    } else if (!xr->ended && !xr->begun) {
        usleep(IDLE_US);
    }
    (*env)->SetFloatArrayRegion(env, stateArray, 0, STATE_SIZE, state);
    if (xr->ended) {
        return ENDED;
    }
    if (xr->begun && xr->state == XR_SESSION_STATE_STOPPING) {
        return STOPPING;
    }
    if (xr->begun) {
        flags |= RUNNING;
        if (xr->state == XR_SESSION_STATE_FOCUSED) {
            flags |= FOCUSED;
        }
    }
    return flags;
}

XR_FUNCTION(void, nativeEndSession)(JNIEnv *env, jclass clazz, jlong handle) {
    Xr *xr = (Xr *) (intptr_t) handle;
    check(xr, xrEndSession(xr->session), "xrEndSession");
    xr->begun = 0;
    /* Whatever was vibrating has stopped with the session */
    for (size_t i = 0; i < COUNT(RUMBLES); i++) {
        xr->rumbles[i].strength = 0;
    }
}

XR_FUNCTION(void, nativeRequestExit)(JNIEnv *env, jclass clazz, jlong handle) {
    Xr *xr = (Xr *) (intptr_t) handle;
    check(xr, xrRequestExitSession(xr->session), "xrRequestExitSession");
}

/* Also after nativeCreate has failed halfway */
XR_FUNCTION(void, nativeDestroy)(JNIEnv *env, jclass clazz, jlong handle) {
    Xr *xr = (Xr *) (intptr_t) handle;
    if (!xr) {
        return;
    }
    if (xr->stream) xrDestroySwapchain(xr->stream);
    if (xr->panel) xrDestroySwapchain(xr->panel);
    if (xr->head) xrDestroySpace(xr->head);
    if (xr->room) xrDestroySpace(xr->room);
    if (xr->session) xrDestroySession(xr->session);
    if (xr->actions) xrDestroyActionSet(xr->actions);
    if (xr->instance) xrDestroyInstance(xr->instance);
    free(xr->panelImages);
    if (xr->display != EGL_NO_DISPLAY) {
        /* The display itself is shared with the rest of the app */
        eglMakeCurrent(xr->display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        if (xr->pbuffer != EGL_NO_SURFACE) eglDestroySurface(xr->display, xr->pbuffer);
        if (xr->context != EGL_NO_CONTEXT) eglDestroyContext(xr->display, xr->context);
        eglReleaseThread();
    }
    if (xr->activity) (*env)->DeleteGlobalRef(env, xr->activity);
    free(xr);
}
