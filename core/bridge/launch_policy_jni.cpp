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
