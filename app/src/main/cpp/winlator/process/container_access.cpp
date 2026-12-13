#include <jni.h>
#include <mutex>
#include <new>
#include <unordered_map>

namespace {
enum class Access { Session, Edit };

// A Wine session and a prefix edit cannot own the same container at once.
std::mutex accessMutex;
std::unordered_map<jint, Access> activeContainers;

jboolean acquire(JNIEnv* env, jint id, Access access) {
    try {
        std::lock_guard lock(accessMutex);
        return activeContainers.try_emplace(id, access).second;
    } catch (const std::bad_alloc&) {
        if (auto error = env->FindClass("java/lang/OutOfMemoryError")) {
            env->ThrowNew(error, "Could not reserve container access");
        }
        return JNI_FALSE;
    }
}

void release(jint id, Access access) {
    std::lock_guard lock(accessMutex);
    auto entry = activeContainers.find(id);
    if (entry != activeContainers.end() && entry->second == access) {
        activeContainers.erase(entry);
    }
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_GuestProcesses_acquireContainerSession(JNIEnv* env, jclass, jint id) {
    return acquire(env, id, Access::Session);
}

extern "C" JNIEXPORT void JNICALL
Java_com_winlator_cmod_core_GuestProcesses_releaseContainerSession(JNIEnv*, jclass, jint id) {
    release(id, Access::Session);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_GuestProcesses_acquireContainerEdit(JNIEnv* env, jclass, jint id) {
    return acquire(env, id, Access::Edit);
}

extern "C" JNIEXPORT void JNICALL
Java_com_winlator_cmod_core_GuestProcesses_releaseContainerEdit(JNIEnv*, jclass, jint id) {
    release(id, Access::Edit);
}

