/* The console, stood in for: frames into the encoder's surface and sound,
 * the picture white and a 1 kHz beep for the first tenth of each second the
 * game has run. Behind the same calls as native/app/record_jni.c. */
#include "native/core/denoise.h"
#include "native/core/record.h"

#define VK_USE_PLATFORM_ANDROID_KHR 1
#include <vulkan/vulkan.h>
#include <android/log.h>
#include <android/native_window_jni.h>
#include <jni.h>
#include <math.h>
#include <pthread.h>
#include <string.h>
#include <time.h>

#define FN(ret, name) JNIEXPORT ret JNICALL Java_com_rfandango_haku_1x_record_RecordCore_##name

static pthread_mutex_t g_mu = PTHREAD_MUTEX_INITIALIZER;
static ANativeWindow *g_win;
static int g_fps, g_drawn, g_failed;
static bool g_paused, g_started;
static int64_t g_game_ns;               /* the game's own time, at g_since */
static int64_t g_since;

static bool g_vulkan;                   /* the picture by Vulkan, as hakuX's */

static int64_t mono(void)
{
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000000000ll + ts.tv_nsec;
}

static int64_t game(int64_t now)
{
    return g_game_ns + (g_paused ? 0 : now - g_since);
}

static void sleep_to(int64_t t)
{
    const struct timespec ts = {t / 1000000000ll, t % 1000000000ll};
    clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &ts, NULL);
}

#define SAY(...) __android_log_print(ANDROID_LOG_INFO, "RECTEST", __VA_ARGS__)

/* hakuX's way (hw/xbox/hle/vk/swapchain.c rec_make, rec_frame): a swapchain
 * on the encoder's surface, FIFO, images acquired without waiting. */
static struct {
    VkInstance inst;
    VkPhysicalDevice phys;
    VkDevice dev;
    VkQueue queue;
    VkCommandPool pool;
    VkCommandBuffer cb;
    VkFence done;
    VkSemaphore acquired, drawn;
    VkSurfaceKHR surf;
    VkSwapchainKHR sc;
    uint32_t n;
    VkImage img[64];
    int busy;
} v;

