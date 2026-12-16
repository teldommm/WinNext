#include <jni.h>

#include <new>
#include <string>
#include <string_view>
#include <vector>

#include "jni_chars.h"
#include "wine/wine_prefix.h"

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

jstring newString(JNIEnv* env, const std::string& value) {
    return env->NewStringUTF(value.c_str());
}

void outOfMemory(JNIEnv* env) {
    if (env->ExceptionCheck()) return;
    if (auto type = env->FindClass("java/lang/OutOfMemoryError")) {
        env->ThrowNew(type, "Could not resolve the Wine prefix rules");
    }
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeWrapperKey(
        JNIEnv* env, jclass, jstring wrapper, jstring version, jstring vkd3dVersion, jstring ddrawWrapper) {
    try {
        const UtfChars name(env, wrapper);
        const UtfChars dxvk(env, version);
        const UtfChars vkd3d(env, vkd3dVersion);
        const UtfChars ddraw(env, ddrawWrapper);
        return newString(env, winlite::wine::wrapperKey(name.view(), dxvk.view(), vkd3d.view(), ddraw.view()));
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniFailure&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeUsesDxvk(JNIEnv* env, jclass, jstring wrapper) {
    try {
        return winlite::wine::usesDxvk(UtfChars(env, wrapper).view());
    } catch (const JniFailure&) {
        return false;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeNeedsD8VK(JNIEnv* env, jclass, jstring dxvkEntry) {
    try {
        return winlite::wine::needsD8VK(UtfChars(env, dxvkEntry).view());
    } catch (const JniFailure&) {
        return false;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeWined3dRestoreDlls(JNIEnv* env, jclass) {
    try {
        return toJava(env, winlite::wine::wined3dRestoreDlls());
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeVkd3dNoneRestoreDlls(JNIEnv* env, jclass) {
    try {
        return toJava(env, winlite::wine::vkd3dNoneRestoreDlls());
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeDdrawNoneRestoreDlls(JNIEnv* env, jclass) {
    try {
        return toJava(env, winlite::wine::ddrawNoneRestoreDlls());
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    }
    return nullptr;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeIsDdrawNone(JNIEnv* env, jclass, jstring ddrawWrapper) {
    try {
        return winlite::wine::isDdrawNone(UtfChars(env, ddrawWrapper).view());
    } catch (const JniFailure&) {
        return false;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeIsCncDdraw(JNIEnv* env, jclass, jstring ddrawWrapper) {
    try {
        return winlite::wine::isCncDdraw(UtfChars(env, ddrawWrapper).view());
    } catch (const JniFailure&) {
        return false;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeServiceStartValues(JNIEnv* env, jclass, jint startupSelection) {
    try {
        return toJava(env, winlite::wine::serviceStartValues(startupSelection));
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeDirect3dOverrideDlls(JNIEnv* env, jclass) {
    try {
        return toJava(env, winlite::wine::direct3dOverrideDlls());
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeXinputOverrideDlls(JNIEnv* env, jclass) {
    try {
        return toJava(env, winlite::wine::xinputOverrideDlls());
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    }
    return nullptr;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeShouldOverrideOpenGl32(
        JNIEnv* env, jclass, jboolean arm64EC, jstring renderer) {
    try {
        return winlite::wine::shouldOverrideOpenGl32(arm64EC, UtfChars(env, renderer).view());
    } catch (const JniFailure&) {
        return false;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeAudioFilterClsid(JNIEnv* env, jclass) {
    return newString(env, winlite::wine::audioFilterClsid());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeAudioFilterData(JNIEnv* env, jclass) {
    return newString(env, winlite::wine::audioFilterData());
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeAudioFilterRegistryKeys(JNIEnv* env, jclass) {
    try {
        return toJava(env, winlite::wine::audioFilterRegistryKeys());
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeXaudioLibraries(JNIEnv* env, jclass) {
    try {
        std::vector<std::string> rows;
        for (const auto& entry : winlite::wine::xaudioLibraries()) {
            rows.push_back(entry.classId + '\t' + entry.library);
        }
        return toJava(env, rows);
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeWinComponentChanges(
        JNIEnv* env, jclass, jstring config, jstring previous, jboolean firstBoot) {
    try {
        const UtfChars configText(env, config);
        const UtfChars previousText(env, previous);
        std::vector<std::string> rows;
        for (const auto& change : winlite::wine::winComponentChanges(configText.view(), previousText.view(), firstBoot)) {
            rows.push_back(change.identifier + '|' + (change.useNative ? "1" : "0"));
        }
        return toJava(env, rows);
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniFailure&) {
    }
    return nullptr;
}


extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeIsDosDriveName(JNIEnv* env, jclass, jstring name) {
    try {
        return winlite::wine::isDosDriveName(UtfChars(env, name).view());
    } catch (const JniFailure&) {
        return false;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeIsLegacyStoragePath(JNIEnv* env, jclass, jstring path) {
    try {
        return winlite::wine::isLegacyStoragePath(UtfChars(env, path).view());
    } catch (const JniFailure&) {
        return false;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeLowerDriveLetter(JNIEnv* env, jclass, jstring letter) {
    try {
        return newString(env, winlite::wine::lowerDriveLetter(UtfChars(env, letter).view()));
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeStartupSelectionValue(JNIEnv* env, jclass, jstring selection) {
    try {
        if (!selection) return winlite::wine::startupSelectionValue({});
        return winlite::wine::startupSelectionValue(UtfChars(env, selection).view());
    } catch (const JniFailure&) {
        return 0;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeSystemRegistryTweaks(JNIEnv* env, jclass) {
    try {
        return toJava(env, winlite::wine::systemRegistryTweaks());
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeWindowMetricFonts(JNIEnv* env, jclass) {
    try {
        return toJava(env, winlite::wine::windowMetricFonts());
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeJoystickRegistryNames(JNIEnv* env, jclass) {
    try {
        return toJava(env, winlite::wine::joystickRegistryNames());
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    }
    return nullptr;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeWinComponentOverrideValue(JNIEnv* env, jclass, jboolean useNative) {
    return newString(env, winlite::wine::winComponentOverrideValue(useNative));
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeWinComponentRegistryKind(JNIEnv* env, jclass, jstring identifier) {
    try {
        return winlite::wine::winComponentRegistryKind(UtfChars(env, identifier).view());
    } catch (const JniFailure&) {
        return 0;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeWinComponentAudioDirectory(JNIEnv* env, jclass, jboolean useNative) {
    return newString(env, winlite::wine::winComponentAudioDirectory(useNative));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeWinComponentDllName(JNIEnv* env, jclass, jstring name) {
    try {
        return newString(env, winlite::wine::winComponentDllName(UtfChars(env, name).view()));
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeWineBuiltinDllDirectory(JNIEnv* env, jclass, jboolean arm64EC) {
    return newString(env, winlite::wine::wineBuiltinDllDirectory(arm64EC));
}


extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeUsesWined3d(JNIEnv* env, jclass, jstring wrapper) {
    try {
        return winlite::wine::usesWined3d(UtfChars(env, wrapper).view());
    } catch (const JniFailure&) {
        return false;
    }
}


extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeDxvkEntry(JNIEnv* env, jclass, jstring version) {
    try {
        return newString(env, winlite::wine::dxvkEntry(UtfChars(env, version).view()));
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeVkd3dEntry(JNIEnv* env, jclass, jstring version) {
    try {
        return newString(env, winlite::wine::vkd3dEntry(UtfChars(env, version).view()));
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeIsVkd3dNone(JNIEnv* env, jclass, jstring entry) {
    try {
        return winlite::wine::isVkd3dNone(UtfChars(env, entry).view());
    } catch (const JniFailure&) {
        return false;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_WineUtils_nativeWinePrefixExtractPath(
        JNIEnv* env, jclass, jboolean win64, jstring path) {
    try {
        const auto mapped = winlite::wine::winePrefixExtractPath(win64, UtfChars(env, path).view());
        if (!mapped) return nullptr;
        return newString(env, *mapped);
    } catch (const JniFailure&) {
        return nullptr;
    }
}
