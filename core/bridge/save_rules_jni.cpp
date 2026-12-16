#include <jni.h>

#include <string>
#include <string_view>

#include "jni_chars.h"
#include "save/save_rules.h"

namespace {

using JniFailure = winlite::jni::ReadError;
using UtfChars = winlite::jni::StringChars;

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_GameSaveManager_nativeKindOf(JNIEnv* env, jclass, jstring fileName) {
    try {
        const auto value = winlite::save::backupKind(UtfChars(env, fileName).view());
        return env->NewStringUTF(value.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_GameSaveManager_nativeSanitizeName(JNIEnv* env, jclass, jstring name) {
    try {
        std::string value;
        if (name) {
            const UtfChars chars(env, name);
            value.assign(chars.view());
        }
        const auto safe = winlite::save::directoryName(value);
        return env->NewStringUTF(safe.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}
