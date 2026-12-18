#include <jni.h>

#include <new>
#include <string>
#include <string_view>
#include <vector>

#include "jni/jni_chars.h"
#include "wine_prefix.h"

namespace {

using JniFailure = winlite::jni::ReadError;
using UtfChars = winlite::jni::StringChars;

jobjectArray toJava(JNIEnv* env, const std::vector<std::string>& values) {
    auto type = env->FindClass("java/lang/String");
    if (!type) return nullptr;
    auto result = env->NewObjectArray(static_cast<jsize>(values.size()), type, nullptr);
    env->DeleteLocalRef(type);
    if (!result) return nullptr;
    for (jsize index = 0; index < static_cast<jsize>(values.size()); ++index) {
        auto value = env->NewStringUTF(values[index].c_str());
        if (!value) return nullptr;
        env->SetObjectArrayElement(result, index, value);
        env->DeleteLocalRef(value);
        if (env->ExceptionCheck()) return nullptr;
    }
    return result;
}

jobjectArray toJava(JNIEnv* env, const winlite::wine::Rows& rows) {
    const auto type = env->FindClass("[Ljava/lang/String;");
    if (!type) return nullptr;
    const auto result = env->NewObjectArray(static_cast<jsize>(rows.size()), type, nullptr);
    env->DeleteLocalRef(type);
    if (!result) return nullptr;
    for (jsize index = 0; index < static_cast<jsize>(rows.size()); ++index) {
        const auto row = toJava(env, rows[index]);
        if (!row) return nullptr;
        env->SetObjectArrayElement(result, index, row);
        env->DeleteLocalRef(row);
        if (env->ExceptionCheck()) return nullptr;
    }
    return result;
}

void outOfMemory(JNIEnv* env) {
    if (env->ExceptionCheck()) return;
    if (auto type = env->FindClass("java/lang/OutOfMemoryError")) {
        env->ThrowNew(type, "Could not resolve the Wine prefix rules");
        env->DeleteLocalRef(type);
    }
}

} // namespace

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlite_runtime_wine_WineUtils_nativePreparationPlan(
        JNIEnv* env, jclass, jstring wrapper, jstring dxvk, jstring vkd3d, jstring ddraw,
        jstring components, jstring previous, jboolean firstBoot, jboolean arm64EC) {
    try {
        const UtfChars wrapperName(env, wrapper), dxvkVersion(env, dxvk), vkd3dVersion(env, vkd3d);
        const UtfChars ddrawName(env, ddraw), selected(env, components), installed(env, previous);
        const auto plan = winlite::wine::preparationPlan(wrapperName.view(), dxvkVersion.view(),
                vkd3dVersion.view(), ddrawName.view(), selected.view(), installed.view(), firstBoot, arm64EC);
        return toJava(env, plan);
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniFailure&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlite_runtime_wine_WineUtils_nativeRegistryPlan(
        JNIEnv* env, jclass, jint update, jint option, jstring selection, jobjectArray libraries) {
    try {
        const UtfChars selected(env, selection);
        std::vector<std::string> names;
        if (libraries) {
            const jsize count = env->GetArrayLength(libraries);
            names.reserve(count);
            for (jsize index = 0; index < count; ++index) {
                const auto name = static_cast<jstring>(env->GetObjectArrayElement(libraries, index));
                if (env->ExceptionCheck()) return nullptr;
                {
                    const UtfChars text(env, name);
                    names.emplace_back(text.view());
                }
                env->DeleteLocalRef(name);
            }
        }
        return toJava(env, winlite::wine::registryPlan(
                static_cast<winlite::wine::RegistryUpdate>(update), option, selected.view(), names));
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniFailure&) {
    }
    return nullptr;
}
