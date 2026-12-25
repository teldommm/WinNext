#include "save_rules.h"

#include <filesystem>
#include <system_error>

namespace save {

std::string backupKind(std::string_view fileName) {
    constexpr std::string_view autoPrefix = "auto_";
    constexpr std::string_view beforeRestorePrefix = "before-restore_";
    if (fileName.starts_with(autoPrefix)) return "auto";
    if (fileName.starts_with(beforeRestorePrefix)) return "before-restore";
    return "manual";
}

std::string uniqueBackupFileName(std::string_view directory, std::string_view prefix,
                                 std::string_view timestamp) {
    namespace fs = std::filesystem;
    const fs::path root{std::string(directory)};
    const std::string base = std::string(prefix) + std::string(timestamp);
    std::string name = base + ".zip";
    for (int suffix = 2; true; ++suffix) {
        std::error_code error;
        if (!fs::exists(root / name, error)) break;
        name = base + '-' + std::to_string(suffix) + ".zip";
    }
    return name;
}

} // namespace save
