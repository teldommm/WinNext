#include <jni.h>

#include <string>

#include "launch/gamepad_mode.h"

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_winhandler_GamepadMode_nativeFromSettings(
        JNIEnv*, jclass, jboolean exclusive, jint inputType) {
    return winlite::launch::gamepadModeFromSettings(exclusive, inputType);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_winhandler_GamepadMode_nativeRegistryValue(JNIEnv* env, jclass, jint mode) {
    const auto value = winlite::launch::gamepadRegistryValue(mode);
    if (value.empty()) return nullptr;
    return env->NewStringUTF(value.c_str());
}
