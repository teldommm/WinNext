#include <jni.h>

#include <new>
#include <string>
#include <vector>

#include "jni_chars.h"
#include "save/save_manager.h"

namespace {

std::string text(JNIEnv* env, jstring value) {
    if (!value) return {};
    return std::string(winlite::jni::StringChars(env, value).view());
}

jobjectArray strings(JNIEnv* env, const std::vector<std::string>& values) {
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

void outOfMemory(JNIEnv* env) {
    if (env->ExceptionCheck()) return;
    if (auto type = env->FindClass("java/lang/OutOfMemoryError")) {
        env->ThrowNew(type, "Could not process save management request");
    }
}

} // namespace

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_GameSaveManager_nativeBackup(
        JNIEnv* env, jclass, jstring profile, jstring backupDirectory, jboolean ownProfile,
        jint kind, jstring protectedArchive, jstring timestamp, jstring game,
        jstring executable, jstring wmClass) {
    try {
        winlite::save::BackupRequest request;
        request.profile = text(env, profile);
        request.backupDirectory = text(env, backupDirectory);
        request.game = text(env, game);
        request.executable = text(env, executable);
        request.wmClass = text(env, wmClass);
        request.protectedArchive = text(env, protectedArchive);
        request.timestamp = text(env, timestamp);
        request.ownProfile = ownProfile;
        request.kind = static_cast<winlite::save::BackupKind>(kind);
        const auto result = winlite::save::backup(request);
        return strings(env, {
                result.ok ? "1" : "0",
                result.path,
                std::to_string(result.fileCount),
                result.wholeProfile ? "1" : "0",
                result.error,
        });
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const std::exception&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_GameSaveManager_nativeRestore(
        JNIEnv* env, jclass, jstring profile, jstring backupDirectory, jboolean ownProfile,
        jstring archive, jstring game, jstring executable, jstring wmClass) {
    try {
        winlite::save::RestoreRequest request;
        request.profile = text(env, profile);
        request.backupDirectory = text(env, backupDirectory);
        request.ownProfile = ownProfile;
        request.archive = text(env, archive);
        request.game = text(env, game);
        request.executable = text(env, executable);
        request.wmClass = text(env, wmClass);
        const auto result = winlite::save::restore(request);
        return strings(env, {
                result.ok ? "1" : "0",
                std::to_string(result.fileCount),
                result.error,
        });
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const std::exception&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_GameSaveManager_nativeListBackups(JNIEnv* env, jclass, jstring directory) {
    try {
        return strings(env, winlite::save::listBackups(text(env, directory)));
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const std::exception&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_GameSaveManager_nativeGetSaveRoots(
        JNIEnv* env, jclass, jstring directory, jstring profile, jstring game,
        jstring executable, jstring wmClass) {
    try {
        return strings(env, winlite::save::getSaveRoots(
                text(env, directory), text(env, profile), text(env, game),
                text(env, executable), text(env, wmClass)));
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const std::exception&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_GameSaveManager_nativeRediscoverSaveRoots(
        JNIEnv* env, jclass, jstring directory, jstring profile, jstring game,
        jstring executable, jstring wmClass) {
    try {
        return strings(env, winlite::save::rediscoverSaveRoots(
                text(env, directory), text(env, profile), text(env, game),
                text(env, executable), text(env, wmClass)));
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const std::exception&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_core_GameSaveManager_nativeRenameBackupDirectory(
        JNIEnv* env, jclass, jstring backupsRoot, jstring oldName, jstring newName) {
    try {
        return winlite::save::renameBackupDirectory(
                text(env, backupsRoot), text(env, oldName), text(env, newName));
    } catch (const std::exception&) {
        return 3;
    }
}
