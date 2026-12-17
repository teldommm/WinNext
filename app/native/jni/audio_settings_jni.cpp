#include <jni.h>

#include <new>
#include <string>
#include <string_view>

#include "jni_chars.h"
#include "launch/audio_settings.h"

namespace {

using JniFailure = winlite::jni::ReadError;
using UtfChars = winlite::jni::StringChars;

std::string optionalString(JNIEnv* env, jstring value) {
    if (!value) return {};
    return std::string(UtfChars(env, value).view());
}

winlite::Entries readEntries(JNIEnv* env, jobjectArray array) {
    winlite::Entries entries;
    if (!array) return entries;
    const auto count = env->GetArrayLength(array);
    for (jsize index = 0; index < count; ++index) {
        auto value = static_cast<jstring>(env->GetObjectArrayElement(array, index));
        if (!value) throw JniFailure{};
        {
            UtfChars text(env, value);
            auto view = text.view();
            auto separator = view.find('=');
            if (separator != std::string_view::npos && separator > 0) {
                entries.put(view.substr(0, separator), view.substr(separator + 1));
            }
        }
        env->DeleteLocalRef(value);
    }
    return entries;
}

jobjectArray toJava(JNIEnv* env, const winlite::Entries& entries) {
    auto type = env->FindClass("java/lang/String");
    if (!type) return nullptr;
    auto result = env->NewObjectArray(static_cast<jsize>(entries.items().size()), type, nullptr);
    env->DeleteLocalRef(type);
    if (!result) return nullptr;
    jsize index = 0;
    for (const auto& [name, value] : entries.items()) {
        auto entry = env->NewStringUTF((name + '=' + value).c_str());
        if (!entry) return nullptr;
        env->SetObjectArrayElement(result, index++, entry);
        env->DeleteLocalRef(entry);
        if (env->ExceptionCheck()) return nullptr;
    }
    return result;
}

void outOfMemory(JNIEnv* env) {
    if (env->ExceptionCheck()) return;
    if (auto type = env->FindClass("java/lang/OutOfMemoryError")) {
        env->ThrowNew(type, "Could not resolve audio output settings");
    }
}

} // namespace

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_AudioOutputSettings_nativeApplyAudio(
        JNIEnv* env, jclass, jobjectArray environment, jstring driver, jstring api, jstring buffer,
        jstring latency) {
    try {
        auto entries = readEntries(env, environment);
        const auto driverValue = optionalString(env, driver);
        const auto apiValue = optionalString(env, api);
        const auto bufferValue = optionalString(env, buffer);
        const auto latencyValue = optionalString(env, latency);
        winlite::launch::applyAudioOutput(entries, driverValue, apiValue, bufferValue, latencyValue);
        return toJava(env, entries);
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniFailure&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_core_AudioOutputSettings_nativeBufferSize(JNIEnv* env, jclass, jstring value) {
    try {
        return winlite::launch::audioBufferSize(optionalString(env, value));
    } catch (const JniFailure&) {
        return 0;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_core_AudioOutputSettings_nativeLatencyMs(JNIEnv* env, jclass, jstring value) {
    try {
        return winlite::launch::audioLatencyMs(optionalString(env, value));
    } catch (const JniFailure&) {
        return 0;
    }
}
