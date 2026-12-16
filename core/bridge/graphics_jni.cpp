#include <jni.h>

#include <array>
#include <new>
#include <string>
#include <string_view>

#include "jni_chars.h"
#include "graphics/graphics_config.h"

namespace {

using JniFailure = winlite::jni::ReadError;
using UtfChars = winlite::jni::StringChars;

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
        env->ThrowNew(type, "Could not resolve the graphics environment");
    }
}

} // namespace

namespace {
std::string readString(JNIEnv* env, jstring value) {
    if (!value) return {};
    return std::string(UtfChars(env, value).view());
}

winlite::graphics::GpuSpoof readSpoof(JNIEnv* env, jstring vendorId, jstring deviceId,
                                      jstring deviceName, jstring driverId, jstring driverName,
                                      jstring driverInfo, jstring driverVersion) {
    winlite::graphics::GpuSpoof spoof;
    spoof.vendorId = readString(env, vendorId);
    spoof.deviceId = readString(env, deviceId);
    spoof.deviceName = readString(env, deviceName);
    spoof.driverId = readString(env, driverId);
    spoof.driverName = readString(env, driverName);
    spoof.driverInfo = readString(env, driverInfo);
    spoof.driverVersion = readString(env, driverVersion);
    return spoof;
}

jobjectArray toSpoofArray(JNIEnv* env, const winlite::graphics::GpuSpoof& spoof) {
    const std::array<const std::string*, 7> fields{
        &spoof.vendorId, &spoof.deviceId, &spoof.deviceName, &spoof.driverId,
        &spoof.driverName, &spoof.driverInfo, &spoof.driverVersion,
    };
    auto type = env->FindClass("java/lang/String");
    if (!type) return nullptr;
    auto result = env->NewObjectArray(static_cast<jsize>(fields.size()), type, nullptr);
    env->DeleteLocalRef(type);
    if (!result) return nullptr;
    for (jsize index = 0; index < static_cast<jsize>(fields.size()); ++index) {
        auto value = env->NewStringUTF(fields[static_cast<std::size_t>(index)]->c_str());
        if (!value) return nullptr;
        env->SetObjectArrayElement(result, index, value);
        env->DeleteLocalRef(value);
        if (env->ExceptionCheck()) return nullptr;
    }
    return result;
}
} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_GpuSpoof_nativeIsValidId(JNIEnv* env, jclass, jstring value) {
    try {
        return winlite::graphics::GpuSpoof::isValidId(readString(env, value));
    } catch (const JniFailure&) {
        return false;
    }
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_winlator_cmod_core_GpuSpoof_nativeParseId(JNIEnv* env, jclass, jstring value) {
    try {
        return winlite::graphics::GpuSpoof::parseId(readString(env, value));
    } catch (const JniFailure&) {
        return -1;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_GpuSpoof_nativeIsValidDriverVersion(JNIEnv* env, jclass, jstring value) {
    try {
        return winlite::graphics::GpuSpoof::isValidDriverVersion(readString(env, value));
    } catch (const JniFailure&) {
        return false;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_GpuSpoof_nativeSanitizeText(JNIEnv* env, jclass, jstring value) {
    try {
        const auto result = winlite::graphics::GpuSpoof::sanitizeText(readString(env, value));
        return env->NewStringUTF(result.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_GpuSpoof_nativeSanitizeId(JNIEnv* env, jclass, jstring value) {
    try {
        const auto result = winlite::graphics::GpuSpoof::sanitizeId(readString(env, value));
        return env->NewStringUTF(result.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_GpuSpoof_nativeSanitizeVersion(JNIEnv* env, jclass, jstring value) {
    try {
        const auto result = winlite::graphics::GpuSpoof::sanitizeVersion(readString(env, value));
        return env->NewStringUTF(result.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_GpuSpoof_nativeNormalized(
        JNIEnv* env, jclass, jstring vendorId, jstring deviceId, jstring deviceName,
        jstring driverId, jstring driverName, jstring driverInfo, jstring driverVersion) {
    try {
        const auto spoof = readSpoof(
                env, vendorId, deviceId, deviceName, driverId, driverName, driverInfo, driverVersion).normalized();
        return toSpoofArray(env, spoof);
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_GpuSpoof_nativeWriteTo(
        JNIEnv* env, jclass, jstring vendorId, jstring deviceId, jstring deviceName,
        jstring driverId, jstring driverName, jstring driverInfo, jstring driverVersion,
        jstring config) {
    try {
        const auto spoof = readSpoof(
                env, vendorId, deviceId, deviceName, driverId, driverName, driverInfo, driverVersion);
        const auto result = spoof.writeTo(readString(env, config));
        return env->NewStringUTF(result.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_GpuSpoof_nativeFromConfig(JNIEnv* env, jclass, jstring config) {
    try {
        const auto spoof = winlite::graphics::GpuSpoof::fromConfig(readString(env, config));
        return toSpoofArray(env, spoof);
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_GuestGraphicsPreparation_nativeVulkanPatch(
        JNIEnv* env, jclass, jstring version) {
    try {
        const auto patch = winlite::graphics::vulkanPatch(readString(env, version));
        if (patch.empty()) return nullptr;
        return env->NewStringUTF(patch.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_contentdialog_DXVKConfig_nativeVkd3dFeatureLevel(
        JNIEnv* env, jclass, jstring level) {
    try {
        const auto result = winlite::graphics::normalizeVkd3dFeatureLevel(readString(env, level));
        return env->NewStringUTF(result.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_contentdialog_DXVKConfig_nativeDxvkConfigOrDefault(
        JNIEnv* env, jclass, jstring config, jstring fallback) {
    try {
        const auto result = winlite::graphics::dxvkConfigOrDefault(
                readString(env, config), readString(env, fallback));
        return env->NewStringUTF(result.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jfloat JNICALL
Java_com_winlator_cmod_contentdialog_DXVKConfig_nativeAutoLodBias(
        JNIEnv*, jclass, jint gameWidth, jint gameHeight, jint panelWidth, jint panelHeight) {
    return winlite::graphics::autoTextureLodBias(gameWidth, gameHeight, panelWidth, panelHeight);
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_GuestGraphicsPreparation_nativeApplyEnvironment(
        JNIEnv* env, jclass, jobjectArray environment, jstring wrapper, jobjectArray wrapperConfig,
        jobjectArray graphicsConfig, jfloat lodBias, jboolean useDri3, jstring shareDir,
        jstring stateCachePath, jstring sharpnessEffect, jstring sharpnessLevel, jstring sharpnessDenoise,
        jint gpuVendorId) {
    try {
        auto entries = readEntries(env, environment);
        const UtfChars wrapperName(env, wrapper);
        const UtfChars share(env, shareDir);
        const UtfChars cache(env, stateCachePath);

        const bool hasShortcut = sharpnessEffect != nullptr;
        std::string effect, level, denoise;
        if (hasShortcut) {
            effect.assign(UtfChars(env, sharpnessEffect).view());
            if (sharpnessLevel) level.assign(UtfChars(env, sharpnessLevel).view());
            if (sharpnessDenoise) denoise.assign(UtfChars(env, sharpnessDenoise).view());
        }

        winlite::graphics::applyGraphicsEnvironment(
                entries, wrapperName.view(), readEntries(env, wrapperConfig), readEntries(env, graphicsConfig),
                lodBias, useDri3, share.view(), cache.view(), hasShortcut, effect, level, denoise,
                static_cast<std::uint32_t>(gpuVendorId));
        return toJava(env, entries);
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniFailure&) {
        // JNI has already raised an exception.
    }
    return nullptr;
}
