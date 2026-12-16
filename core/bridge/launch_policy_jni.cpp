#include <jni.h>

#include <new>
#include <string>
#include <string_view>
#include <vector>

#include "jni_chars.h"
#include "launch/launch_policy.h"

namespace {

using JniFailure = winlite::jni::ReadError;
using UtfChars = winlite::jni::StringChars;

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_GameLaunchPreparation_nativeOpenGlDriver(JNIEnv* env, jclass, jstring graphicsDriver) {
    try {
        const auto value = winlite::launch::openGlDriver(UtfChars(env, graphicsDriver).view());
        return env->NewStringUTF(value.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_GameLaunchPreparation_nativeAudioRegistryDriver(JNIEnv* env, jclass, jstring audioDriver) {
    try {
        const auto value = winlite::launch::audioRegistryDriver(UtfChars(env, audioDriver).view());
        return env->NewStringUTF(value.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_winlator_cmod_core_GameLaunchPreparation_nativeAudioComponentKinds(
        JNIEnv* env, jclass, jstring audioDriver) {
    try {
        const auto kinds = winlite::launch::audioComponentKinds(UtfChars(env, audioDriver).view());
        auto result = env->NewIntArray(static_cast<jsize>(kinds.size()));
        if (!result) return nullptr;
        std::vector<jint> values;
        values.reserve(kinds.size());
        for (const auto kind : kinds) values.push_back(static_cast<jint>(kind));
        if (!values.empty()) {
            env->SetIntArrayRegion(result, 0, static_cast<jsize>(values.size()), values.data());
        }
        return result;
    } catch (const std::bad_alloc&) {
        if (auto type = env->FindClass("java/lang/OutOfMemoryError")) {
            env->ThrowNew(type, "Could not resolve audio components");
        }
    } catch (const JniFailure&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_core_GameLaunchPreparation_nativeDirectAudioMic(
        JNIEnv*, jclass, jboolean requested, jboolean permitted) {
    return static_cast<jint>(winlite::launch::directAudioMic(requested, permitted));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_GameLaunchPreparation_nativeAudioRegistryChanged(
        JNIEnv* env, jclass, jstring resolvedDriver, jstring storedDriver) {
    try {
        const UtfChars resolved(env, resolvedDriver);
        const UtfChars stored(env, storedDriver);
        return winlite::launch::audioRegistryChanged(resolved.view(), stored.view());
    } catch (const JniFailure&) {
        return false;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_GameLaunchPreparation_nativeX11DriverSupportsRandr(
        JNIEnv* env, jclass, jstring wineRoot) {
    try {
        return winlite::launch::x11DriverSupportsRandr(UtfChars(env, wineRoot).view());
    } catch (const JniFailure&) {
        return false;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_GameLaunchPreparation_nativeX11DisplayRegistry(
        JNIEnv* env, jclass, jboolean randrSupported) {
    try {
        const auto mutations = winlite::launch::x11DisplayRegistry(randrSupported);
        auto type = env->FindClass("java/lang/String");
        if (!type) return nullptr;
        auto result = env->NewObjectArray(static_cast<jsize>(mutations.size()), type, nullptr);
        env->DeleteLocalRef(type);
        if (!result) return nullptr;
        jsize index = 0;
        for (const auto& mutation : mutations) {
            const auto text = mutation.remove
                    ? mutation.name
                    : mutation.name + '=' + mutation.value;
            auto value = env->NewStringUTF(text.c_str());
            if (!value) return nullptr;
            env->SetObjectArrayElement(result, index++, value);
            env->DeleteLocalRef(value);
            if (env->ExceptionCheck()) return nullptr;
        }
        return result;
    } catch (const std::bad_alloc&) {
        if (auto type = env->FindClass("java/lang/OutOfMemoryError")) {
            env->ThrowNew(type, "Could not resolve X11 display registry");
        }
    } catch (const JniFailure&) {
    }
    return nullptr;
}
