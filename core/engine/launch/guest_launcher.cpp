#include "guest_launcher.h"

#include <filesystem>

namespace winlite::launch {

std::optional<std::string> fexcoreTargetPath(std::string_view system32,
                                             std::string_view unixLibraryDirectory,
                                             std::string_view relativeName) {
    constexpr std::string_view system32Prefix = "system32/";
    constexpr std::string_view unixPrefix = "aarch64-unix/";
    if (relativeName == "system32" || relativeName == "aarch64-unix") return std::nullopt;
    if (relativeName.starts_with(system32Prefix)) {
        return std::string(system32) + '/' + std::string(relativeName.substr(system32Prefix.size()));
    }
    if (relativeName.starts_with(unixPrefix)) {
        return std::string(unixLibraryDirectory) + '/' +
               std::string(relativeName.substr(unixPrefix.size()));
    }
    return std::string(system32) + '/' + std::string(relativeName);
}

namespace {

bool present(const std::filesystem::path& path) {
    std::error_code error;
    return std::filesystem::exists(path, error);
}

} // namespace

std::vector<std::string> guestPreloadList(std::string_view guestLibraryDirectory,
                                          std::string_view fakeInputLibrary) {
    namespace fs = std::filesystem;
    const fs::path libraries{std::string(guestLibraryDirectory)};
    std::vector<std::string> result;
    const auto sysv = libraries / "libandroid-sysvshm.so";
    if (present(sysv)) result.push_back(sysv.string());
    if (!fakeInputLibrary.empty() && present(fs::path(std::string(fakeInputLibrary)))) {
        result.emplace_back(std::string(fakeInputLibrary));
    }
    for (const auto* jpeg : {"/system/lib64/libjpeg.so", "/system_ext/lib64/libjpeg.so"}) {
        if (present(fs::path(jpeg))) {
            result.emplace_back(jpeg);
            break;
        }
    }
    const fs::path guestCrypto = libraries / "libcrypto.so.3";
    for (const auto* crypto : {"/system/lib64/libcrypto.so", "/system_ext/lib64/libcrypto.so"}) {
        if (present(fs::path(crypto))) {
            result.emplace_back(crypto);
            break;
        }
        if (std::string_view(crypto) == "/system_ext/lib64/libcrypto.so" && present(guestCrypto)) {
            result.push_back(guestCrypto.string());
        }
    }
    return result;
}

BoxTranslatorUpdate boxTranslatorUpdate(bool arm64EC, std::string_view storedVersion,
                                        std::string_view targetVersion) {
    if (storedVersion == targetVersion) return BoxTranslatorUpdate::None;
    return arm64EC ? BoxTranslatorUpdate::WowBox64 : BoxTranslatorUpdate::Box64;
}

bool fexcoreUpdateRequired(std::string_view storedVersion, std::string_view targetVersion,
                           bool profilePresent, bool profileApplied,
                           bool storedUnixLibrariesFlag, bool unixProbeExists) {
    const bool missingPackageFiles = profilePresent && !profileApplied;
    const bool missingUnixLibraries = storedUnixLibrariesFlag && !unixProbeExists;
    return storedVersion != targetVersion || missingPackageFiles || missingUnixLibraries;
}

} // namespace winlite::launch
