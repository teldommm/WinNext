#include "guest_launcher.h"

#include <filesystem>

namespace winlite::launch {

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

std::int32_t translatorInstallPlan(bool arm64EC, std::string_view storedBox, std::string_view requestedBox,
                                   bool boxPresent, std::string_view storedFex, std::string_view requestedFex,
                                   bool fexPrefixReady, bool fexUnixReady) {
    std::int32_t actions = 0;
    if (!boxPresent || storedBox != requestedBox) actions |= InstallBox;
    if (arm64EC && (!fexPrefixReady || !fexUnixReady || storedFex != requestedFex)) actions |= InstallFex;
    return actions;
}

} // namespace winlite::launch
