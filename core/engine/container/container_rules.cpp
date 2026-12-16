#include "container_rules.h"

#include <algorithm>
#include <cerrno>
#include <cstdlib>
#include <filesystem>
#include <limits>
#include <system_error>

namespace winlite::container {
namespace {

namespace fs = std::filesystem;

bool occupied(const fs::path& path) {
    std::error_code error;
    const auto status = fs::symlink_status(path, error);
    if (error) return false;
    return status.type() != fs::file_type::not_found;
}

} // namespace

std::string containerDirectoryName(std::string_view user, int id) {
    return std::string(user) + '-' + std::to_string(id);
}

std::vector<std::pair<std::string, std::string>> parseDrives(std::string_view drives) {
    std::vector<std::pair<std::string, std::string>> result;
    std::size_t separator = drives.find(':');
    while (separator != std::string_view::npos && separator > 0) {
        const auto next = drives.find(':', separator + 1);
        const auto end = next == std::string_view::npos ? drives.size() : next - 1;
        if (separator + 1 <= end) {
            result.emplace_back(std::string(1, drives[separator - 1]),
                                std::string(drives.substr(separator + 1, end - separator - 1)));
        }
        separator = next;
    }
    return result;
}

int nextContainerId(int maximumId) {
    return maximumId == std::numeric_limits<int>::max() ? 0 : std::max(1, maximumId + 1);
}

bool skipCommonDll(std::string_view name) {
    return name == "tabtip.exe" || name == "icu.dll";
}

std::string commonDllSource(std::string_view name, bool arm64EC, std::string_view source) {
    if (name == "iexplore.exe" && arm64EC && source == "aarch64-windows") {
        return "i386-windows/iexplore.exe";
    }
    return std::string(source) + '/' + std::string(name);
}

int nextAvailableContainerId(std::string_view home, std::string_view user, int maximumId) {
    const fs::path root{std::string(home)};
    int id = nextContainerId(maximumId);
    for (; id > 0; id = nextContainerId(id)) {
        if (!occupied(root / containerDirectoryName(user, id))) return id;
    }
    return 0;
}

int reserveContainerDirectory(std::string_view home, std::string_view user, int maximumId) {
    const fs::path root{std::string(home)};
    int id = nextContainerId(maximumId);
    for (; id > 0; id = nextContainerId(id)) {
        const auto directory = root / containerDirectoryName(user, id);
        if (occupied(directory)) continue;
        std::error_code error;
        if (fs::create_directory(directory, error)) return id;
        if (error == std::errc::file_exists && occupied(directory)) continue;
        return 0;
    }
    return 0;
}

bool removeContainerDirectory(std::string_view path) {
    std::error_code error;
    fs::remove_all(fs::path(std::string(path)), error);
    return !error;
}

ContainerAliasResult activateContainerAlias(std::string_view home, std::string_view user,
                                            std::string_view containerName) {
    const fs::path alias = fs::path(std::string(home)) / std::string(user);
    std::error_code error;
    const auto status = fs::symlink_status(alias, error);
    if (error && error != std::errc::no_such_file_or_directory) return ContainerAliasResult::CleanupFailed;
    if (containerIdFromDirectoryName(user, containerName) < 0 ||
        !fs::is_directory(alias.parent_path() / containerName, error)) return ContainerAliasResult::LinkFailed;

    // Publish the replacement atomically. Preserve a legacy real home directory.
    const auto staging = alias.parent_path() / (std::string(user) + ".pending");
    fs::create_symlink(fs::path("./") / containerName, staging, error);
    if (error) return ContainerAliasResult::LinkFailed;
    const auto legacy = alias.parent_path() / (std::string(user) + ".legacy");
    const bool moveLegacy = status.type() != fs::file_type::not_found && !fs::is_symlink(status);
    if (moveLegacy) {
        if (occupied(legacy)) {
            fs::remove(staging, error);
            return ContainerAliasResult::CleanupFailed;
        }
        fs::rename(alias, legacy, error);
        if (error) {
            fs::remove(staging, error);
            return ContainerAliasResult::CleanupFailed;
        }
    }
    fs::rename(staging, alias, error);
    if (!error) return ContainerAliasResult::Activated;
    if (moveLegacy) fs::rename(legacy, alias, error);
    fs::remove(staging, error);
    return ContainerAliasResult::LinkFailed;
}

int containerIdFromDirectoryName(std::string_view user, std::string_view directoryName) {
    const std::string prefix = std::string(user) + '-';
    if (!directoryName.starts_with(prefix) || directoryName.size() == prefix.size()) return -1;
    const auto suffix = directoryName.substr(prefix.size());
    for (const char character : suffix) {
        if (character < '0' || character > '9') return -1;
    }
    int value = 0;
    for (const char character : suffix) {
        const int digit = character - '0';
        if (value > (std::numeric_limits<int>::max() - digit) / 10) return -1;
        value = value * 10 + digit;
    }
    return value;
}

std::string containerSystem32Source(bool arm64EC) {
    return arm64EC ? "aarch64-windows" : "x86_64-windows";
}

std::string containerPatternAsset(std::string_view wineVersion) {
    return std::string(wineVersion) + "_container_pattern.tzst";
}

std::optional<std::vector<CommonDllCopy>> commonDllCopyPlan(std::string_view libraryDirectory,
                                                            std::string_view targetDirectory,
                                                            std::string_view source,
                                                            bool arm64EC) {
    const fs::path library{std::string(libraryDirectory)};
    const fs::path target{std::string(targetDirectory)};
    std::error_code error;
    fs::directory_iterator entries(library / std::string(source), error);
    if (error) return std::nullopt;

    std::vector<CommonDllCopy> plan;
    for (const auto& entry : entries) {
        std::error_code entryError;
        if (!entry.is_regular_file(entryError)) continue;
        const auto name = entry.path().filename().string();
        if (skipCommonDll(name)) continue;
        const auto destination = target / name;
        std::error_code existsError;
        if (fs::exists(destination, existsError)) continue;
        const fs::path sourcePath = library / commonDllSource(name, arm64EC, source);
        std::error_code linkError;
        if (fs::is_symlink(sourcePath, linkError)) continue;
        plan.push_back({sourcePath.string(), destination.string()});
    }
    return plan;
}

const std::vector<std::string>& duplicateContainerFields() {
    static const std::vector<std::string> fields{
        "screenSize", "envVars", "cpuList", "cpuListWoW64", "graphicsDriver",
        "graphicsDriverConfig", "rendererDriverId", "displayMode", "rendererPresentMode",
        "rendererSwapRB", "rendererFilterMode", "isForceSsbs",
        "extra.openGlDefaultInitialized", "extra.autoMesaGlVersionOverride", "dxWrapper",
        "dxWrapperConfig", "audioDriver", "winComponents", "drives", "isShowFPS",
        "startupSelection", "box64Preset", "desktopTheme", "wineVersion",
    };
    return fields;
}

} // namespace winlite::container
