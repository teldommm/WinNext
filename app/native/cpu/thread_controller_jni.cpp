#include "platform/native_handles.h"
#include "cpu/thread_worker.h"
#include "android12_hints.h"
#include <android/api-level.h>

using platform::AdpfApi;
using guest::GuestWorker;

// Java serializes commands and transfers the handle exactly once to the join thread.
static platform::NativeHandles<GuestWorker, platform::Resource::Guest> workers;
#define GUEST_JNI(type, name) extern "C" JNIEXPORT type JNICALL Java_runtime_cpu_ThreadAffinity_##name

GUEST_JNI(jlong, create)(JNIEnv*, jclass, jint cpus) {
    try {
        const int sdk = android_get_device_api_level();
        return workers.create(cpus, sdk == 31 || sdk == 32
            ? guest::android12Hints() : AdpfApi::system());
    } catch (...) {
        return 0;
    }
}

GUEST_JNI(jboolean, hintsAvailable)(JNIEnv* env, jclass, jobject manager) {
    if (manager) return guest::bindAndroid12Hints(env, manager);
    return AdpfApi::system().available();
}

GUEST_JNI(void, placement)(JNIEnv*, jclass, jlong handle, jboolean enabled) {
    if (auto worker = workers.get(handle)) worker->placement(enabled);
}

GUEST_JNI(void, hints)(JNIEnv*, jclass, jlong handle, jlong display, jboolean limited) {
    if (auto worker = workers.get(handle)) worker->hints(display, limited);
}

GUEST_JNI(void, power)(JNIEnv*, jclass, jlong handle, jboolean limited) {
    if (auto worker = workers.get(handle)) worker->power(limited);
}

GUEST_JNI(void, stop)(JNIEnv*, jclass, jlong handle) {
    if (auto worker = workers.get(handle)) worker->stop();
}

GUEST_JNI(void, destroy)(JNIEnv*, jclass, jlong handle) {
    workers.take(handle);
}