static bool vk_make(ANativeWindow *win)
{
    if (!v.inst) {
        const char *ie[] = {"VK_KHR_surface", "VK_KHR_android_surface"}, *de[] = {"VK_KHR_swapchain"};
        VkApplicationInfo app = {.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO, .apiVersion = VK_API_VERSION_1_1};
        VkInstanceCreateInfo ici = {.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO, .pApplicationInfo = &app,
                                    .enabledExtensionCount = 2, .ppEnabledExtensionNames = ie};
        uint32_t one = 1;
        VkResult r = vkCreateInstance(&ici, NULL, &v.inst);
        if (r != VK_SUCCESS || vkEnumeratePhysicalDevices(v.inst, &one, &v.phys) < 0 || !v.phys) {
            SAY("vulkan: none here (%d)", r);
            return false;
        }
        float pr = 1;
        VkDeviceQueueCreateInfo q = {.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO, .queueCount = 1, .pQueuePriorities = &pr};
        VkDeviceCreateInfo dci = {.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO, .queueCreateInfoCount = 1, .pQueueCreateInfos = &q,
                                  .enabledExtensionCount = 1, .ppEnabledExtensionNames = de};
        r = vkCreateDevice(v.phys, &dci, NULL, &v.dev);
        if (r != VK_SUCCESS) {
            SAY("vulkan: no device (%d)", r);
            return false;
        }
        vkGetDeviceQueue(v.dev, 0, 0, &v.queue);
        VkCommandPoolCreateInfo pci = {.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO,
                                       .flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT};
        vkCreateCommandPool(v.dev, &pci, NULL, &v.pool);
        VkCommandBufferAllocateInfo cai = {.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO, .commandPool = v.pool, .commandBufferCount = 1};
        vkAllocateCommandBuffers(v.dev, &cai, &v.cb);
        VkFenceCreateInfo fci = {.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO, .flags = VK_FENCE_CREATE_SIGNALED_BIT};
        vkCreateFence(v.dev, &fci, NULL, &v.done);
        VkSemaphoreCreateInfo si = {.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO};
        vkCreateSemaphore(v.dev, &si, NULL, &v.acquired);
        vkCreateSemaphore(v.dev, &si, NULL, &v.drawn);
    }
    VkAndroidSurfaceCreateInfoKHR ai = {.sType = VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR, .window = win};
    VkResult r = vkCreateAndroidSurfaceKHR(v.inst, &ai, NULL, &v.surf);
    VkBool32 ok = 0;
    VkSurfaceCapabilitiesKHR c = {0};
    vkGetPhysicalDeviceSurfaceSupportKHR(v.phys, 0, v.surf, &ok);
    VkResult rc = vkGetPhysicalDeviceSurfaceCapabilitiesKHR(v.phys, v.surf, &c);
    VkSurfaceFormatKHR f[32];
    uint32_t nf = 32;
    vkGetPhysicalDeviceSurfaceFormatsKHR(v.phys, v.surf, &nf, f);
    SAY("vulkan: surface %d, supported %u, caps %d: images %u to %u, %ux%u, transform %x of %x, alpha %x, usage %x, %u formats, first %d",
        r, ok, rc, c.minImageCount, c.maxImageCount, c.currentExtent.width, c.currentExtent.height, c.currentTransform,
        c.supportedTransforms, c.supportedCompositeAlpha, c.supportedUsageFlags, nf, nf ? f[0].format : -1);
    VkSwapchainCreateInfoKHR ci = {
        .sType = VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR, .surface = v.surf,
        .minImageCount = c.minImageCount > 4 ? c.minImageCount : 4, .imageFormat = VK_FORMAT_R8G8B8A8_UNORM,
        .imageColorSpace = VK_COLOR_SPACE_SRGB_NONLINEAR_KHR, .imageExtent = c.currentExtent, .imageArrayLayers = 1,
        .imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT,
        .preTransform = VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR,
        .compositeAlpha = c.supportedCompositeAlpha & 1 ? VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR : VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR,
        .presentMode = VK_PRESENT_MODE_FIFO_KHR, .clipped = VK_TRUE};
    r = vkCreateSwapchainKHR(v.dev, &ci, NULL, &v.sc);
    v.n = 0;
    if (r == VK_SUCCESS) {
        vkGetSwapchainImagesKHR(v.dev, v.sc, &v.n, NULL);
        const uint32_t all = v.n;
        v.n = v.n > 64 ? 64 : v.n;
        vkGetSwapchainImagesKHR(v.dev, v.sc, &v.n, v.img);
        SAY("vulkan: swapchain, %u images", all);
    } else {
        SAY("vulkan: swapchain FAILED %d", r);
    }
    v.busy = 0;
    return r == VK_SUCCESS;
}

static void vk_drop(void)
{
    if (v.dev) {
        vkDeviceWaitIdle(v.dev);
        SAY("vulkan: %d frames had no image", v.busy);
    }
    if (v.sc) {
        vkDestroySwapchainKHR(v.dev, v.sc, NULL);
    }
    if (v.surf) {
        vkDestroySurfaceKHR(v.inst, v.surf, NULL);
    }
    v.sc = VK_NULL_HANDLE;
    v.surf = VK_NULL_HANDLE;
}

static void turn(uint32_t i, VkImageLayout a, VkImageLayout b)
{
    VkImageMemoryBarrier m = {.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER, .srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT,
                              .dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT, .oldLayout = a, .newLayout = b,
                              .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED, .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
                              .image = v.img[i], .subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1}};
    vkCmdPipelineBarrier(v.cb, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, NULL, 0, NULL, 1, &m);
}

