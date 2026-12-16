#pragma once

#include <optional>
#include <string>
#include <string_view>
#include <vector>

namespace winlite::wine {

// Wrapper names stored in the container and the dxwrapper component keys.
bool usesDxvk(std::string_view wrapper);
bool usesWined3d(std::string_view wrapper);
std::string wrapperKey(std::string_view wrapper, std::string_view dxvkVersion,
                       std::string_view vkd3dVersion, std::string_view ddrawWrapper);

// Legacy DXVK (< 2.4) drops its own D8VK build into the selected prefix.
bool needsD8VK(std::string_view dxvkEntry);

// DLLs restored from the Wine builtin set for the wined3d / vkd3d-none / ddraw-none paths.
std::vector<std::string> wined3dRestoreDlls();
std::vector<std::string> vkd3dNoneRestoreDlls();
std::vector<std::string> ddrawNoneRestoreDlls();

bool isDdrawNone(std::string_view ddrawWrapper);
bool isCncDdraw(std::string_view ddrawWrapper);

// "controlSet|service|startValue" rows for every service and control set.
std::vector<std::string> serviceStartValues(int startupSelection);

// Wine DLL override lists applied by the system tweaks.
std::vector<std::string> direct3dOverrideDlls();
std::vector<std::string> xinputOverrideDlls();

// ARM64EC prefixes get the native opengl32 on non-Mali renderers.
bool shouldOverrideOpenGl32(bool arm64EC, std::string_view renderer);

struct WinComponentChange {
    std::string identifier;
    bool useNative;
};

// Components whose flag differs from the previous value (or all on first boot).
// Inputs are the comma-separated KeyValueSet strings of wincomponents.
std::vector<WinComponentChange> winComponentChanges(std::string_view config, std::string_view previous,
                                                    bool firstBoot);

struct XAudioLibrary {
    std::string classId;
    std::string library;
};

// Data used by the Wine wincomponent registry rules.
const std::string& audioFilterClsid();
const std::string& audioFilterData();
std::vector<std::string> audioFilterRegistryKeys();
std::vector<XAudioLibrary> xaudioLibraries();

// Remaining Wine prefix rule helpers used by WineUtils.
bool isDosDriveName(std::string_view name);
bool isLegacyStoragePath(std::string_view path);
std::string lowerDriveLetter(std::string_view letter);
int startupSelectionValue(std::string_view selection);

// "key\tname\tvalue" rows for the constant system.reg tweaks (empty name = default).
std::vector<std::string> systemRegistryTweaks();
// "metricName\tweight" rows for the WindowMetrics font values.
std::vector<std::string> windowMetricFonts();
std::vector<std::string> joystickRegistryNames();

// "native,builtin" for a native component, empty string means remove the override.
std::string winComponentOverrideValue(bool useNative);
// 0 = no registry keys, 1 = directsound, 2 = xaudio.
int winComponentRegistryKind(std::string_view identifier);
std::string winComponentAudioDirectory(bool useNative);
std::string winComponentDllName(std::string_view catalogName);
std::string wineBuiltinDllDirectory(bool arm64EC);

std::string dxvkEntry(std::string_view version);
std::string vkd3dEntry(std::string_view version);
bool isVkd3dNone(std::string_view entry);
// nullopt means the file must not be extracted; otherwise the mapped path.
std::optional<std::string> winePrefixExtractPath(bool win64, std::string_view path);

} // namespace winlite::wine