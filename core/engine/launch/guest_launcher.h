#pragma once

#include <cstdint>
#include <optional>
#include <string>
#include <string_view>
#include <vector>

namespace winlite::launch {

// Target path for a bundled FEXCore entry extracted under the ImageFs root.
// system32 and aarch64-unix directory entries themselves are skipped.
std::optional<std::string> fexcoreTargetPath(std::string_view system32,
                                             std::string_view unixLibraryDirectory,
                                             std::string_view relativeName);

// Ordered LD_PRELOAD candidates present on this system.
std::vector<std::string> guestPreloadList(std::string_view guestLibraryDirectory,
                                          std::string_view fakeInputLibrary);

enum class BoxTranslatorUpdate : std::int32_t {
    None = 0,
    Box64 = 1,
    WowBox64 = 2,
};

// Chooses which bundled Box translator needs applying for the requested version.
BoxTranslatorUpdate boxTranslatorUpdate(bool arm64EC, std::string_view storedVersion,
                                        std::string_view targetVersion);

// FEXCore is re-applied for a version change, an unapplied package or when a
// previously installed ImageFs lost its unix libraries.
bool fexcoreUpdateRequired(std::string_view storedVersion, std::string_view targetVersion,
                           bool profilePresent, bool profileApplied,
                           bool storedUnixLibrariesFlag, bool unixProbeExists);

} // namespace winlite::launch
