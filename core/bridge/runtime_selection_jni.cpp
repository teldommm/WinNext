#include <jni.h>

#include <new>
#include <optional>
#include <string>
#include <string_view>
#include <vector>

#include "jni_chars.h"
#include "launch/runtime_selection.h"

namespace {

using JniFailure = winlite::jni::ReadError;
using UtfChars = winlite::jni::StringChars;

void outOfMemory(JNIEnv* env) {
    if (env->ExceptionCheck()) return;
    if (auto type = env->FindClass("java/lang/OutOfMemoryError")) {
        env->ThrowNew(type, "Could not resolve runtime selection");
    }
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_RuntimeSelection_nativeWrapperConfig(
        JNIEnv* env, jclass, jstring selected, jstring container, jstring defaultConfig,
        jstring dxvkDefault, jstring vkd3dDefault) {
    try {
        const UtfChars selectedConfig(env, selected);
        const UtfChars containerConfig(env, container);
        const UtfChars fallbackConfig(env, defaultConfig);
        const UtfChars dxvk(env, dxvkDefault);
        const UtfChars vkd3d(env, vkd3dDefault);
        return env->NewStringUTF(winlite::runtime::compatibleWrapperConfig(
                selectedConfig.view(), containerConfig.view(), fallbackConfig.view(), dxvk.view(),
                vkd3d.view()).c_str());
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniFailure&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_RuntimeSelection_nativeSelectX64Translator(
        JNIEnv* env, jclass, jboolean box64EC, jboolean explicitEmulator64, jstring current) {
    try {
        const auto selection = winlite::runtime::selectX64Translator(
                box64EC, explicitEmulator64, UtfChars(env, current).view());
        auto type = env->FindClass("java/lang/String");
        if (!type) return nullptr;
        auto result = env->NewObjectArray(2, type, nullptr);
        env->DeleteLocalRef(type);
        if (!result) return nullptr;
        auto wanted = env->NewStringUTF(selection.wanted.c_str());
        if (!wanted) return nullptr;
        env->SetObjectArrayElement(result, 0, wanted);
        env->DeleteLocalRef(wanted);
        auto replace = env->NewStringUTF(selection.replace ? "1" : "0");
        if (!replace) return nullptr;
        env->SetObjectArrayElement(result, 1, replace);
        env->DeleteLocalRef(replace);
        return result;
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniFailure&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_directaudio_DirectAudioDriver_nativeFlavorOf(JNIEnv* env, jclass, jstring wineVersion) {
    try {
        if (!wineVersion) return 0;
        return winlite::runtime::directAudioFlavor(UtfChars(env, wineVersion).view());
    } catch (const JniFailure&) {
        return 0;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_RuntimeSelection_nativeResolveAudioDriver(
        JNIEnv* env, jclass, jstring containerDriver, jstring selectedDriver, jstring wineIdentifier) {
    try {
        const UtfChars containerConfig(env, containerDriver);
        const UtfChars selectedConfig(env, selectedDriver);
        const UtfChars identifier(env, wineIdentifier);
        const auto value = winlite::runtime::resolveAudioDriver(
                containerConfig.view(), selectedConfig.view(), identifier.view());
        return env->NewStringUTF(value.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_RuntimeSelection_nativeNormalizeAudioDriver(JNIEnv* env, jclass, jstring audioDriver) {
    try {
        std::string value;
        if (audioDriver) value.assign(UtfChars(env, audioDriver).view());
        return env->NewStringUTF(winlite::runtime::normalizeAudioDriver(value).c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}


namespace {

std::optional<std::string> optionalString(JNIEnv* env, jstring value) {
    if (!value) return std::nullopt;
    return std::string(UtfChars(env, value).view());
}

std::vector<std::string> readStrings(JNIEnv* env, jobjectArray array) {
    std::vector<std::string> values;
    if (!array) return values;
    const auto count = env->GetArrayLength(array);
    for (jsize index = 0; index < count; ++index) {
        auto element = static_cast<jstring>(env->GetObjectArrayElement(array, index));
        if (!element) throw JniFailure{};
        values.emplace_back(UtfChars(env, element).view());
        env->DeleteLocalRef(element);
    }
    return values;
}

jobjectArray toJavaStrings(JNIEnv* env, const std::vector<std::string>& values) {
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

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_RuntimeSelection_nativeWineIdentifier(
        JNIEnv* env, jclass, jstring runtimeIdArg, jstring mainIdArg, jboolean hasProfile) {
    try {
        const UtfChars runtimeId(env, runtimeIdArg);
        const UtfChars mainId(env, mainIdArg);
        const auto result = winlite::runtime::wineIdentifier(runtimeId.view(), mainId.view(), hasProfile);
        return env->NewStringUTF(result.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_RuntimeSelection_nativeSelectWine(
        JNIEnv* env, jclass, jstring runtimeIdArg, jstring mainIdArg, jstring mainTypeArg,
        jstring mainVersionArg, jstring mainArchArg, jstring mainPathArg, jboolean hasProfile,
        jboolean profileRemote, jstring profileEntryNameArg, jstring profilePathArg,
        jobjectArray installedCandidatesArg, jobjectArray wineEntriesArg, jboolean protonInstalled,
        jstring protonPathArg, jobjectArray parsedArg) {
    try {
        const UtfChars runtimeId(env, runtimeIdArg);
        const UtfChars mainId(env, mainIdArg);
        const UtfChars mainType(env, mainTypeArg);
        const UtfChars mainVersion(env, mainVersionArg);
        const UtfChars mainArch(env, mainArchArg);
        const UtfChars mainPath(env, mainPathArg);
        const UtfChars profileEntryName(env, profileEntryNameArg);
        const UtfChars profilePath(env, profilePathArg);
        const UtfChars protonPath(env, protonPathArg);
        const auto installedCandidates = readStrings(env, installedCandidatesArg);
        const auto wineEntries = readStrings(env, wineEntriesArg);
        std::optional<std::vector<std::string>> parsed;
        if (parsedArg) parsed = readStrings(env, parsedArg);

        const auto selection = winlite::runtime::selectWine(
                runtimeId.view(), mainId.view(), mainType.view(), mainVersion.view(), mainArch.view(),
                mainPath.view(), hasProfile, profileRemote, profileEntryName.view(), profilePath.view(),
                installedCandidates, wineEntries, protonInstalled, protonPath.view(),
                parsed ? &*parsed : nullptr);
        return toJavaStrings(env, {selection.type, selection.version, selection.subversion,
                                   selection.arch, selection.path});
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniFailure&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_RuntimeSelection_nativeSelectGraphics(
        JNIEnv* env, jclass, jboolean arm64, jstring driverArg, jstring driverConfigArg,
        jstring wrapperArg, jstring wrapperConfigArg, jstring shortcutDriverArg,
        jstring shortcutDriverConfigArg, jstring shortcutWrapperArg, jstring shortcutWrapperConfigArg,
        jstring defaultConfigArg, jstring dxvkDefaultArg, jstring vkd3dDefaultArg) {
    try {
        const UtfChars driver(env, driverArg);
        const UtfChars driverConfig(env, driverConfigArg);
        const UtfChars wrapper(env, wrapperArg);
        const UtfChars wrapperConfig(env, wrapperConfigArg);
        const UtfChars defaultConfig(env, defaultConfigArg);
        const UtfChars dxvkDefault(env, dxvkDefaultArg);
        const UtfChars vkd3dDefault(env, vkd3dDefaultArg);
        const auto shortcutDriver = optionalString(env, shortcutDriverArg);
        const auto shortcutDriverConfig = optionalString(env, shortcutDriverConfigArg);
        const auto shortcutWrapper = optionalString(env, shortcutWrapperArg);
        const auto shortcutWrapperConfig = optionalString(env, shortcutWrapperConfigArg);

        const auto selection = winlite::runtime::selectGraphics(
                arm64, driver.view(), driverConfig.view(), wrapper.view(), wrapperConfig.view(),
                shortcutDriver ? &*shortcutDriver : nullptr,
                shortcutDriverConfig ? &*shortcutDriverConfig : nullptr,
                shortcutWrapper ? &*shortcutWrapper : nullptr,
                shortcutWrapperConfig ? &*shortcutWrapperConfig : nullptr,
                defaultConfig.view(), dxvkDefault.view(), vkd3dDefault.view());
        return toJavaStrings(env, {selection.driver, selection.driverConfig, selection.wrapper,
                                   selection.wrapperConfig});
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniFailure&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_RuntimeSelection_nativeStoredEmulator(
        JNIEnv* env, jclass, jboolean arm64, jstring choiceArg) {
    try {
        const UtfChars choice(env, choiceArg);
        return env->NewStringUTF(winlite::runtime::storedEmulator(arm64, choice.view()).c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_RuntimeSelection_nativeResolveTarget(
        JNIEnv* env, jclass, jint containerId, jstring shortcutNameArg, jint metadataContainerId,
        jstring metadataNameArg) {
    try {
        const UtfChars shortcutName(env, shortcutNameArg);
        const UtfChars metadataName(env, metadataNameArg);
        const auto selection = winlite::runtime::resolveTarget(
                containerId, shortcutName.view(), metadataContainerId, metadataName.view());
        return toJavaStrings(env, {std::to_string(selection.containerId), selection.shortcutName});
    } catch (const JniFailure&) {
        return nullptr;
    }
}
