#include <jni.h>

#include <new>
#include <string>
#include <vector>

#include "storage/files/io.h"
#include "save_manager.h"

namespace {

std::string text(JNIEnv* env, jbyteArray value) {
    if (!value) return {};
    auto data = files::bytes(env, value);
    files::check(data.find('\0') == std::string::npos, "Invalid save path or name");
    return data;
}

jobjectArray strings(JNIEnv* env, const std::vector<std::string>& values) {
    auto type = env->FindClass("[B");
    if (!type) return nullptr;
    auto result = env->NewObjectArray(static_cast<jsize>(values.size()), type, nullptr);
    env->DeleteLocalRef(type);
    if (!result) return nullptr;
    for (jsize index = 0; index < static_cast<jsize>(values.size()); ++index) {
        auto value = files::array(env, values[static_cast<std::size_t>(index)]);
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
Java_storage_saves_GameSaveManager_nativeBackup(
        JNIEnv* env, jclass, jbyteArray profile, jbyteArray backupDirectory, jbyteArray mapDirectory, jboolean ownProfile,
        jint kind, jbyteArray protectedArchive, jbyteArray timestamp, jbyteArray game,
        jbyteArray executable, jbyteArray wmClass) {
    try {
        save::BackupRequest request;
        request.profile = text(env, profile);
        request.backupDirectory = text(env, backupDirectory);
        request.mapDirectory = text(env, mapDirectory);
        request.game = text(env, game);
        request.executable = text(env, executable);
        request.wmClass = text(env, wmClass);
        request.protectedArchive = text(env, protectedArchive);
        request.timestamp = text(env, timestamp);
        request.ownProfile = ownProfile;
        request.kind = static_cast<save::BackupKind>(kind);
        const auto result = save::backup(request);
        return strings(env, {
                result.ok ? "1" : "0",
                result.path,
                std::to_string(result.fileCount),
                result.error,
                result.noData ? "1" : "0",
        });
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const std::exception&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_storage_saves_GameSaveManager_nativeRestore(
        JNIEnv* env, jclass, jbyteArray profile, jbyteArray backupDirectory, jbyteArray mapDirectory, jboolean ownProfile,
        jbyteArray archive) {
    try {
        save::RestoreRequest request;
        request.profile = text(env, profile);
        request.backupDirectory = text(env, backupDirectory);
        request.mapDirectory = text(env, mapDirectory);
        request.ownProfile = ownProfile;
        request.archive = text(env, archive);
        const auto result = save::restore(request);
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
Java_storage_saves_GameSaveManager_nativeListBackups(JNIEnv* env, jclass, jbyteArray directory) {
    try {
        return strings(env, save::listBackups(text(env, directory)));
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const std::exception&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_storage_saves_GameSaveManager_nativeGetSaveRoots(
        JNIEnv* env, jclass, jbyteArray directory, jbyteArray profile, jbyteArray game,
        jbyteArray executable, jbyteArray wmClass) {
    try {
        return strings(env, save::getSaveRoots(
                text(env, directory), text(env, profile), text(env, game),
                text(env, executable), text(env, wmClass)));
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const std::exception&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_storage_saves_GameSaveManager_nativeRediscoverSaveRoots(
        JNIEnv* env, jclass, jbyteArray directory, jbyteArray profile, jbyteArray game,
        jbyteArray executable, jbyteArray wmClass) {
    try {
        return strings(env, save::rediscoverSaveRoots(
                text(env, directory), text(env, profile), text(env, game),
                text(env, executable), text(env, wmClass)));
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const std::exception&) {
    }
    return nullptr;
}
