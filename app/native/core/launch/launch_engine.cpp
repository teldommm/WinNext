#include "launch_engine.h"

#include <algorithm>
#include <cstdint>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

namespace launch {

core::Entries configured(const core::Entries& container, const core::Entries* shortcut, bool automaticMesa) {
    // A present shortcut list replaces the whole container list, including when it is empty.
    core::Entries entries = shortcut ? *shortcut : container;
    if (automaticMesa && entries.get("MESA_GL_VERSION_OVERRIDE") == "3.3") {
        entries.erase("MESA_GL_VERSION_OVERRIDE");
    }
    return entries;
}

void applyDriver(core::Entries& entries, std::string_view driverDirectory,
                 std::string_view fallbackLibraryPath, std::string_view openGlDriver) {
    auto libraryPath = entries.get("LD_LIBRARY_PATH");
    std::string fullPath(driverDirectory);
    fullPath += ':';
    fullPath += libraryPath.empty() ? fallbackLibraryPath : libraryPath;
    entries.put("LD_LIBRARY_PATH", fullPath);

    if (openGlDriver == "zink") {
        entries.put("GALLIUM_DRIVER", "zink");
        entries.put("MESA_LOADER_DRIVER_OVERRIDE", "zink");
        entries.setDefault("ZINK_DESCRIPTORS", "lazy");
        entries.setDefault("ZINK_DEBUG", "compact");
        return;
    }

    entries.erase("GALLIUM_DRIVER");
    entries.erase("ZINK_DESCRIPTORS");
    entries.erase("ZINK_DEBUG");
    entries.erase("ZINK_INLINE_UNIFORMS");
    if (openGlDriver == "gladio") {
        entries.erase("MESA_LOADER_DRIVER_OVERRIDE");
        return;
    }
    entries.put("MESA_LOADER_DRIVER_OVERRIDE", "kgsl");
    entries.setDefault("FD_MESA_DEBUG", "hiprio");
    entries.setDefault("vblank_mode", "0");
}

std::string_view trim(std::string_view text) {
    while (!text.empty() && static_cast<unsigned char>(text.front()) <= ' ') text.remove_prefix(1);
    while (!text.empty() && static_cast<unsigned char>(text.back()) <= ' ') text.remove_suffix(1);
    return text;
}

std::string asciiLower(std::string_view text) {
    std::string result(text);
    for (char& ch : result) {
        if (ch >= 'A' && ch <= 'Z') ch += 'a' - 'A';
    }
    return result;
}

bool videoOverrideDisabled(std::string_view value) {
    // Modified UTF-8 represents the UTF-16 NUL trimmed by String.trim() as two bytes.
    constexpr std::string_view encodedNul = "\xc0\x80";
    value = trim(value);
    while (value.starts_with(encodedNul)) value = trim(value.substr(encodedNul.size()));
    while (value.ends_with(encodedNul)) value = trim(value.substr(0, value.size() - encodedNul.size()));
    return value.empty() || value == "0";
}

void clearDriverEnvironment(core::Entries& entries) {
    for (auto key : {"ADRENOTOOLS_DRIVER_PATH", "ADRENOTOOLS_HOOKS_PATH", "ADRENOTOOLS_DRIVER_NAME",
                     "ADRENOTOOLS_REDIRECT_DIR", "ADRENOTOOLS_DRIVER_FILE_REDIRECT"}) {
        entries.erase(key);
    }
}

void addGuestDefaults(core::Entries& entries, std::string_view root, std::string_view home,
                      std::string_view user, std::string_view wineBin, std::string_view sharedMemorySocket,
                      std::string_view inputDirectory, std::string_view dns, std::string_view wrapperCache) {
    const auto usr = std::string(root) + "/usr";
    entries.put("HOME", home);
    entries.put("USER", user);
    entries.put("TMPDIR", usr + "/tmp");
    entries.put("XDG_DATA_DIRS", usr + "/share");
    entries.put("LD_LIBRARY_PATH", usr + "/lib:/system/lib64");
    entries.put("XDG_CONFIG_DIRS", usr + "/etc/xdg");
    entries.put("GST_PLUGIN_PATH", usr + "/lib/gstreamer-1.0");
    entries.put("FONTCONFIG_PATH", usr + "/etc/fonts");
    entries.put("VK_LAYER_PATH", usr + "/share/vulkan/implicit_layer.d:" + usr + "/share/vulkan/explicit_layer.d");
    entries.put("WRAPPER_LAYER_PATH", usr + "/lib");
    entries.put("WRAPPER_CACHE_PATH", wrapperCache);
    entries.put("WRAPPER_PIPELINE_CACHE_REQUEST", std::string(wrapperCache) + "/pipeline_cache.request");
    entries.put("WINE_NO_DUPLICATE_EXPLORER", "1");
    entries.put("PREFIX", usr);
    entries.put("DISPLAY", ":0");
    entries.put("WINE_DISABLE_FULLSCREEN_HACK", "1");
    entries.put("GST_PLUGIN_FEATURE_RANK", "ximagesink:3000");
    entries.put("ALSA_CONFIG_PATH", usr + "/share/alsa/alsa.conf:" + usr + "/etc/alsa/conf.d/android_alsa.conf");
    entries.put("ALSA_PLUGIN_DIR", usr + "/lib/alsa-lib");
    entries.put("OPENSSL_CONF", usr + "/etc/tls/openssl.cnf");
    entries.put("SSL_CERT_FILE", usr + "/etc/tls/cert.pem");
    entries.put("SSL_CERT_DIR", usr + "/etc/tls/certs");
    entries.put("WINE_X11FORCEGLX", "1");
    entries.put("WINE_GST_NO_GL", "1");
    entries.put("SteamGameId", "0");
    entries.put("PROTON_AUDIO_CONVERT", "0");
    entries.put("PROTON_VIDEO_CONVERT", "0");
    entries.put("PROTON_DEMUX", "0");
    entries.put("PATH", std::string(wineBin) + ':' + usr + "/bin");
    entries.put("ANDROID_SYSVSHM_SERVER", sharedMemorySocket);
    entries.put("ANDROID_RESOLV_DNS", dns);
    entries.put("WINE_NEW_NDIS", "1");
    entries.put("FAKE_EVDEV_DIR", inputDirectory);
    entries.put("FAKE_EVDEV_VIBRATION", "1");
}

std::string_view fileName(std::string_view path) {
    while (!path.empty() && path.back() == '/') path.remove_suffix(1);
    return path.substr(path.find_last_of('/') + 1);
}

std::vector<std::string> splitCommand(std::string_view command) {
    std::vector<std::string> arguments;
    std::string argument;
    bool quoted = false;
    const auto emit = [&] {
        arguments.push_back(std::move(argument));
        argument.clear();
    };
    // The guest command format retains literal quotes and supports an escaped space outside quotes.
    for (size_t i = 0; i < command.size(); ++i) {
        const char ch = command[i];
        if (ch == '"') {
            argument += ch;
            if (quoted) emit();
            quoted = !quoted;
        } else if (quoted) {
            argument += ch;
        } else if (ch == ' ') {
            if (!argument.empty()) emit();
        } else if (ch == '\\' && i + 1 < command.size() && command[i + 1] == ' ') {
            argument += ' ';
            ++i;
        } else {
            argument += ch;
            if (i + 1 == command.size()) emit();
        }
    }
    return arguments;
}

const char* emulator32(bool arm64, std::string_view selection) {
    if (!arm64) return "Box64";
    return asciiLower(trim(selection)) == "cross86" ? "cross86" : "FEXCore";
}

void removeDisplayX(core::Entries& entries) {
    auto layers = entries.get("VK_INSTANCE_LAYERS");
    std::string filtered;
    while (!layers.empty()) {
        auto separator = layers.find(':');
        auto layer = layers.substr(0, separator);
        if (!layer.empty() && layer != "VK_LAYER_DISPLAYX_display_x") {
            if (!filtered.empty()) filtered += ':';
            filtered += layer;
        }
        if (separator == layers.npos) break;
        layers.remove_prefix(separator + 1);
    }
    if (filtered.empty()) entries.erase("VK_INSTANCE_LAYERS");
    else entries.put("VK_INSTANCE_LAYERS", filtered);
}

void configurePreloads(core::Entries& entries, const std::vector<std::string>& libraries,
                       const std::string* ssbs, const std::string* ssbsPreload) {
    std::vector<std::string> ordered;
    const auto append = [&](std::string_view library) {
        if (std::ranges::find(ordered, library) == ordered.end()) ordered.emplace_back(library);
    };
    const auto appendList = [&](std::string_view list) {
        constexpr std::string_view delimiters = ": \t\r\n\v\f";
        while (!list.empty()) {
            const auto end = list.find_first_of(delimiters);
            const auto library = list.substr(0, end);
            if (!library.empty() && (!ssbs || fileName(library) != "libssbs.so")) append(library);
            if (end == list.npos) break;
            list.remove_prefix(end + 1);
        }
    };

    for (const auto& library : libraries) appendList(library);
    appendList(entries.get("LD_PRELOAD"));
    if (ssbs) entries.put("WINE_FORCE_SSBS", *ssbs);
    if (ssbsPreload) append(*ssbsPreload);
    if (ordered.empty()) {
        entries.erase("LD_PRELOAD");
        return;
    }
    std::string joined;
    for (const auto& library : ordered) {
        if (!joined.empty()) joined += ':';
        joined += library;
    }
    entries.put("LD_PRELOAD", joined);
}

bool pipelineCacheRequested(const core::Entries& entries, std::string_view wrapperCache) {
    return entries.get("WRAPPER_PIPELINE_CACHE_PATH").empty() &&
            entries.get("WRAPPER_CACHE_PATH") == wrapperCache;
}

void applyPipelineCache(core::Entries& entries, std::string_view wrapperCache, const std::string* directory) {
    if (!pipelineCacheRequested(entries, wrapperCache)) return;
    if (!directory) {
        entries.put("WRAPPER_PIPELINE_CACHE", "0");
        return;
    }
    entries.put("WRAPPER_PIPELINE_CACHE_PATH", *directory);
}

std::optional<std::string> ssbsValue(bool supported, bool containerEnabled, std::string_view shortcut) {
    if (!supported) return std::nullopt;
    const bool enabled = shortcut == "1" || (shortcut != "0" && containerEnabled);
    return std::string(enabled ? "1" : "0");
}

std::string cpuTopology(std::string_view cpus, bool sync) {
    if (!sync || cpus.empty()) return {};
    const auto lastCpu = cpus.find_last_not_of(',');
    const auto count = lastCpu == std::string_view::npos ? 0 : 1 + std::ranges::count(cpus.substr(0, lastCpu + 1), ',');
    return std::to_string(count) + ':' + std::string(cpus);
}

namespace {

int decimalDigit(char16_t unit) {
    struct Range {
        char16_t first;
        char16_t last;
    };
    // Unicode decimal digits (General_Category=Nd) in the BMP. Java
    // Character.digit(char, 10) rejects non-digits and surrogate code units.
    constexpr Range ranges[]{
        {0x0030, 0x0039}, {0x0660, 0x0669}, {0x06F0, 0x06F9}, {0x07C0, 0x07C9},
        {0x0966, 0x096F}, {0x09E6, 0x09EF}, {0x0A66, 0x0A6F}, {0x0AE6, 0x0AEF},
        {0x0B66, 0x0B6F}, {0x0BE6, 0x0BEF}, {0x0C66, 0x0C6F}, {0x0CE6, 0x0CEF},
        {0x0D66, 0x0D6F}, {0x0DE6, 0x0DEF}, {0x0E50, 0x0E59}, {0x0ED0, 0x0ED9},
        {0x0F20, 0x0F29}, {0x1040, 0x1049}, {0x1090, 0x1099}, {0x17E0, 0x17E9},
        {0x1810, 0x1819}, {0x1946, 0x194F}, {0x19D0, 0x19D9}, {0x1A80, 0x1A89},
        {0x1A90, 0x1A99}, {0x1B50, 0x1B59}, {0x1BB0, 0x1BB9}, {0x1C40, 0x1C49},
        {0x1C50, 0x1C59}, {0xA620, 0xA629}, {0xA8D0, 0xA8D9}, {0xA900, 0xA909},
        {0xA9D0, 0xA9D9}, {0xA9F0, 0xA9F9}, {0xAA50, 0xAA59}, {0xABF0, 0xABF9},
        {0xFF10, 0xFF19},
    };
    for (const auto range : ranges) {
        if (unit >= range.first && unit <= range.last) return unit - range.first;
    }
    return -1;
}

bool addCpuToMask(std::u16string_view token, int& mask) {
    if (token.empty()) return false;
    bool negative = token.front() == u'-';
    if (negative || token.front() == u'+') token.remove_prefix(1);
    if (token.empty()) return false;
    int number = 0;
    for (const auto unit : token) {
        const int digit = decimalDigit(unit);
        if (digit < 0) return false;
        number = number * 10 + digit;
        if (number > (negative ? 128 : 127)) return false;
    }
    if ((!negative || number == 0) && number < 32) {
        mask |= static_cast<int>(std::uint32_t{1} << number);
    }
    return true;
}

} // namespace

std::optional<int> cpuMask(std::u16string_view cpus) {
    while (!cpus.empty() && cpus.back() == u',') cpus.remove_suffix(1);
    int mask = 0;
    for (std::size_t start = 0; start < cpus.size();) {
        const auto comma = cpus.find(u',', start);
        const auto end = comma == std::u16string_view::npos ? cpus.size() : comma;
        if (!addCpuToMask(cpus.substr(start, end - start), mask)) return std::nullopt;
        if (comma == std::u16string_view::npos) break;
        start = comma + 1;
    }
    return mask;
}

} // namespace launch
