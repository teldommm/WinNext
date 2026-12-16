#include <jni.h>

#include <string>
#include <string_view>
#include <vector>

#include "jni_chars.h"
#include "container/container_rules.h"

namespace {

using JniFailure = winlite::jni::ReadError;
using UtfChars = winlite::jni::StringChars;

jstring newString(JNIEnv* env, const std::string& value) {
    return env->NewStringUTF(value.c_str());
}

jobjectArray stringArray(JNIEnv* env, const std::vector<std::string>& values) {
    auto type = env->FindClass("java/lang/String");
    if (!type) return nullptr;
    auto result = env->NewObjectArray(static_cast<jsize>(values.size()), type, nullptr);
    env->DeleteLocalRef(type);
    if (!result) return nullptr;
    for (jsize index = 0; index < static_cast<jsize>(values.size()); ++index) {
        auto value = newString(env, values[static_cast<std::size_t>(index)]);
        if (!value) return nullptr;
        env->SetObjectArrayElement(result, index, value);
        env->DeleteLocalRef(value);
        if (env->ExceptionCheck()) return nullptr;
    }
    return result;
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_container_ContainerManager_nativeContainerDirectoryName(
        JNIEnv* env, jclass, jstring user, jint id) {
    try {
        return newString(env, winlite::container::containerDirectoryName(UtfChars(env, user).view(), id));
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_container_ContainerManager_nativeContainerIdFromDirectoryName(
        JNIEnv* env, jclass, jstring user, jstring directoryName) {
    try {
        return winlite::container::containerIdFromDirectoryName(
                UtfChars(env, user).view(), UtfChars(env, directoryName).view());
    } catch (const JniFailure&) {
        return -1;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_container_ContainerManager_nativeNextAvailableContainerId(
        JNIEnv* env, jclass, jstring home, jstring user, jint maximumId) {
    try {
        const UtfChars homeChars(env, home);
        const UtfChars userChars(env, user);
        return winlite::container::nextAvailableContainerId(homeChars.view(), userChars.view(), maximumId);
    } catch (const JniFailure&) {
        return 0;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_container_ContainerManager_nativeReserveContainerDirectory(
        JNIEnv* env, jclass, jstring home, jstring user, jint maximumId) {
    try {
        const UtfChars homeChars(env, home);
        const UtfChars userChars(env, user);
        return winlite::container::reserveContainerDirectory(homeChars.view(), userChars.view(), maximumId);
    } catch (const JniFailure&) {
        return 0;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_container_ContainerManager_nativeRemoveContainerDirectory(
        JNIEnv* env, jclass, jstring path) {
    try {
        return winlite::container::removeContainerDirectory(UtfChars(env, path).view());
    } catch (const JniFailure&) {
        return false;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_container_ContainerManager_nativeActivateContainerAlias(
        JNIEnv* env, jclass, jstring home, jstring user, jstring containerName) {
    try {
        const UtfChars homeChars(env, home);
        const UtfChars userChars(env, user);
        const UtfChars nameChars(env, containerName);
        return static_cast<jint>(winlite::container::activateContainerAlias(
                homeChars.view(), userChars.view(), nameChars.view()));
    } catch (const JniFailure&) {
        return static_cast<jint>(winlite::container::ContainerAliasResult::CleanupFailed);
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_container_ContainerManager_nativeContainerSystem32Source(
        JNIEnv* env, jclass, jboolean arm64EC) {
    return newString(env, winlite::container::containerSystem32Source(arm64EC));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_container_ContainerManager_nativeContainerPatternAsset(
        JNIEnv* env, jclass, jstring wineVersion) {
    try {
        return newString(env, winlite::container::containerPatternAsset(UtfChars(env, wineVersion).view()));
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_container_ContainerManager_nativeCommonDllCopyPlan(
        JNIEnv* env, jclass, jstring libraryDirectory, jstring targetDirectory,
        jstring source, jboolean arm64EC) {
    try {
        const UtfChars library(env, libraryDirectory);
        const UtfChars target(env, targetDirectory);
        const UtfChars sourceName(env, source);
        const auto plan = winlite::container::commonDllCopyPlan(
                library.view(), target.view(), sourceName.view(), arm64EC);
        if (!plan) return nullptr;
        std::vector<std::string> flat;
        flat.reserve(plan->size() * 2);
        for (const auto& copy : *plan) {
            flat.push_back(copy.source);
            flat.push_back(copy.target);
        }
        return stringArray(env, flat);
    } catch (const JniFailure&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_container_ContainerManager_nativeDuplicateContainerFields(JNIEnv* env, jclass) {
    return stringArray(env, winlite::container::duplicateContainerFields());
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_container_Container_nativeParseDrives(JNIEnv* env, jclass, jstring drives) {
    try {
        const auto pairs = winlite::container::parseDrives(UtfChars(env, drives).view());
        std::vector<std::string> flat;
        flat.reserve(pairs.size() * 2);
        for (const auto& [letter, path] : pairs) {
            flat.push_back(letter);
            flat.push_back(path);
        }
        return stringArray(env, flat);
    } catch (const JniFailure&) {
        return nullptr;
    }
}
