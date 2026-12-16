#include "wine_prefix.h"
#include "launch/gamepad_mode.h"

#include <cctype>
#include <cstddef>
#include <limits>
#include <string>

namespace winlite::wine {
namespace {

bool equalsIgnoreCase(std::string_view left, std::string_view right) {
    if (left.size() != right.size()) return false;
    for (std::size_t index = 0; index < left.size(); ++index) {
        auto a = static_cast<unsigned char>(left[index]);
        auto b = static_cast<unsigned char>(right[index]);
        if (std::tolower(a) != std::tolower(b)) return false;
    }
    return true;
}

bool isDigit(char ch) { return ch >= '0' && ch <= '9'; }

int parseNumber(std::string_view text, bool& ok) {
    if (text.empty()) {
        ok = false;
        return 0;
    }
    int value = 0;
    for (char ch : text) {
        if (!isDigit(ch)) {
            ok = false;
            return 0;
        }
        const int digit = ch - '0';
        if (value > (std::numeric_limits<int>::max() - digit) / 10) {
            ok = false;
            return 0;
        }
        value = value * 10 + digit;
    }
    ok = true;
    return value;
}

struct Version {
    int major{};
    int minor{};
};

// Mirrors Regex("(\d+)\.(\d+)(?:\.(\d+))?").findAll(text).lastOrNull().
bool lastVersion(std::string_view text, Version& version) {
    bool found = false;
    for (std::size_t index = 0; index < text.size();) {
        if (!isDigit(text[index])) {
            ++index;
            continue;
        }
        std::size_t cursor = index;
        while (cursor < text.size() && isDigit(text[cursor])) ++cursor;
        if (cursor >= text.size() || text[cursor] != '.') {
            ++index;
            continue;
        }
        const auto major = text.substr(index, cursor - index);
        std::size_t start = cursor + 1;
        cursor = start;
        while (cursor < text.size() && isDigit(text[cursor])) ++cursor;
        const auto minor = text.substr(start, cursor - start);
        if (minor.empty()) {
            ++index;
            continue;
        }
        bool ok = false;
        const int majorValue = parseNumber(major, ok);
        if (!ok) {
            ++index;
            continue;
        }
        const int minorValue = parseNumber(minor, ok);
        if (!ok) {
            ++index;
            continue;
        }
        version = Version{majorValue, minorValue};
        found = true;
        if (cursor < text.size() && text[cursor] == '.') {
            std::size_t patch = cursor + 1;
            while (patch < text.size() && isDigit(text[patch])) ++patch;
            if (patch > cursor + 1) cursor = patch;
        }
        index = cursor;
    }
    return found;
}

constexpr std::string_view controlSets[]{"CurrentControlSet", "ControlSet001", "ControlSet002"};

constexpr std::string_view essentialDeviceServices[]{"winebus", "winehid", "PlugPlay"};

constexpr std::string_view baseServices[]{
    "BITS", "Eventlog", "HTTP", "LanmanServer", "NDIS", "PlugPlay", "RpcSs", "scardsvr",
    "Schedule", "Spooler", "StiSvc", "TermService", "winebus", "winehid", "Winmgmt",
    "wuauserv"
};

struct ServiceDefault {
    std::string_view service;
    int defaultValue;
};

constexpr ServiceDefault serviceDefaults[]{
    {"BITS", 3}, {"Eventlog", 2}, {"FontCache", 3}, {"FontCache3.0.0.0", 3},
    {"HTTP", 3}, {"LanmanServer", 3}, {"MountMgr", 2}, {"MSIServer", 3},
    {"NDIS", 2}, {"nsiproxy", 3}, {"PlugPlay", 4}, {"RpcSs", 4},
    {"scardsvr", 3}, {"Schedule", 3}, {"SharedGpuResources", 2}, {"Spooler", 3},
    {"StiSvc", 3}, {"TermService", 3}, {"TrkWks", 3}, {"W32Time", 3},
    {"Winmgmt", 3}, {"wuauserv", 3}, {"winebus", 2}, {"winehid", 2}
};

bool contains(const auto& values, std::string_view value) {
    for (auto candidate : values) {
        if (candidate == value) return true;
    }
    return false;
}

bool usesDxvk(std::string_view wrapper) {
    return wrapper.find("dxvk") != std::string_view::npos;
}

bool usesWined3d(std::string_view wrapper) {
    return wrapper.find("wined3d") != std::string_view::npos;
}

std::string wrapperKey(std::string_view wrapper, std::string_view dxvkVersion,
                       std::string_view vkd3dVersion, std::string_view ddrawWrapper) {
    if (!usesDxvk(wrapper)) return std::string(wrapper);
    return "dxvk-" + std::string(dxvkVersion) + ";vkd3d-" + std::string(vkd3dVersion) + ';' +
            std::string(ddrawWrapper);
}

bool needsD8VK(std::string_view dxvkEntry) {
    Version version{};
    if (!lastVersion(dxvkEntry, version)) return true;
    return version.major < 2 || (version.major == 2 && version.minor < 4);
}

std::vector<std::string> wined3dRestoreDlls() {
    return {
        "d3d10.dll", "d3d10_1.dll", "d3d10core.dll", "d3d11.dll", "d3d12.dll",
        "d3d12core.dll", "d3d8.dll", "d3d9.dll", "dxgi.dll", "ddraw.dll", "d3dimm.dll"
    };
}

std::vector<std::string> vkd3dNoneRestoreDlls() {
    return {"d3d12.dll", "d3d12core.dll"};
}

std::vector<std::string> ddrawNoneRestoreDlls() {
    return {"ddraw.dll", "d3dimm.dll"};
}

bool isDdrawNone(std::string_view ddrawWrapper) {
    return equalsIgnoreCase(ddrawWrapper, "none");
}

bool isCncDdraw(std::string_view ddrawWrapper) {
    return ddrawWrapper == "cnc-ddraw";
}

struct WinComponentChange {
    std::string identifier;
    bool useNative;
};

std::vector<WinComponentChange> winComponentChanges(std::string_view config, std::string_view previous,
                                                    bool firstBoot) {
    const auto parse = [](std::string_view data) {
        std::vector<std::pair<std::string, std::string>> entries;
        std::size_t start = 0;
        while (start < data.size()) {
            auto end = data.find(',', start);
            if (end == std::string_view::npos) end = data.size();
            auto separator = data.find('=', start);
            if (separator != std::string_view::npos && separator < end) {
                entries.emplace_back(std::string(data.substr(start, separator - start)),
                                     std::string(data.substr(separator + 1, end - separator - 1)));
            }
            start = end + 1;
        }
        return entries;
    };
    const auto previousEntries = parse(previous);
    const auto valueOf = [&](std::string_view identifier) {
        for (const auto& [name, value] : previousEntries) {
            if (name == identifier) return std::string_view(value);
        }
        return std::string_view{};
    };
    std::vector<WinComponentChange> result;
    for (const auto& [identifier, flag] : parse(config)) {
        if (!firstBoot && flag == valueOf(identifier)) continue;
        result.push_back({identifier, flag == "1"});
    }
    return result;
}

} // namespace

Rows preparationPlan(std::string_view wrapper, std::string_view dxvkVersion,
                     std::string_view vkd3dVersion, std::string_view ddraw,
                     std::string_view components, std::string_view previousComponents,
                     bool firstBoot, bool arm64EC) {
    const bool dxvkEnabled = usesDxvk(wrapper);
    Rows plan{{wrapperKey(wrapper, dxvkVersion, vkd3dVersion, ddraw),
               dxvkEnabled && isCncDdraw(ddraw) ? "C:\\windows\\syswow64\\ddraw.ini" : "",
               arm64EC ? "aarch64-windows" : "x86_64-windows"}};
    const auto restore = [&](const std::vector<std::string>& dlls) {
        for (const auto& dll : dlls) plan.push_back({"restore", dll});
    };
    if (dxvkEnabled) {
        const auto dxvk = "dxvk-" + std::string(dxvkVersion);
        const auto vkd3d = "vkd3d-" + std::string(vkd3dVersion);
        plan.push_back({"content", dxvk, needsD8VK(dxvk) ? "d8vk" : ""});
        if (vkd3d.find("None") != std::string::npos) restore(vkd3dNoneRestoreDlls());
        else plan.push_back({"content", vkd3d, ""});
        plan.push_back({"asset", "ddrawrapper/nglide.tzst"});
        if (ddraw.empty() || isDdrawNone(ddraw) || usesWined3d(ddraw)) restore(ddrawNoneRestoreDlls());
        else plan.push_back({"asset", "ddrawrapper/" + std::string(ddraw) + ".tzst"});
    } else if (usesWined3d(wrapper)) {
        restore(wined3dRestoreDlls());
    }
    for (const auto& change : winComponentChanges(components, previousComponents, firstBoot)) {
        plan.push_back({"component", change.identifier, change.useNative ? "1" : "0"});
    }
    return plan;
}

namespace {

std::vector<std::string> direct3dOverrideDlls() {
    return {
        "d3d8", "d3d9", "d3d10", "d3d10_1", "d3d10core", "d3d11", "d3d12", "d3d12core",
        "ddraw", "dxgi", "wined3d"
    };
}

std::vector<std::string> xinputOverrideDlls() {
    return {
        "dinput", "dinput8", "xinput1_1", "xinput1_2", "xinput1_3", "xinput1_4",
        "xinput9_1_0", "xinputuap"
    };
}

bool shouldOverrideOpenGl32(bool arm64EC, std::string_view renderer) {
    return arm64EC && renderer.find("Mali") == std::string_view::npos;
}

Rows serviceStartValues(int startupSelection) {
    const bool aggressive = startupSelection == 2;
    const bool essential = startupSelection == 1;
    Rows rows;
    for (const auto& [service, defaultValue] : serviceDefaults) {
        const std::string_view name = service == "NDIS" ? std::string_view("Ndis") : service;
        int value;
        if (service == "NDIS") {
            value = (essential || aggressive) ? 4 : 2;
        } else if (aggressive && service == "MountMgr") {
            value = 2;
        } else if (aggressive || (essential && contains(baseServices, service))) {
            value = contains(essentialDeviceServices, service) ? 2 : 4;
        } else {
            value = defaultValue;
        }
        for (auto controlSet : controlSets) {
            const auto key = "System\\" + std::string(controlSet) + "\\Services\\" + std::string(name);
            rows.push_back({"system", "existingDword", key, "Start", std::to_string(value)});
        }
    }
    return rows;
}

Rows systemRegistryTweaks() {
    return {
        {"system", "string", "Software\\Classes\\.reg", "", "REGfile"},
        {"system", "string", "Software\\Classes\\.reg", "Content Type", "application/reg"},
        {"system", "string", "Software\\Classes\\REGfile\\Shell\\Open\\command", "", "C:\\windows\\regedit.exe /C \"%1\""},
        {"system", "string", "Software\\Classes\\dllfile\\DefaultIcon", "", "shell32.dll,-154"},
        {"system", "string", "Software\\Classes\\lnkfile\\DefaultIcon", "", "shell32.dll,-30"},
        {"system", "string", "Software\\Classes\\inifile\\DefaultIcon", "", "shell32.dll,-151"}
    };
}

void appendWindowMetricFonts(Rows& rows) {
    constexpr auto key = "Control Panel\\Desktop\\WindowMetrics";
    for (const auto* metric : {"CaptionFont", "IconFont", "MenuFont", "MessageFont",
                               "SmCaptionFont", "StatusFont"}) {
        rows.push_back({"user", "font", key, metric, std::string_view(metric) == "CaptionFont" ? "700" : "400"});
    }
}

std::vector<std::string> joystickRegistryNames() {
    std::vector<std::string> names;
    for (int slot = 0; slot < 4; ++slot) {
        names.push_back("Generic HID Gamepad " + std::to_string(slot));
        names.push_back("ric HID Gamepad " + std::to_string(slot));
    }
    return names;
}

std::string winComponentOverrideValue(bool useNative) {
    return useNative ? "native,builtin" : std::string{};
}

int winComponentRegistryKind(std::string_view identifier) {
    if (identifier == "directsound") return 1;
    if (identifier == "xaudio") return 2;
    return 0;
}

std::string winComponentAudioDirectory(bool useNative) {
    return useNative ? "syswow64" : "system32";
}

const std::string& audioFilterClsid() {
    static const std::string value = "{E30629D1-27E5-11CE-875D-00608CB78066}";
    return value;
}

const std::string& audioFilterData() {
    static const std::string value =
            "0200000000008000010000000000000030706933020000000000000001000000000000000000000030747933"
            "0000000038000000480000006175647300001000800000aa00389b710100000000001000800000aa00389b71";
    return value;
}

std::vector<std::string> audioFilterRegistryKeys() {
    static const std::string instance = "CLSID\\{083863F1-70DE-11D0-BD40-00A0C911CE86}\\Instance\\" + audioFilterClsid();
    return {"Software\\Classes\\Wow6432Node\\" + instance, "Software\\Classes\\" + instance};
}

struct XAudioLibrary {
    std::string classId;
    std::string library;
};

std::vector<XAudioLibrary> xaudioLibraries() {
    return {
    {"074B110F-7F58-4743-AEA5-12F1B5074ED", "xactengine3_5.dll"},
    {"0977D092-2D95-4E43-8D42-9DDCC2545ED5", "xactengine3_4.dll"},
    {"0AA000AA-F404-11D9-BD7A-0010DC4F8F81", "xactengine2_0.dll"},
    {"1138472B-D187-44E9-81F2-AE1B0E7785F1", "xactengine2_3.dll"},
    {"1F1B577E-5E5A-4E8A-BA73-C657EA8E8598", "xactengine2_1.dll"},
    {"248D8A3B-6256-44D3-A018-2AC96C459F47", "xactengine3_6.dll"},
    {"343E68E6-8F82-4A8D-A2DA-6E9A944B378C", "xactengine2_9.dll"},
    {"3A2495CE-31D0-435B-8CCF-E9F0843FD960", "xactengine2_6.dll"},
    {"3B80EE2A-B0F5-4780-9E30-90CB39685B03", "xactengine3_0.dll"},
    {"54B68BC7-3A45-416B-A8C9-19BF19EC1DF5", "xactengine2_5.dll"},
    {"65D822A4-4799-42C6-9B18-D26CF66DD320", "xactengine2_10.dll"},
    {"77C56BF4-18A1-42B0-88AF-5072CE814949", "xactengine2_8.dll"},
    {"94C1AFFA-66E7-4961-9521-CFDEF3128D4F", "xactengine3_3.dll"},
    {"962F5027-99BE-4692-A468-85802CF8DE61", "xactengine3_1.dll"},
    {"BC3E0FC6-2E0D-4C45-BC61-D9C328319BD8", "xactengine2_4.dll"},
    {"BCC782BC-6492-4C22-8C35-F5D72FE73C6E", "xactengine3_7.dll"},
    {"C60FAE90-4183-4A3F-B2F7-AC1DC49B0E5C", "xactengine2_2.dll"},
    {"CD0D66EC-8057-43F5-ACBD-66DFB36FD78C", "xactengine2_7.dll"},
    {"D3332F02-3DD0-4DE9-9AEC-20D85C4111B6", "xactengine3_2.dll"},
    {"03219E78-5BC3-44D1-B92E-F63D89CC6526", "xaudio2_4.dll"},
    {"2139E6DA-C341-4774-9AC3-B4E026347F64", "xaudio2_5.dll"},
    {"3EDA9B49-2085-498B-9BB2-39A6778493DE", "xaudio2_6.dll"},
    {"4C5E637A-16C7-4DE3-9C46-5ED22181962D", "xaudio2_3.dll"},
    {"4C9B6DDE-6809-46E6-A278-9B6A97588670", "xaudio2_5.dll"},
    {"5A508685-A254-4FBA-9B82-9A24B00306AF", "xaudio2_7.dll"},
    {"629CF0DE-3ECC-41E7-9926-F7E43EEBEC51", "xaudio2_2.dll"},
    {"6A93130E-1D53-41D1-A9CF-E758800BB179", "xaudio2_7.dll"},
    {"8BB7778B-645B-4475-9A73-1DE3170BD3AF", "xaudio2_4.dll"},
    {"9CAB402C-1D37-44B4-886D-FA4F36170A4C", "xaudio2_3.dll"},
    {"B802058A-464A-42DB-BC10-B650D6F2586A", "xaudio2_2.dll"},
    {"C1E3F122-A2EA-442C-854F-20D98F8357A1", "xaudio2_1.dll"},
    {"C7338B95-52B8-4542-AA79-42EB016C8C1C", "xaudio2_4.dll"},
    {"CAC1105F-619B-4D04-831A-44E1CBF12D57", "xaudio2_7.dll"},
    {"CECEC95A-D894-491A-BEE3-5E106FB59F2D", "xaudio2_6.dll"},
    {"D06DF0D0-8518-441E-822F-5451D5C595B8", "xaudio2_5.dll"},
    {"E180344B-AC83-4483-959E-18A5C56A5E19", "xaudio2_3.dll"},
    {"E21A7345-EB21-468E-BE50-804DB97CF708", "xaudio2_1.dll"},
    {"E48C5A3F-93EF-43BB-A092-2C7CEB946F27", "xaudio2_6.dll"},
    {"F4769300-B949-4DF9-B333-00D33932E9A6", "xaudio2_1.dll"},
    {"F5CA7B34-8055-42C0-B836-216129EB7E30", "xaudio2_2.dll"},
    };
}

} // namespace

Rows registryPlan(RegistryUpdate update, int option, std::string_view selection,
                  const std::vector<std::string>& libraries) {
    constexpr auto overrides = "Software\\Wine\\DllOverrides";
    Rows rows;
    switch (update) {
    case RegistryUpdate::System:
        rows = systemRegistryTweaks();
        for (const auto& dll : direct3dOverrideDlls()) {
            rows.push_back({"user", "string", overrides, dll, "native,builtin"});
        }
        for (const auto& dll : xinputOverrideDlls()) {
            rows.push_back({"user", "string", overrides, dll, "builtin,native"});
        }
        appendWindowMetricFonts(rows);
        if (shouldOverrideOpenGl32(option != 0, selection)) {
            rows.push_back({"user", "string", overrides, "opengl32", "native,builtin"});
        }
        break;
    case RegistryUpdate::Component: {
        const bool useNative = option != 0;
        for (const auto& dll : libraries) {
            rows.push_back({"user", useNative ? "string" : "remove", overrides, dll,
                            winComponentOverrideValue(useNative)});
        }
        const int kind = winComponentRegistryKind(selection);
        if (kind == 1) {
            for (const auto& key : audioFilterRegistryKeys()) {
                if (useNative) {
                    rows.push_back({"system", "string", key, "CLSID", audioFilterClsid()});
                    rows.push_back({"system", "hex", key, "FilterData", audioFilterData()});
                    rows.push_back({"system", "string", key, "FriendlyName", "Wave Audio Renderer"});
                } else {
                    rows.push_back({"system", "removeKey", key, "", ""});
                }
            }
        } else if (kind == 2) {
            for (const auto& [classId, library] : xaudioLibraries()) {
                const auto key = "Software\\Classes\\Wow6432Node\\CLSID\\{" + classId + "}\\InprocServer32";
                const auto path = "C:\\windows\\" + winComponentAudioDirectory(useNative) + "\\" + library;
                rows.push_back({"system", "string", key, "", path});
            }
        }
        break;
    }
    case RegistryUpdate::Services:
        return serviceStartValues(option);
    case RegistryUpdate::Joysticks: {
        const auto value = launch::gamepadRegistryValue(option);
        for (const auto& name : joystickRegistryNames()) {
            rows.push_back({"user", value.empty() ? "remove" : "string",
                            "Software\\Wine\\DirectInput\\Joysticks", name, value});
        }
        break;
    }
    case RegistryUpdate::Audio: {
        std::string value;
        if (selection == "alsa-oboe") value = "alsa";
        else if (selection == "pulseaudio-oboe") value = "pulse";
        else if (selection == "directaudio") value = "directaudio";
        if (!value.empty()) rows.push_back({"user", "string", "Software\\Wine\\Drivers", "Audio", value});
        break;
    }
    }
    return rows;
}

} // namespace winlite::wine
