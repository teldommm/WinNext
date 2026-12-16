#include "save_rules.h"

#include <algorithm>
#include <filesystem>
#include <system_error>

namespace winlite::save {

std::string backupKind(std::string_view fileName) {
    constexpr std::string_view autoPrefix = "auto_";
    constexpr std::string_view legacyAuto = "auto-latest.zip";
    constexpr std::string_view beforeRestorePrefix = "before-restore_";
    if (fileName.starts_with(autoPrefix) || fileName == legacyAuto) return "auto";
    if (fileName.starts_with(beforeRestorePrefix)) return "before-restore";
    return "manual";
}

std::string directoryName(std::string_view name) {
    std::string safe;
    for (char ch : name) {
        switch (ch) {
        case '/': case '\\': case ':': case '*': case '?': case '"': case '<': case '>': case '|':
            safe += '_';
            break;
        default:
            safe += ch;
        }
    }
    std::size_t begin = 0;
    while (begin < safe.size() && static_cast<unsigned char>(safe[begin]) <= ' ') ++begin;
    std::size_t end = safe.size();
    while (end > begin && static_cast<unsigned char>(safe[end - 1]) <= ' ') --end;
    safe = safe.substr(begin, end - begin);
    if (safe.empty() || safe == "." || safe == "..") return "Game";
    return safe;
}

std::optional<std::vector<std::string>> scopeRoots(bool ownProfile,
                                                   const std::vector<std::string>& mappedRoots,
                                                   std::string_view profileDirectory) {
    if (ownProfile || mappedRoots.empty()) return std::nullopt;
    namespace fs = std::filesystem;
    const fs::path profile{std::string(profileDirectory)};
    auto roots = mappedRoots;
    for (const auto* identity : {"AppData/Roaming/FLT", "AppData/Roaming/GSE Saves/settings"}) {
        std::error_code error;
        if (std::find(roots.begin(), roots.end(), identity) == roots.end() &&
            fs::exists(profile / identity, error)) {
            roots.emplace_back(identity);
        }
    }
    constexpr std::string_view registry = "registry.reg";
    std::error_code error;
    if (fs::is_regular_file(profile / std::string(registry), error)) {
        roots.emplace_back(std::string(registry));
    }
    return roots;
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

} // namespace winlite::save
