#include <jni.h>

#include <new>
#include <string>
#include <vector>

#include "jni_chars.h"
#include "launch/guest_launcher.h"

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
        auto value = env->NewStringUTF(values[static_cast<std::size_t>(index)].c_str());
        if (!value) return nullptr;
        env->SetObjectArrayElement(result, index, value);
        env->DeleteLocalRef(value);
        if (env->ExceptionCheck()) return nullptr;
    }
    return result;
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_xenvironment_components_GuestProgramLauncherComponent_nativeFexcoreTargetPath(
        JNIEnv* env, jclass, jstring system32, jstring unixLibraryDirectory, jstring relativeName) {
    try {
        const UtfChars system32Chars(env, system32);
        const UtfChars unixChars(env, unixLibraryDirectory);
        const UtfChars relativeChars(env, relativeName);
        const auto target = winlite::launch::fexcoreTargetPath(
                system32Chars.view(), unixChars.view(), relativeChars.view());
        if (!target) return nullptr;
        return env->NewStringUTF(target->c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_xenvironment_components_GuestProgramLauncherComponent_nativePreloadList(
        JNIEnv* env, jclass, jstring guestLibraryDirectory, jstring fakeInputLibrary) {
    try {
        const UtfChars librariesChars(env, guestLibraryDirectory);
        const UtfChars fakeInputChars(env, fakeInputLibrary);
        return toJava(env, winlite::launch::guestPreloadList(librariesChars.view(), fakeInputChars.view()));
    } catch (const std::bad_alloc&) {
        if (auto type = env->FindClass("java/lang/OutOfMemoryError")) {
            env->ThrowNew(type, "Could not build guest preload list");
        }
    } catch (const JniFailure&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_xenvironment_components_GuestProgramLauncherComponent_nativeBoxTranslatorUpdate(
        JNIEnv* env, jclass, jboolean arm64EC, jstring storedVersion, jstring targetVersion) {
    try {
        const UtfChars storedChars(env, storedVersion);
        const UtfChars targetChars(env, targetVersion);
        return static_cast<jint>(winlite::launch::boxTranslatorUpdate(
                arm64EC, storedChars.view(), targetChars.view()));
    } catch (const JniFailure&) {
        return 0;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_xenvironment_components_GuestProgramLauncherComponent_nativeFexcoreUpdateRequired(
        JNIEnv* env, jclass, jstring storedVersion, jstring targetVersion,
        jboolean profilePresent, jboolean profileApplied,
        jboolean storedUnixLibrariesFlag, jboolean unixProbeExists) {
    try {
        const UtfChars storedChars(env, storedVersion);
        const UtfChars targetChars(env, targetVersion);
        return winlite::launch::fexcoreUpdateRequired(
                storedChars.view(), targetChars.view(), profilePresent, profileApplied,
                storedUnixLibrariesFlag, unixProbeExists);
    } catch (const JniFailure&) {
        return false;
    }
}
