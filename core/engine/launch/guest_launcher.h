#pragma once

#include <cstdint>
#include <string>
#include <string_view>
#include <vector>

namespace winlite::launch {

// Ordered LD_PRELOAD candidates present on this system.
std::vector<std::string> guestPreloadList(std::string_view guestLibraryDirectory,
                                          std::string_view fakeInputLibrary);

enum TranslatorInstall : std::int32_t {
    InstallBox = 1,
    InstallFex = 2,
};

std::int32_t translatorInstallPlan(bool arm64EC, std::string_view storedBox, std::string_view requestedBox,
                                   bool boxPresent, std::string_view storedFex, std::string_view requestedFex,
                                   bool fexPrefixReady, bool fexUnixReady);

} // namespace winlite::launch
