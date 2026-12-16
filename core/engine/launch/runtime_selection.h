#pragma once

#include <array>
#include <optional>
#include <string>
#include <vector>
#include <string_view>

namespace winlite::runtime {

// Applies the arm64ec compatibility rule to the DXVK and VKD3D entries of a
// dxwrapperConfig (KeyValueSet form: "key=value,key=value").
std::string compatibleWrapperConfig(std::string_view selected, std::string_view container,
                                    std::string_view defaultConfig, std::string_view dxvkDefault,
                                    std::string_view vkd3dDefault);

struct X64TranslatorSelection {
    std::string wanted;
    bool replace;
};

// Chooses the ARM64EC x86-64 translator DLL from the current registry value.
X64TranslatorSelection selectX64Translator(bool box64EC, bool explicitEmulator64, std::string_view current);

// Returns 9 or 11 for the matching DirectAudio Proton arm64ec build, or 0.
int directAudioFlavor(std::string_view wineVersion);

// Maps an arbitrary audio driver setting to a supported one (default "alsa-oboe").
std::string normalizeAudioDriver(std::string_view audioDriver);

// Resolves the effective audio driver for a launch. selectedDriver is the
// shortcut override (or the container value when there is no shortcut).
std::string resolveAudioDriver(std::string_view containerDriver, std::string_view selectedDriver,
                               std::string_view wineIdentifier);

// Resolves the seven translator values from the container/shortcut metadata.
std::array<std::string, 7> resolveTranslators(
        bool arm64, const std::array<std::string, 6>& container,
        const std::array<std::optional<std::string>, 6>& shortcut);

// Index of the installed translator profile matching entry/version (highest revision).
int installedTranslatorIndex(std::string_view entry, std::string_view version,
                             const std::vector<std::string>& entries,
                             const std::vector<std::string>& versions,
                             const std::vector<int>& revisions);

struct WineSelection {
    std::string type;
    std::string version;
    std::string subversion;
    std::string arch;
    std::string path;
};

// Runtime identifier used to look up the file index (empty means the bundled runtime).
std::string wineIdentifier(std::string_view runtimeId, std::string_view mainId, bool hasProfile);

// Selects the Wine/Proton runtime from the metadata supplied by the Kotlin bridge.
// parsed is the NativeFileIndex.runtime(...) entry for wineIdentifier(...).
WineSelection selectWine(std::string_view runtimeId, std::string_view mainId,
                         std::string_view mainType, std::string_view mainVersion,
                         std::string_view mainArch, std::string_view mainPath,
                         bool hasProfile, bool profileRemote, std::string_view profileEntryName,
                         std::string_view profilePath,
                         const std::vector<std::string>& installedCandidates,
                         const std::vector<std::string>& wineEntries,
                         bool protonInstalled, std::string_view protonPath,
                         const std::vector<std::string>* parsed);

struct GraphicsSelection {
    std::string driver;
    std::string driverConfig;
    std::string wrapper;
    std::string wrapperConfig;
};

// Shortcut override values are pointers: null means the extra is absent.
GraphicsSelection selectGraphics(bool arm64, std::string_view containerDriver,
                                 std::string_view containerDriverConfig,
                                 std::string_view containerWrapper,
                                 std::string_view containerWrapperConfig,
                                 const std::string* shortcutDriver,
                                 const std::string* shortcutDriverConfig,
                                 const std::string* shortcutWrapper,
                                 const std::string* shortcutWrapperConfig,
                                 std::string_view defaultConfig, std::string_view dxvkDefault,
                                 std::string_view vkd3dDefault);

std::string storedEmulator(bool arm64, std::string_view choice);

struct TargetSelection {
    int containerId;
    std::string shortcutName;
};

TargetSelection resolveTarget(int containerId, std::string_view shortcutName,
                               int metadataContainerId, std::string_view metadataName);

} // namespace winlite::runtime