/* 1: drawn, 0: no image free, -1: failed */
/* As the emulator does: a frame is shown two after it is made, and the ones
 * made since the last one shown go on being shown after a savestate, but not
 * after its load (hle_pbd_waiting, hle_record_loaded). Its number is its grey. */
#define FRAME_NS (1000000000ll / 60)
static bool g_queue;
static int64_t g_shown, g_after;

static float grey(int64_t n)
{
    return (30.0f + 5.0f * (float)(n % 16)) / 255.0f;
}

static int vk_frame(bool flash)
{
    uint32_t i = 0;
    vkWaitForFences(v.dev, 1, &v.done, VK_TRUE, UINT64_MAX);
    VkResult r = vkAcquireNextImageKHR(v.dev, v.sc, 0, v.acquired, VK_NULL_HANDLE, &i);
    if (r == VK_TIMEOUT || r == VK_NOT_READY) {
        v.busy++;
        return 0;
    }
    if (r != VK_SUCCESS && r != VK_SUBOPTIMAL_KHR) {
        SAY("vulkan: acquire FAILED %d", r);
        return -1;
    }
    vkResetFences(v.dev, 1, &v.done);
    VkCommandBufferBeginInfo bi = {.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    vkBeginCommandBuffer(v.cb, &bi);
    turn(i, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
    const float g = flash ? 1.0f : g_queue ? grey(g_shown) : 0.1f;
    VkClearColorValue c = {.float32 = {g, g, g, 1}};
    VkImageSubresourceRange all = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    vkCmdClearColorImage(v.cb, v.img[i], VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, &c, 1, &all);
    turn(i, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR);
    vkEndCommandBuffer(v.cb);
    VkPipelineStageFlags st = VK_PIPELINE_STAGE_TRANSFER_BIT;
    VkSubmitInfo si = {.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO, .waitSemaphoreCount = 1, .pWaitSemaphores = &v.acquired,
                       .pWaitDstStageMask = &st, .commandBufferCount = 1, .pCommandBuffers = &v.cb,
                       .signalSemaphoreCount = 1, .pSignalSemaphores = &v.drawn};
    r = vkQueueSubmit(v.queue, 1, &si, v.done);
    VkPresentInfoKHR pi = {.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR, .waitSemaphoreCount = 1, .pWaitSemaphores = &v.drawn,
                           .swapchainCount = 1, .pSwapchains = &v.sc, .pImageIndices = &i};
    if (r == VK_SUCCESS) {
        r = vkQueuePresentKHR(v.queue, &pi);
    }
    if (r != VK_SUCCESS && r != VK_SUBOPTIMAL_KHR) {
        SAY("vulkan: present FAILED %d", r);
        return -1;
    }
    return 1;
}

JNIEXPORT void JNICALL Java_test_recorder_Main_useVulkan(JNIEnv *env, jobject o, jboolean on)
{
    g_vulkan = on;
}

static bool g_live;

static void *picture(void *arg)
{
    int64_t last = 0;
    for (int64_t t = mono();;) {
        t += 1000000000ll / 60;
        sleep_to(t);
        pthread_mutex_lock(&g_mu);
        if (g_win && ((!g_paused && (g_fps != 30 || (t / (1000000000ll / 60)) % 2 == 0)) || (g_live && t - last > 100000000ll))) {
            last = t;
            ANativeWindow_Buffer b;
            int64_t now = game(mono());
            if (g_queue) {
                const int64_t n = now / FRAME_NS - 2;
                if (n <= g_after) {
                    pthread_mutex_unlock(&g_mu);
                    continue;
                }
                g_shown = n;
                now = n * FRAME_NS;
            }
            const bool flash = now % 1000000000ll < 100000000ll;
            if (v.sc) {
                const int n = vk_frame(flash);
                g_drawn += n > 0;
                g_failed |= n < 0;
            } else if (g_vulkan) {
                g_failed = 1;
            } else if (ANativeWindow_lock(g_win, &b, NULL) == 0) {
                for (int y = 0; y < b.height; y++) {
                    memset((uint8_t *)b.bits + (size_t)y * b.stride * 4, flash ? 255 : (y * 60 / b.height), (size_t)b.width * 4);
                }
                ANativeWindow_unlockAndPost(g_win);
                g_drawn++;
            } else {
                g_failed = 1;
            }
        }
        pthread_mutex_unlock(&g_mu);
        if (mono() - t > 50000000ll) {
            t = mono();
        }
    }
    return NULL;
}

static void *sound(void *arg)
{
    static int16_t pcm[480 * 2];
    for (int64_t t = mono();;) {
        t += 10000000ll;
        sleep_to(t);
        pthread_mutex_lock(&g_mu);
        const bool on = !g_paused;
        const int64_t at = game(t);
        pthread_mutex_unlock(&g_mu);
        static int64_t s_on;                /* as a phone's: its sound is back a while after the game is */
        s_on = on ? s_on + 1 : 0;
        if (!on || s_on < 5) {
            continue;
        }
        for (int i = 0; i < 480; i++) {
            const int64_t s = at + i * 1000000000ll / 48000;
            const bool beep = s % 1000000000ll < 100000000ll;
            /* and a quiet hum all the time, that shows what is missing or moved */
            pcm[i * 2] = pcm[i * 2 + 1] = (int16_t)((beep ? 12000 * sin(2 * M_PI * 1000 * (double)(s % 1000000000ll) / 1e9) : 0) +
                                                    1500 * sin(2 * M_PI * 400 * (double)(s % 1000000000ll) / 1e9));
        }
        nc_rec_sound(pcm, 480, t);
    }
    return NULL;
}

static void pause_game(bool on)
{
    const int64_t now = mono();
    pthread_mutex_lock(&g_mu);
    if (!g_started) {
        pthread_t t;
        g_started = true;
        g_since = now;
        pthread_create(&t, NULL, picture, NULL);
        pthread_create(&t, NULL, sound, NULL);
    }
    if (on != g_paused) {
        g_game_ns = game(now);
        g_since = now;
        g_paused = on;
        nc_rec_pause(on, now);
    }
    pthread_mutex_unlock(&g_mu);
}

JNIEXPORT void JNICALL Java_test_recorder_Main_pauseGame(JNIEnv *env, jobject o, jboolean on)
{
    pause_game(on);
}

JNIEXPORT void JNICALL Java_test_recorder_Main_useQueue(JNIEnv *env, jobject o, jboolean on)
{
    g_queue = on;
    g_after = 0;
}

FN(jint, waiting)(JNIEnv *env, jclass cls) { return g_queue ? 2 : 0; }

FN(void, showWaiting)(JNIEnv *env, jclass cls)
{
    for (int i = 0; g_queue && i < 2; i++) {
        pthread_mutex_lock(&g_mu);
        if (g_win && v.sc) {
            g_shown++;
            g_drawn += vk_frame(g_shown * FRAME_NS % 1000000000ll < 100000000ll) > 0;
        }
        pthread_mutex_unlock(&g_mu);
        sleep_to(mono() + 40000000ll);
    }
}

/* The game stopped: where it is, and put back there (a savestate). */
JNIEXPORT jlong JNICALL Java_test_recorder_Main_saveGame(JNIEnv *env, jobject o)
{
    return g_game_ns;
}

JNIEXPORT void JNICALL Java_test_recorder_Main_loadGame(JNIEnv *env, jobject o, jlong at)
{
    pthread_mutex_lock(&g_mu);
    g_game_ns = at;
    g_after = at / FRAME_NS;
    pthread_mutex_unlock(&g_mu);
}

FN(jboolean, ready)(JNIEnv *env, jclass cls) { return g_win != NULL; }
FN(void, hold)(JNIEnv *env, jclass cls, jboolean on)
{
    if (!on) {
        nc_rec_await_sound();
    }
    pause_game(on);
}

FN(jboolean, begin)(JNIEnv *env, jclass cls, jobject surface, jint fps, jboolean live)
{
    pthread_mutex_lock(&g_mu);
    nc_rec_begin(mono(), g_paused, live);
    g_live = live;
    g_win = ANativeWindow_fromSurface(env, surface);
    if (g_vulkan) {
        vk_make(g_win);
    } else {
        ANativeWindow_setBuffersGeometry(g_win, 0, 0, WINDOW_FORMAT_RGBA_8888);
    }
    g_fps = fps;
    g_drawn = g_failed = 0;
    pthread_mutex_unlock(&g_mu);
    return true;
}

FN(jboolean, endPicture)(JNIEnv *env, jclass cls)
{
    pthread_mutex_lock(&g_mu);
    if (g_win) {
        if (g_vulkan) {
            vk_drop();
        }
        ANativeWindow_release(g_win);
        g_win = NULL;
    }
    pthread_mutex_unlock(&g_mu);
    return true;
}

FN(void, endSound)(JNIEnv *env, jclass cls) { nc_rec_end(); }
FN(jlong, time)(JNIEnv *env, jclass cls, jlong t) { return nc_rec_time(t, NULL); }
FN(void, encoded)(JNIEnv *env, jclass cls, jlong t) {}

FN(void, voiceNew)(JNIEnv *env, jclass cls) { nc_denoise_reset(); }
FN(void, voiceWhen)(JNIEnv *env, jclass cls, jint gate, jboolean aloud) { nc_rec_voice_when(gate, aloud); }

/* a voice of its own in the microphone's stead: a 3 kHz beep with each flash */
FN(void, voice)(JNIEnv *env, jclass cls, jshortArray pcm, jint n, jint percent, jlong at, jfloatArray tune)
{
    jfloat t[8];
    (*env)->GetFloatArrayRegion(env, tune, 0, 8, t);
    const NcDenoise how = {t[0], t[1], t[2], t[3], t[4]};
    nc_rec_gate_shape((int)t[5], (int)t[6], t[7]);
    int16_t p[1024];
    pthread_mutex_lock(&g_mu);
    const int64_t s0 = game(mono()) - (mono() - at);
    pthread_mutex_unlock(&g_mu);
    for (int i = 0; i < n && i < 1024; i++) {
        const int64_t s = s0 + i * 1000000000ll / 48000;
        p[i] = s >= 0 && s % 1000000000ll < 100000000ll ? (int16_t)(12000 * sin(2 * M_PI * 3000 * (double)(s % 1000000000ll) / 1e9)) : 0;
    }
    const float heard = nc_denoise(p, (unsigned)n, &how);
    nc_rec_voice(p, (unsigned)n, percent, at - NC_DENOISE_LATE * 1000000000ll / 48000, heard);
}

FN(jint, sound)(JNIEnv *env, jclass cls, jobject buffer, jint max, jboolean game_on, jboolean last, jlong t)
{
    return (jint)nc_rec_pull((*env)->GetDirectBufferAddress(env, buffer), (unsigned)max, game_on, last, t);
}

FN(jintArray, stats)(JNIEnv *env, jclass cls)
{
    const jint v[3] = {g_drawn, 0, g_failed};
    jintArray a = (*env)->NewIntArray(env, 3);
    (*env)->SetIntArrayRegion(env, a, 0, 3, v);
    return a;
}

FN(jstring, why)(JNIEnv *env, jclass cls)
{
    return NULL;
}

FN(jfloatArray, shape)(JNIEnv *env, jclass cls)
{
    const jfloat v[3] = {640, 480, 4.0f / 3.0f};
    jfloatArray a = (*env)->NewFloatArray(env, 3);
    (*env)->SetFloatArrayRegion(env, a, 0, 3, v);
    return a;
}
