#include <jni.h>

#include <new>
#include <string>
#include <string_view>
#include <vector>

#include "jni/jni_chars.h"
#include "launch/launch_policy.h"

namespace {

using JniFailure = jni::ReadError;
using UtfChars = jni::StringChars;

} // namespace

extern "C" JNIEXPORT jintArray JNICALL
Java_runtime_GameLaunchPreparation_nativeAudioComponentKinds(
        JNIEnv* env, jclass, jstring audioDriver) {
    try {
        const auto kinds = launch::audioComponentKinds(UtfChars(env, audioDriver).view());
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
