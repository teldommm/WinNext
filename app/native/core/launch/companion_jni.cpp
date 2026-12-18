#include <jni.h>

#include <new>
#include <string>
#include <string_view>

#include "jni/jni_chars.h"
#include "launch/companion.h"

namespace {

using JniFailure = winlite::jni::ReadError;
using UtfChars = winlite::jni::StringChars;

} // namespace

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlite_runtime_process_ShortcutCompanionProgram_nativeStage(
        JNIEnv* env, jclass, jstring driveC, jstring target, jstring drives) {
    try {
        const UtfChars driveChars(env, driveC);
        const UtfChars targetChars(env, target);
        const UtfChars drivesChars(env, drives);
        const auto staged = winlite::launch::stageCompanion(
                driveChars.view(), targetChars.view(), drivesChars.view());
        if (!staged) return nullptr;
        auto type = env->FindClass("java/lang/String");
        if (!type) return nullptr;
        auto result = env->NewObjectArray(3, type, nullptr);
        env->DeleteLocalRef(type);
        if (!result) return nullptr;
        const std::string_view values[] = {
                staged->batchCommand, staged->executableCommand, staged->executableDirectory,
        };
        for (jsize index = 0; index < 3; ++index) {
            auto value = env->NewStringUTF(std::string(values[index]).c_str());
            if (!value) return nullptr;
            env->SetObjectArrayElement(result, index, value);
            env->DeleteLocalRef(value);
            if (env->ExceptionCheck()) return nullptr;
        }
        return result;
    } catch (const std::bad_alloc&) {
        if (auto type = env->FindClass("java/lang/OutOfMemoryError")) {
            env->ThrowNew(type, "Could not stage companion executable");
        }
    } catch (const JniFailure&) {
    }
    return nullptr;
}
