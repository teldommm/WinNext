#pragma once

#include <optional>
#include <string>
#include <string_view>
#include <vector>

namespace winlite::save {

// Backup file kind from its name: "auto", "before-restore" or "manual".
std::string backupKind(std::string_view fileName);

// Folder name for a game's backups: invalid path characters become '_',
// surrounding whitespace is trimmed and empty/dot names become "Game".
std::string directoryName(std::string_view name);

// Save roots to archive. An own profile or an empty mapping covers the whole
// profile (nullopt). Discovered scopes also include present identity data and
// the save registry file.
std::optional<std::vector<std::string>> scopeRoots(bool ownProfile,
                                                   const std::vector<std::string>& mappedRoots,
                                                   std::string_view profileDirectory);

// Unique backup file name for prefix + timestamp + ".zip" inside directory.
std::string uniqueBackupFileName(std::string_view directory, std::string_view prefix,
                                 std::string_view timestamp);

} // namespace winlite::save
