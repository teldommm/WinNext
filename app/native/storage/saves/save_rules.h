#pragma once

#include <string>
#include <string_view>

namespace save {

// Backup file kind from its name: "auto", "before-restore" or "manual".
std::string backupKind(std::string_view fileName);

// Unique backup file name for prefix + timestamp + ".zip" inside directory.
std::string uniqueBackupFileName(std::string_view directory, std::string_view prefix,
                                 std::string_view timestamp);

} // namespace save
