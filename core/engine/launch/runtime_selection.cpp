#include "runtime_selection.h"

#include "launch_engine.h"

#include <cctype>
#include <regex>
#include <string>
#include <utility>
#include <vector>

namespace winlite::runtime {
namespace {

bool asciiLowerContainsArm64EC(std::string_view text) {
    constexpr std::string_view needle = "arm64ec";
    if (text.size() < needle.size()) return false;
    for (std::size_t index = 0; index + needle.size() <= text.size(); ++index) {
        bool match = true;
        for (std::size_t offset = 0; offset < needle.size(); ++offset) {
            auto ch = static_cast<unsigned char>(text[index + offset]);
            if (std::tolower(ch) != needle[offset]) {
                match = false;
                break;
            }
        }
        if (match) return true;
    }
    return false;
}

bool equalsIgnoreCase(std::string_view left, std::string_view right) {
    if (left.size() != right.size()) return false;
    for (std::size_t index = 0; index < left.size(); ++index) {
        auto a = static_cast<unsigned char>(left[index]);
        auto b = static_cast<unsigned char>(right[index]);
        if (std::tolower(a) != std::tolower(b)) return false;
    }
    return true;
}

using Config = std::vector<std::pair<std::string, std::string>>;

Config parseConfig(std::string_view value, std::string_view defaultConfig) {
    if (value.empty()) value = defaultConfig;
    Config result;
    std::size_t start = 0;
    while (start <= value.size()) {
        auto end = value.find(',', start);
        if (end == std::string_view::npos) end = value.size();
        auto entry = value.substr(start, end - start);
        auto separator = entry.find('=');
        if (separator != std::string_view::npos) {
            result.emplace_back(std::string(entry.substr(0, separator)),
                                std::string(entry.substr(separator + 1)));
        }
        if (end == value.size()) break;
        start = end + 1;
    }
    return result;
}

std::string valueOf(const Config& config, std::string_view key) {
    for (const auto& [name, value] : config) {
        if (name == key) return value;
    }
    return {};
}

void put(Config& config, std::string_view key, std::string_view value) {
    for (auto& [name, current] : config) {
        if (name == key) {
            current = value;
            return;
        }
    }
    config.emplace_back(std::string(key), std::string(value));
}

std::string serialize(const Config& config) {
    std::string result;
    for (const auto& [name, value] : config) {
        if (!result.empty()) result += ',';
        result += name;
        result += '=';
        result += value;
    }
    return result;
}

// Port of LaunchEnvironment.compatibleWrapper for the non-arm64 path.
std::string compatibleWrapper(std::string_view saved, std::string_view container, std::string_view fallback) {
    if (!asciiLowerContainsArm64EC(saved)) return std::string(saved);
    if (container.empty() || asciiLowerContainsArm64EC(container)) return std::string(fallback);
    return std::string(container);
}

} // namespace

std::string compatibleWrapperConfig(std::string_view selected, std::string_view container,
                                    std::string_view defaultConfig, std::string_view dxvkDefault,
                                    std::string_view vkd3dDefault) {
    auto config = parseConfig(selected, defaultConfig);
    auto base = parseConfig(container, defaultConfig);
    bool changed = false;
    const std::pair<std::string_view, std::string_view> versions[]{
        {"version", dxvkDefault}, {"vkd3dVersion", vkd3dDefault}
    };
    for (const auto& [key, fallback] : versions) {
        const auto saved = valueOf(config, key);
        const auto version = compatibleWrapper(saved, valueOf(base, key), fallback);
        if (version != saved) {
            put(config, key, version);
            changed = true;
        }
    }
    return changed ? serialize(config) : std::string(selected);
}

X64TranslatorSelection selectX64Translator(bool box64EC, bool explicitEmulator64, std::string_view current) {
    X64TranslatorSelection selection;
    selection.wanted = box64EC ? "box64ec.dll" : "libarm64ecfex.dll";
    const bool replaceCandidate = box64EC || explicitEmulator64 || current.empty() ||
            equalsIgnoreCase(current, "box64ec.dll");
    // The registry only needs a write when the desired value differs from the
    // stored value; a case-only match is already the same DLL.
    selection.replace = replaceCandidate && !equalsIgnoreCase(current, selection.wanted);
    return selection;
}

namespace {

std::string_view trimmed(std::string_view text) {
    while (!text.empty() && static_cast<unsigned char>(text.front()) <= ' ') text.remove_prefix(1);
    while (!text.empty() && static_cast<unsigned char>(text.back()) <= ' ') text.remove_suffix(1);
    return text;
}

} // namespace

int directAudioFlavor(std::string_view wineVersion) {
    static const std::regex proton9("^proton-9([.-].*)?-arm64ec(-.*)?$", std::regex::icase);
    static const std::regex proton11("^proton-11([.-].*)?-arm64ec(-.*)?$", std::regex::icase);
    const auto id = std::string(trimmed(wineVersion));
    if (std::regex_match(id, proton9)) return 9;
    if (std::regex_match(id, proton11)) return 11;
    return 0;
}

std::string normalizeAudioDriver(std::string_view audioDriver) {
    return audioDriver == "pulseaudio-oboe" || audioDriver == "directaudio"
            ? std::string(audioDriver) : std::string("alsa-oboe");
}

std::string resolveAudioDriver(std::string_view containerDriver, std::string_view selectedDriver,
                               std::string_view wineIdentifier) {
    const std::string resolved = normalizeAudioDriver(selectedDriver);
    if (resolved != "directaudio" || directAudioFlavor(wineIdentifier) != 0) return resolved;
    return containerDriver == "directaudio" ? std::string("alsa-oboe") : std::string(containerDriver);
}

std::array<std::string, 7> resolveTranslators(
        bool arm64, const std::array<std::string, 6>& container,
        const std::array<std::optional<std::string>, 6>& shortcut) {
    const auto selected = [&](std::size_t index) {
        return shortcut[index] ? *shortcut[index] : container[index];
    };
    auto saved64 = container[1];
    const auto override64 = shortcut[1] ? *shortcut[1] : std::string{};
    if (!winlite::launch::trim(override64).empty()) {
        saved64 = std::string(winlite::launch::trim(override64));
    }
    return {
        winlite::launch::emulator32(arm64, selected(0)),
        winlite::launch::asciiLower(winlite::launch::trim(saved64)) == "box64ec" ? "Box64EC" : "FEXCore",
        saved64.empty() ? "0" : "1",
        selected(2), selected(3), selected(4), selected(5)
    };
}

int installedTranslatorIndex(std::string_view entry, std::string_view version,
                             const std::vector<std::string>& entries,
                             const std::vector<std::string>& versions,
                             const std::vector<int>& revisions) {
    int best = -1;
    for (std::size_t index = 0; index < revisions.size(); ++index) {
        const auto currentEntry = index < entries.size() ? std::string_view(entries[index]) : std::string_view{};
        if (currentEntry == entry) return static_cast<int>(index);
        const auto currentVersion = index < versions.size() ? std::string_view(versions[index]) : std::string_view{};
        if (currentVersion == version && (best < 0 || revisions[index] > revisions[best])) {
            best = static_cast<int>(index);
        }
    }
    return best;
}

std::string wineIdentifier(std::string_view runtimeId, std::string_view mainId, bool hasProfile) {
    if (runtimeId.empty() || runtimeId == mainId) return {};
    if (!hasProfile) return std::string(runtimeId);
    const auto separator = runtimeId.rfind('-');
    auto result = std::string(separator == std::string_view::npos
            ? runtimeId : runtimeId.substr(0, separator));
    for (char& ch : result) {
        ch = static_cast<char>(std::tolower(static_cast<unsigned char>(ch)));
    }
    return result;
}

WineSelection selectWine(std::string_view runtimeId, std::string_view mainId,
                         std::string_view mainType, std::string_view mainVersion,
                         std::string_view mainArch, std::string_view mainPath,
                         bool hasProfile, bool profileRemote, std::string_view profileEntryName,
                         std::string_view profilePath,
                         const std::vector<std::string>& installedCandidates,
                         const std::vector<std::string>& wineEntries,
                         bool protonInstalled, std::string_view protonPath,
                         const std::vector<std::string>* parsed) {
    if (!parsed || parsed->size() < 4) {
        return {std::string(mainType), std::string(mainVersion), {}, std::string(mainArch), std::string(mainPath)};
    }
    const auto identifier = wineIdentifier(runtimeId, mainId, hasProfile);
    bool installed = false;
    std::string installedPath;
    if (hasProfile && !profileRemote) {
        installed = true;
        installedPath = std::string(profilePath);
    } else if (hasProfile) {
        for (const auto& candidate : installedCandidates) {
            const auto separator = candidate.find('\t');
            if (separator == std::string::npos) continue;
            if (std::string_view(candidate).substr(0, separator) == runtimeId) {
                installed = true;
                installedPath = candidate.substr(separator + 1);
                break;
            }
        }
    }
    std::string path;
    if (installed) {
        path = installedPath;
    } else {
        bool listed = false;
        for (const auto& entry : wineEntries) {
            if (entry.find(identifier) != std::string::npos) {
                listed = true;
                break;
            }
        }
        path = (listed || protonInstalled) ? std::string(protonPath) : std::string{};
    }
    return {(*parsed)[0], (*parsed)[1], (*parsed)[2], (*parsed)[3], path};
}

GraphicsSelection selectGraphics(bool arm64, std::string_view containerDriver,
                                 std::string_view containerDriverConfig,
                                 std::string_view containerWrapper,
                                 std::string_view containerWrapperConfig,
                                 const std::string* shortcutDriver,
                                 const std::string* shortcutDriverConfig,
                                 const std::string* shortcutWrapper,
                                 const std::string* shortcutWrapperConfig,
                                 std::string_view defaultConfig, std::string_view dxvkDefault,
                                 std::string_view vkd3dDefault) {
    const auto choose = [](const std::string* shortcutValue, std::string_view base) {
        return shortcutValue ? std::string(*shortcutValue) : std::string(base);
    };
    GraphicsSelection selection;
    selection.driver = choose(shortcutDriver, containerDriver);
    selection.driverConfig = choose(shortcutDriverConfig, containerDriverConfig);
    selection.wrapper = choose(shortcutWrapper, containerWrapper);
    const auto rawWrapperConfig = choose(shortcutWrapperConfig, containerWrapperConfig);
    selection.wrapperConfig = arm64 ? rawWrapperConfig
            : compatibleWrapperConfig(rawWrapperConfig, containerWrapperConfig, defaultConfig, dxvkDefault, vkd3dDefault);
    return selection;
}

std::string storedEmulator(bool arm64, std::string_view choice) {
    return std::string_view(winlite::launch::emulator32(arm64, choice)) == "FEXCore" ? "FEXCore" : "Box64";
}

TargetSelection resolveTarget(int containerId, std::string_view shortcutName,
                               int metadataContainerId, std::string_view metadataName) {
    return {
        containerId == 0 ? metadataContainerId : containerId,
        shortcutName.empty() ? std::string(metadataName) : std::string(shortcutName)
    };
}

} // namespace winlite::runtime
