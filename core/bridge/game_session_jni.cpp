#include <jni.h>

#include <exception>
#include <functional>
#include <new>

#include "session/game_session.h"
#include "session/shutdown_sequence.h"
#include "launch/preparation_plan.h"

namespace {

using winlite::session::GameSessionCommand;

void outOfMemory(JNIEnv* env, const char* message) {
    if (env->ExceptionCheck()) return;
    if (auto type = env->FindClass("java/lang/OutOfMemoryError")) {
        env->ThrowNew(type, message);
    }
}

std::function<bool()> interruptionCheck(JNIEnv* env, jobject caller) {
    if (!caller) return {};
    auto type = env->GetObjectClass(caller);
    if (!type) return {};
    auto method = env->GetMethodID(type, "isInterrupted", "()Z");
    env->DeleteLocalRef(type);
    if (!method) return {};
    return [env, caller, method] {
        const bool interrupted = env->CallBooleanMethod(caller, method);
        return env->ExceptionCheck() || interrupted;
    };
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_winlator_cmod_core_SessionBridge_nativeOpen(JNIEnv* env, jclass, jint container) {
    try {
        return static_cast<jlong>(winlite::session::openGameSession(container));
    } catch (const std::bad_alloc&) {
        outOfMemory(env, "Could not open game session");
    } catch (const std::exception&) {
    }
    return 0;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_SessionBridge_nativeCommand(
        JNIEnv* env, jclass, jlong token, jint command, jobject caller) {
    try {
        return winlite::session::gameSessionCommand(
                token, static_cast<GameSessionCommand>(command), interruptionCheck(env, caller));
    } catch (const std::bad_alloc&) {
        outOfMemory(env, "Could not run game session command");
    } catch (const std::exception&) {
    }
    return false;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_GuestProcesses_nativeAcquireContainerEdit(JNIEnv* env, jclass, jint container) {
    try {
        return winlite::session::acquireContainerEdit(container);
    } catch (const std::bad_alloc&) {
        outOfMemory(env, "Could not reserve container access");
    }
    return false;
}

extern "C" JNIEXPORT void JNICALL
Java_com_winlator_cmod_core_GuestProcesses_nativeReleaseContainerEdit(JNIEnv*, jclass, jint container) {
    winlite::session::releaseContainerEdit(container);
}

// Called once during SessionBridge initialization. No mutable session state crosses JNI.
extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_SessionBridge_nativePlans(JNIEnv* env, jclass) {
    using namespace winlite::launch;
    auto type = env->FindClass("[I");
    if (!type) return nullptr;
    auto plans = env->NewObjectArray(4, type, nullptr);
    env->DeleteLocalRef(type);
    if (!plans) return nullptr;
    auto put = [=]<class T, std::size_t N>(jsize slot, const std::array<T, N>& steps, auto include) {
        std::array<jint, N> ids{};
        jsize size = 0;
        for (auto step : steps) {
            if (include(step)) ids[size++] = static_cast<jint>(step);
        }
        auto row = env->NewIntArray(size);
        if (!row) return false;
        env->SetIntArrayRegion(row, 0, size, ids.data());
        if (!env->ExceptionCheck()) env->SetObjectArrayElement(plans, slot, row);
        env->DeleteLocalRef(row);
        return !env->ExceptionCheck();
    };
    auto all = [](auto) { return true; };
    if (!put(0, preparationOrder, [](auto s) { return enabled(s, false); }) ||
        !put(1, preparationOrder, [](auto s) { return enabled(s, true); }) ||
        !put(2, rollbackOrder, all) || !put(3, winlite::session::shutdownOrder, all)) return nullptr;
    return plans;
}
