// Host regression test. Link save_manager.cpp, save_rules.cpp and files/zip.cpp
// and platform/owned_descriptor.cpp with libarchive and zlib; no Android runtime or user data is needed.
#include "storage/saves/save_manager.h"
#include <cassert>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <unistd.h>

namespace fs = std::filesystem;
static void write(const fs::path& path, const char* text) {
    fs::create_directories(path.parent_path());
    std::ofstream(path) << text;
}
static std::string read(const fs::path& path) {
    std::ifstream input(path);
    return {std::istreambuf_iterator<char>(input), {}};
}
int main() {
    const auto root = fs::temp_directory_path() / ("winnext-save-test-" + std::to_string(getpid()));
    const auto profile = root / "profile";
    const auto backups = root / "backups";
    fs::create_directories(profile);
    save::BackupRequest request;
    request.profile = profile.string();
    request.backupDirectory = backups.string();
    request.timestamp = "test";
    request.kind = save::BackupKind::BeforeRestore;
    request.game = "GameA";
    auto empty = save::backup(request);
    assert(!empty.ok && empty.noData);
    write(profile / "Documents/GameA/save.dat", "first");
    write(profile / "Documents/GameB/save.dat", "second");
    auto safety = save::backup(request);
    assert(safety.ok && !safety.noData && safety.wholeProfile && safety.fileCount == 2);
    // Failing to prepare the destination must not be interpreted as an empty profile.
    write(root / "not-a-directory", "blocker");
    request.backupDirectory = (root / "not-a-directory" / "backups").string();
    auto failure = save::backup(request);
    assert(!failure.ok && !failure.noData);
    assert(read(profile / "Documents/GameA/save.dat") == "first");
    assert(read(profile / "Documents/GameB/save.dat") == "second");
    request.backupDirectory = backups.string();
    write(profile / "Documents/GameA/save.dat", "modified");
    write(profile / "Documents/GameB/save.dat", "modified2");
    save::RestoreRequest restore;
    restore.profile = profile.string();
    restore.backupDirectory = backups.string();
    restore.archive = safety.path;
    restore.game = "GameA";
    auto restored = save::restore(restore);
    assert(restored.ok && restored.fileCount == 2);
    assert(read(profile / "Documents/GameA/save.dat") == "first");
    assert(read(profile / "Documents/GameB/save.dat") == "second");
    write(root / "broken.zip", "not a ZIP");
    restore.archive = (root / "broken.zip").string();
    assert(!save::restore(restore).ok);
    assert(read(profile / "Documents/GameA/save.dat") == "first");
    assert(read(profile / "Documents/GameB/save.dat") == "second");
    fs::remove_all(root);
    std::cout << "Save status, whole-profile snapshot and corrupt ZIP checks passed\n";
}
