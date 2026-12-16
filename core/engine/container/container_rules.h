#pragma once

#include <optional>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

namespace winlite::container {

// "<user>-<id>" folder name under the ImageFs home directory.
std::string containerDirectoryName(std::string_view user, int id);

// Parses Container.drives ("F:/pathD:/path2"): drive letter and path pairs.
std::vector<std::pair<std::string, std::string>> parseDrives(std::string_view drives);

// First id above the highest used container id, at least 1.
int nextContainerId(int maximumId);

// Files that are never copied from the Wine builtin set into the prefix.
bool skipCommonDll(std::string_view name);

// Relative path (under <wine>/lib/wine) of the DLL to copy for a builtin name.
std::string commonDllSource(std::string_view name, bool arm64EC, std::string_view source);

// First container id above the highest used id whose directory is still free.
int nextAvailableContainerId(std::string_view home, std::string_view user, int maximumId);

// Like nextAvailableContainerId, but atomically creates the selected directory.
// Returns 0 when the directory cannot be created.
int reserveContainerDirectory(std::string_view home, std::string_view user, int maximumId);

// Removes a container tree, including symlinks, without touching paths outside it.
bool removeContainerDirectory(std::string_view path);

enum class ContainerAliasResult : int {
    CleanupFailed = 0,
    LinkFailed = 1,
    Activated = 2,
};

// Replaces the xuser alias with a relative symlink to the container directory.
ContainerAliasResult activateContainerAlias(std::string_view home, std::string_view user,
                                            std::string_view containerName);

// Parses the numeric id suffix from a "<user>-<id>" directory name, or -1.
int containerIdFromDirectoryName(std::string_view user, std::string_view directoryName);

// The Wine system32 source directory for the container's architecture.
std::string containerSystem32Source(bool arm64EC);

// Asset name of the per-Wine container pattern archive.
std::string containerPatternAsset(std::string_view wineVersion);

struct CommonDllCopy {
    std::string source;
    std::string target;
};

// Computes the DLL copies needed for one container prefix directory. Entries
// that are skipped, already present or symbolic links are omitted. nullopt
// means the source directory could not be listed.
std::optional<std::vector<CommonDllCopy>> commonDllCopyPlan(std::string_view libraryDirectory,
                                                            std::string_view targetDirectory,
                                                            std::string_view source,
                                                            bool arm64EC);

// Fields copied from the source container when duplicating it. The duplicate
// gets a new id/rootDir and a new name separately.
const std::vector<std::string>& duplicateContainerFields();

} // namespace winlite::container
