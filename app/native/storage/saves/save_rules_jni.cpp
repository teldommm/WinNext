#include <jni.h>

#include <string>
#include <string_view>

#include "jni/jni_chars.h"
#include "save_rules.h"

namespace {

using JniFailure = jni::ReadError;
using UtfChars = jni::StringChars;

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_storage_saves_GameSaveManager_nativeKindOf(JNIEnv* env, jclass, jstring fileName) {
    try {
        const auto value = save::backupKind(UtfChars(env, fileName).view());
        return env->NewStringUTF(value.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_storage_saves_GameSaveManager_nativeSanitizeName(JNIEnv* env, jclass, jstring name) {
    try {
        std::string value;
        if (name) {
            const UtfChars chars(env, name);
            value.assign(chars.view());
        }
        const auto safe = save::directoryName(value);
        return env->NewStringUTF(safe.c_str());
    } catch (const JniFailure&) {
        return nullptr;
    }
}
