#pragma once

#include <cstdint>
#include <string>
#include <string_view>
#include <vector>

namespace save {

enum class BackupKind : std::int32_t {
    Manual = 0,
    Automatic = 1,
    BeforeRestore = 2,
};

struct BackupRequest {
    std::string profile;
    std::string backupDirectory;
    std::string game;
    std::string executable;
    std::string wmClass;
    std::string protectedArchive;
    std::string timestamp;
    BackupKind kind = BackupKind::Manual;
    bool ownProfile = false;
};

struct BackupResult {
    bool ok = false;
    std::string path;
    int fileCount = 0;
    bool wholeProfile = false;
    bool noData = false;
    std::string error;
};

struct RestoreRequest {
    std::string profile;
    std::string backupDirectory;
    std::string archive;
    std::string game;
    std::string executable;
    std::string wmClass;
    bool ownProfile = false;
    bool sharedProfile = false;
};

struct RestoreResult {
    bool ok = false;
    int fileCount = 0;
    std::string error;
};

BackupResult backup(const BackupRequest& request);
RestoreResult restore(const RestoreRequest& request);

// Backup names (without directory) ending in .zip, newest first.
std::vector<std::string> listBackups(std::string_view directory);

std::vector<std::string> getSaveRoots(std::string_view directory, std::string_view profile,
                                      std::string_view game, std::string_view executable,
                                      std::string_view wmClass);
std::vector<std::string> rediscoverSaveRoots(std::string_view directory,
                                             std::string_view profile,
                                             std::string_view game, std::string_view executable,
                                             std::string_view wmClass);

// 0 = no source/target no-op, 1 = renamed, 2 = target exists, 3 = rename failed.
int renameBackupDirectory(std::string_view backupsRoot, std::string_view oldName,
                          std::string_view newName);

} // namespace save
