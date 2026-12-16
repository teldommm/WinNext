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
Java_com_winlator_cmod_xenvironment_components_GuestProgramLauncherComponent_nativeTranslatorInstallPlan(
        JNIEnv* env, jclass, jboolean arm64EC, jstring storedBox, jstring requestedBox,
        jboolean boxPresent, jstring storedFex, jstring requestedFex,
        jboolean fexPrefixReady, jboolean fexUnixReady) {
    try {
        const UtfChars oldBox(env, storedBox), newBox(env, requestedBox);
        const UtfChars oldFex(env, storedFex), newFex(env, requestedFex);
        return winlite::launch::translatorInstallPlan(arm64EC, oldBox.view(), newBox.view(), boxPresent,
                oldFex.view(), newFex.view(), fexPrefixReady, fexUnixReady);
    } catch (const JniFailure&) {
        return 0;
    }
}
