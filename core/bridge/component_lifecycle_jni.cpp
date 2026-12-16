#include <jni.h>

#include <new>
#include <vector>

#include "session/component_lifecycle.h"

extern "C" JNIEXPORT jintArray JNICALL
Java_com_winlator_cmod_core_SessionBridge_nativeStartOrder(JNIEnv* env, jclass, jintArray kinds) {
    if (!kinds) return nullptr;
    try {
        const jsize count = env->GetArrayLength(kinds);
        std::vector<jint> raw(static_cast<std::size_t>(count));
        if (count > 0) env->GetIntArrayRegion(kinds, 0, count, raw.data());
        if (env->ExceptionCheck()) return nullptr;

        std::vector<winlite::ComponentKind> registered;
        registered.reserve(raw.size());
        for (const jint kind : raw) {
            registered.push_back(static_cast<winlite::ComponentKind>(kind));
        }
        const auto order = winlite::session::componentStartOrder(registered);
        auto result = env->NewIntArray(static_cast<jsize>(order.size()));
        if (!result) return nullptr;
        if (!order.empty()) {
            std::vector<jint> indexes(order.begin(), order.end());
            env->SetIntArrayRegion(result, 0, static_cast<jsize>(indexes.size()), indexes.data());
        }
        return result;
    } catch (const std::bad_alloc&) {
        if (auto type = env->FindClass("java/lang/OutOfMemoryError")) {
            env->ThrowNew(type, "Could not plan component start order");
        }
    }
    return nullptr;
}
