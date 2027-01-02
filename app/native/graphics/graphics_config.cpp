#include "graphics_config.h"
#include "launch/launch_engine.h"

#include <algorithm>
#include <charconv>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

namespace graphics {
namespace {

std::string_view trimView(std::string_view text) {
    while (!text.empty() && static_cast<unsigned char>(text.front()) <= ' ') text.remove_prefix(1);
    while (!text.empty() && static_cast<unsigned char>(text.back()) <= ' ') text.remove_suffix(1);
    return text;
}

std::string trimCopy(std::string_view text) {
    return std::string(trimView(text));
}

std::vector<std::string_view> split(std::string_view text, char separator) {
    std::vector<std::string_view> parts;
    size_t start = 0;
    for (;;) {
        auto end = text.find(separator, start);
        parts.push_back(text.substr(start, end == std::string_view::npos ? text.npos : end - start));
        if (end == std::string_view::npos) break;
        start = end + 1;
    }
    return parts;
}

bool isBlank(std::string_view text) {
    for (char ch : text) {
        if (static_cast<unsigned char>(ch) > ' ') return false;
    }
    return true;
}

bool isDecimalDigit(char ch) { return ch >= '0' && ch <= '9'; }
bool isHexDigit(char ch) {
    return isDecimalDigit(ch) || (ch >= 'a' && ch <= 'f') || (ch >= 'A' && ch <= 'F');
}

std::string asciiLower(std::string_view text) {
    std::string result(text);
    for (char& ch : result) {
        if (ch >= 'A' && ch <= 'Z') ch += 'a' - 'A';
    }
    return result;
}

bool parseIntOrNull(std::string_view text, int& out) {
    if (text.empty()) return false;
    size_t index = 0;
    bool negative = false;
    if (text[0] == '+' || text[0] == '-') {
        negative = text[0] == '-';
        index = 1;
    }
    if (index == text.size()) return false;
    unsigned long long value = 0;
    for (; index < text.size(); ++index) {
        if (!isDecimalDigit(text[index])) return false;
        value = value * 10 + static_cast<unsigned>(text[index] - '0');
        if (value > 2147483648ULL) return false;
    }
    if (negative) {
        if (value > 2147483648ULL) return false;
        out = static_cast<int>(-static_cast<long long>(value));
    } else {
        if (value > 2147483647ULL) return false;
        out = static_cast<int>(value);
    }
    return true;
}

bool parseFloatOrNull(std::string_view text, float& out) {
    auto value = trimView(text);
    if (value.empty()) return false;
    if (value.front() == '+') value.remove_prefix(1);
    if (value.empty()) return false;
    auto result = std::from_chars(value.data(), value.data() + value.size(), out);
    return result.ec == std::errc{} && result.ptr == value.data() + value.size();
}

bool parseDoubleOrNull(std::string_view text, double& out) {
    auto value = trimView(text);
    if (value.empty()) return false;
    if (value.front() == '+') value.remove_prefix(1);
    if (value.empty()) return false;
    auto result = std::from_chars(value.data(), value.data() + value.size(), out);
    return result.ec == std::errc{} && result.ptr == value.data() + value.size();
}

// Java Double.toString keeps a trailing ".0" for integral values.
std::string formatDouble(double value) {
    char buffer[64];
    auto result = std::to_chars(buffer, buffer + sizeof buffer, value);
    std::string text(buffer, result.ptr);
    if (text.find('.') == std::string::npos && text.find('e') == std::string::npos &&
            text.find('E') == std::string::npos) {
        text += ".0";
    }
    return text;
}

std::string formatTwoDecimals(float value) {
    char buffer[64];
    std::snprintf(buffer, sizeof buffer, "%.2f", static_cast<double>(value));
    return buffer;
}

bool isVkd3dFeatureLevel(std::string_view value) {
    static constexpr std::string_view levels[]{
        "Auto", "12_0", "12_1", "12_2", "11_1", "11_0", "10_1", "10_0", "9_3", "9_2", "9_1"
    };
    for (auto level : levels) {
        if (level == value) return true;
    }
    return false;
}

std::string vkd3dFeatureLevel(std::string_view level) {
    auto value = trimView(level);
    return isVkd3dFeatureLevel(value) ? std::string(value) : std::string("Auto");
}

float resolveLodBias(std::string_view value, float autoLodBias) {
    if (value == "auto") return autoLodBias;
    float parsed{};
    if (!parseFloatOrNull(value, parsed)) return 0.0f;
    return std::clamp(parsed, -2.0f, 0.0f);
}

// Rebuilds the "key=value;key=value" form of a parsed graphicsDriverConfig.
std::string serialize(const core::Entries& entries) {
    std::string result;
    for (const auto& [name, value] : entries.items()) {
        if (!result.empty()) result += ';';
        result += name;
        result += '=';
        result += value;
    }
    return result;
}

bool isSpoofKey(std::string_view key) {
    static constexpr std::string_view keys[]{
        "spoofVendorId", "spoofDeviceId", "spoofDeviceName", "spoofDriverId",
        "spoofDriverName", "spoofDriverInfo", "spoofDriverVersion"
    };
    for (auto candidate : keys) {
        if (candidate == key) return true;
    }
    return false;
}

void applyDxvkEnvironment(core::Entries& env, const core::Entries& config, float autoLodBias, std::string_view stateCachePath) {
    std::vector<std::string> options;
    const auto framerate = config.get("framerate");
    if (!framerate.empty() && framerate != "0") {
        options.push_back("dxgi.maxFrameRate = " + std::string(framerate));
        options.push_back("d3d9.maxFrameRate = " + std::string(framerate));
        env.put("DXVK_FRAME_RATE", framerate);
    }
    const auto maxFrameLatency = config.get("maxFrameLatency");
    if (!maxFrameLatency.empty() && maxFrameLatency != "0") {
        options.push_back("dxgi.maxFrameLatency = 1");
        options.push_back("d3d9.maxFrameLatency = 1");
    }

    const auto async = config.get("async");
    if (!async.empty() && async != "0") env.put("DXVK_ASYNC", "1");
    const auto asyncCache = config.get("asyncCache");
    if (!asyncCache.empty() && asyncCache != "0") env.put("DXVK_GPLASYNCCACHE", "1");

    int anisotropy = 0;
    if (!parseIntOrNull(config.get("anisotropy"), anisotropy)) anisotropy = 0;
    anisotropy = std::clamp(anisotropy, 0, 16);
    if (anisotropy > 0) {
        options.push_back("d3d9.samplerAnisotropy = " + std::to_string(anisotropy));
        options.push_back("d3d11.samplerAnisotropy = " + std::to_string(anisotropy));
    }
    const auto bias = resolveLodBias(config.get("lodBias"), autoLodBias);
    if (bias < 0.0f) {
        const auto value = formatTwoDecimals(bias);
        options.push_back("d3d9.samplerLodBias = " + value);
        options.push_back("d3d11.samplerLodBias = " + value);
    }

    if (!options.empty()) {
        std::string joined;
        for (const auto& option : options) {
            if (!joined.empty()) joined += "; ";
            joined += option;
        }
        env.put("DXVK_CONFIG", joined);
    }
    const auto featureLevel = vkd3dFeatureLevel(config.get("vkd3dLevel"));
    if (featureLevel != "Auto") env.put("VKD3D_FEATURE_LEVEL", featureLevel);
    env.put("DXVK_STATE_CACHE_PATH", stateCachePath);
}

void applyWineD3DEnvironment(core::Entries& env, const core::Entries& config, const core::Entries& graphicsConfig) {
    auto spoof = GpuSpoof::fromConfig(serialize(graphicsConfig));
    const auto vendorId = GpuSpoof::parseId(spoof.vendorId);
    const auto deviceId = GpuSpoof::parseId(spoof.deviceId);
    std::string settings = "csmt=0x";
    settings += config.get("csmt");
    settings += ",strict_shader_math=0x";
    settings += config.get("strict_shader_math");
    settings += ",OffscreenRenderingMode=";
    settings += config.get("OffscreenRenderingMode");
    settings += ",VideoMemorySize=";
    settings += config.get("videoMemorySize");
    if (deviceId >= 1 && deviceId <= 0xffff) {
        settings += ",VideoPciDeviceID=" + std::to_string(deviceId);
    }
    if (vendorId >= 1 && vendorId <= 0xffff) {
        settings += ",VideoPciVendorID=" + std::to_string(vendorId);
    }
    settings += ",renderer=";
    settings += config.get("renderer");
    env.put("WINE_D3D_CONFIG", settings);
}

void configureBcn(core::Entries& env, const core::Entries& graphicsConfig, std::uint32_t gpuVendorId) {
    const auto mode = graphicsConfig.get("bcnEmulation");
    if ((mode == "auto" || mode == "full") && graphicsConfig.get("bcnEmulationType") == "compute" &&
            gpuVendorId != 0x5143) {
        env.put("ENABLE_BCN_COMPUTE", "1");
        env.put("BCN_COMPUTE_AUTO", mode == "auto" ? "1" : "0");
    }
    std::string_view emulate = "1";
    if (mode == "auto") emulate = "3";
    else if (mode == "full") emulate = "2";
    else if (mode == "none") emulate = "0";
    env.put("WRAPPER_EMULATE_BCN", emulate);
    env.put("WRAPPER_USE_BCN_CACHE", graphicsConfig.has("bcnEmulationCache")
            ? graphicsConfig.get("bcnEmulationCache") : std::string_view("null"));
}

void configureVkBasalt(core::Entries& env, bool hasShortcut, std::string_view effect,
                       std::string_view sharpnessLevel, std::string_view sharpnessDenoise) {
    if (!hasShortcut || effect == "None") return;
    double level = 100.0, denoise = 100.0;
    if (!parseDoubleOrNull(sharpnessLevel, level)) level = 100.0;
    if (!parseDoubleOrNull(sharpnessDenoise, denoise)) denoise = 100.0;
    env.put("ENABLE_VKBASALT", "1");
    const auto sharpness = formatDouble(level / 100.0);
    env.put("VKBASALT_CONFIG", "effects=" + asciiLower(effect) + ";casSharpness=" + sharpness +
            ";dlsSharpness=" + sharpness + ";dlsDenoise=" + formatDouble(denoise / 100.0) + ";enableOnLaunch=True");
}

} // namespace

bool GpuSpoof::isValidId(std::string_view value) {
    auto text = trimView(value);
    if (text.empty()) return true;
    if (text.size() > 2 && text[0] == '0' && (text[1] == 'x' || text[1] == 'X')) {
        auto digits = text.substr(2);
        if (digits.empty() || digits.size() > 8) return false;
        for (char ch : digits) {
            if (!isHexDigit(ch)) return false;
        }
        return true;
    }
    if (text.size() > 10) return false;
    unsigned long long number = 0;
    for (char ch : text) {
        if (!isDecimalDigit(ch)) return false;
        number = number * 10 + static_cast<unsigned>(ch - '0');
    }
    return number <= 0xFFFFFFFFULL;
}

long long GpuSpoof::parseId(std::string_view value) {
    auto text = trimView(value);
    if (text.empty() || !isValidId(text)) return -1;
    if (text.size() > 2 && text[0] == '0' && (text[1] == 'x' || text[1] == 'X')) {
        unsigned long long number = 0;
        for (char ch : text.substr(2)) {
            number = number * 16 + (isDecimalDigit(ch) ? static_cast<unsigned>(ch - '0')
                                                       : static_cast<unsigned>((ch & ~0x20) - 'A' + 10));
        }
        return static_cast<long long>(number);
    }
    unsigned long long number = 0;
    for (char ch : text) number = number * 10 + static_cast<unsigned>(ch - '0');
    return static_cast<long long>(number);
}

bool GpuSpoof::isValidDriverVersion(std::string_view value) {
    auto text = trimView(value);
    if (text.empty() || isValidId(text)) return true;
    auto parts = split(text, '.');
    if (parts.size() < 2 || parts.size() > 4) return false;
    for (size_t index = 0; index < parts.size(); ++index) {
        const auto part = parts[index];
        const auto maximum = index == 0 ? size_t{4} : size_t{5};
        if (part.empty() || part.size() > maximum) return false;
        for (char ch : part) {
            if (!isDecimalDigit(ch)) return false;
        }
    }
    return true;
}

std::string GpuSpoof::sanitizeText(std::string_view value) {
    std::string result;
    result.reserve(std::min<std::size_t>(value.size(), MaxTextLength));
    std::size_t characters = 0;
    for (std::size_t index = 0; index < value.size() && characters < MaxTextLength;) {
        const auto unit = static_cast<unsigned char>(value[index]);
        std::size_t length = 1;
        if ((unit & 0xE0) == 0xC0) length = 2;
        else if ((unit & 0xF0) == 0xE0) length = 3;
        else if ((unit & 0xF8) == 0xF0) length = 4;
        if (index + length > value.size()) length = 1;
        const char first = value[index];
        if (!(first == ';' || first == '=' || first == '\n' || first == '\r')) {
            result.append(value.data() + index, length);
            ++characters;
        }
        index += length;
    }
    return result;
}

GpuSpoof GpuSpoof::fromConfig(std::string_view config) {
    core::Entries values;
    for (auto token : split(config, ';')) {
        auto separator = token.find('=');
        if (separator == std::string_view::npos || separator == 0) continue;
        values.put(trimView(token.substr(0, separator)), token.substr(separator + 1));
    }
    auto read = [&](std::string_view key) { return trimCopy(values.get(key)); };
    GpuSpoof spoof;
    spoof.vendorId = read("spoofVendorId");
    spoof.deviceId = read("spoofDeviceId");
    spoof.deviceName = read("spoofDeviceName");
    spoof.driverId = read("spoofDriverId");
    spoof.driverName = read("spoofDriverName");
    spoof.driverInfo = read("spoofDriverInfo");
    spoof.driverVersion = read("spoofDriverVersion");
    return spoof;
}

bool GpuSpoof::isEmpty() const {
    return isBlank(vendorId) && isBlank(deviceId) && isBlank(deviceName) && isBlank(driverId) &&
            isBlank(driverName) && isBlank(driverInfo) && isBlank(driverVersion);
}

bool GpuSpoof::isValid() const {
    return isValidId(vendorId) && isValidId(deviceId) && isValidId(driverId) &&
            isValidDriverVersion(driverVersion);
}

GpuSpoof GpuSpoof::normalized() const {
    GpuSpoof result;
    result.vendorId = trimCopy(vendorId);
    result.deviceId = trimCopy(deviceId);
    result.deviceName = trimCopy(sanitizeText(deviceName));
    result.driverId = trimCopy(driverId);
    result.driverName = trimCopy(sanitizeText(driverName));
    result.driverInfo = trimCopy(sanitizeText(driverInfo));
    result.driverVersion = trimCopy(driverVersion);
    return result;
}

std::string GpuSpoof::writeTo(std::string_view config) const {
    std::vector<std::string> output;
    for (auto token : split(config, ';')) {
        auto value = trimView(token);
        if (value.empty()) continue;
        auto separator = value.find('=');
        auto key = trimView(value.substr(0, separator));
        if (isSpoofKey(key)) continue;
        output.emplace_back(value);
    }
    const auto n = normalized();
    const std::pair<std::string_view, std::string> fields[]{
        {"spoofVendorId", n.vendorId},
        {"spoofDeviceId", n.deviceId},
        {"spoofDeviceName", n.deviceName},
        {"spoofDriverId", n.driverId},
        {"spoofDriverName", n.driverName},
        {"spoofDriverInfo", n.driverInfo},
        {"spoofDriverVersion", n.driverVersion},
    };
    for (const auto& [key, value] : fields) {
        if (!value.empty()) output.push_back(std::string(key) + '=' + value);
    }
    std::string joined;
    for (const auto& token : output) {
        if (!joined.empty()) joined += ';';
        joined += token;
    }
    return joined;
}

void GpuSpoof::applyEnv(core::Entries& env) const {
    const auto n = normalized();
    if (!n.vendorId.empty() && isValidId(n.vendorId)) env.put("WRAPPER_VENDOR_ID", n.vendorId);
    if (!n.deviceId.empty() && isValidId(n.deviceId)) env.put("WRAPPER_DEVICE_ID", n.deviceId);
    if (!n.deviceName.empty()) env.put("WRAPPER_DEVICE_NAME", n.deviceName);
    if (!n.driverId.empty() && isValidId(n.driverId)) env.put("WRAPPER_DRIVER_ID", n.driverId);
    if (!n.driverName.empty()) env.put("WRAPPER_DRIVER_NAME", n.driverName);
    if (!n.driverInfo.empty()) env.put("WRAPPER_DRIVER_INFO", n.driverInfo);
    if (!n.driverVersion.empty() && isValidDriverVersion(n.driverVersion)) {
        env.put("WRAPPER_DRIVER_VERSION", n.driverVersion);
    }
}

static std::string vulkanPatch(std::string_view version) {
    auto parts = split(version, '.');
    if (parts.size() < 3) return {};
    auto candidate = parts[2];
    if (candidate.empty()) return {};
    for (char ch : candidate) {
        if (!isDecimalDigit(ch)) return {};
    }
    return std::string(candidate);
}

bool applyVulkanDriver(core::Entries& env, const core::Entries& graphicsConfig, bool customRequested,
                       std::string_view customVersion, std::string_view systemVersion) {
    auto patch = vulkanPatch(customVersion);
    const bool fallback = customRequested && patch.empty();
    if (fallback) launch::clearDriverEnvironment(env);
    if (patch.empty()) patch = vulkanPatch(systemVersion);
    const auto version = graphicsConfig.has("vulkanVersion") ? graphicsConfig.get("vulkanVersion") : "null";
    env.put("WRAPPER_VK_VERSION", std::string(version) + '.' + (patch.empty() ? "0" : patch));
    env.put("WRAPPER_EXTENSION_BLACKLIST", graphicsConfig.has("blacklistedExtensions")
            ? graphicsConfig.get("blacklistedExtensions") : "null");
    return fallback;
}

std::string normalizeVkd3dFeatureLevel(std::string_view level) {
    return vkd3dFeatureLevel(level);
}

float autoTextureLodBias(int gameWidth, int gameHeight, int panelWidth, int panelHeight) {
    if (gameWidth <= 0 || gameHeight <= 0 || panelWidth <= 0 || panelHeight <= 0) return 0.0f;
    const float wide = static_cast<float>(std::max(panelWidth, panelHeight)) /
                       static_cast<float>(std::max(gameWidth, gameHeight));
    const float tall = static_cast<float>(std::min(panelWidth, panelHeight)) /
                       static_cast<float>(std::min(gameWidth, gameHeight));
    const float scale = std::min(wide, tall);
    if (scale <= 1.0f) return 0.0f;
    const float bias = static_cast<float>(-std::log(static_cast<double>(scale)) / std::log(2.0));
    return std::max(bias, -2.0f);
}

void applyGraphicsEnvironment(core::Entries& env, std::string_view wrapper, const core::Entries& wrapperConfig,
                              const core::Entries& graphicsConfig, float lodBias, bool useDri3,
                              std::string_view shareDir, std::string_view stateCachePath,
                              bool hasShortcut, std::string_view sharpnessEffect,
                              std::string_view sharpnessLevel, std::string_view sharpnessDenoise,
                              std::uint32_t gpuVendorId) {
    const auto version = wrapperConfig.get("version");
    const bool usesDxvk = wrapper.find("dxvk") != std::string_view::npos;
    if (usesDxvk) {
        applyDxvkEnvironment(env, wrapperConfig, lodBias, stateCachePath);
        if (version == "1.11.1-sarek") env.put("WRAPPER_NO_PATCH_OPCONSTCOMP", "1");
    } else {
        applyWineD3DEnvironment(env, wrapperConfig, graphicsConfig);
    }
    if (!useDri3) {
        const auto flags = env.get("MESA_VK_WSI_DEBUG");
        bool present = false;
        for (auto token : split(flags, ',')) {
            if (trimView(token) == "sw") present = true;
        }
        if (!present) {
            std::string updated(flags);
            if (updated.empty()) updated = "sw";
            else {
                updated += ',';
                updated += "sw";
            }
            env.put("MESA_VK_WSI_DEBUG", updated);
        }
    }
    env.put("VK_ICD_FILENAMES", std::string(shareDir) + "/vulkan/icd.d/wrapper_icd.aarch64.json");

    if (version != "1.11.1-sarek") GpuSpoof::fromConfig(serialize(graphicsConfig)).applyEnv(env);

    int maxMemory = 0;
    if (!parseIntOrNull(graphicsConfig.get("maxDeviceMemory"), maxMemory)) maxMemory = 0;
    if (maxMemory > 0) env.put("WRAPPER_VMEM_MAX_SIZE", graphicsConfig.get("maxDeviceMemory"));
    env.put("WRAPPER_MEMORY_BUDGET_MODE",
            graphicsConfig.has("memoryBudgetMode") ? graphicsConfig.get("memoryBudgetMode") : std::string_view("off"));
    env.put("MESA_VK_WSI_PRESENT_MODE",
            graphicsConfig.has("presentMode") ? graphicsConfig.get("presentMode") : std::string_view("null"));
    env.put("WRAPPER_RESOURCE_TYPE",
            graphicsConfig.has("resourceType") ? graphicsConfig.get("resourceType") : std::string_view("null"));
    env.put("WRAPPER_DISABLE_PRESENT_WAIT",
            graphicsConfig.has("disablePresentWait") ? graphicsConfig.get("disablePresentWait") : std::string_view("null"));

    configureBcn(env, graphicsConfig, gpuVendorId);
    configureVkBasalt(env, hasShortcut, sharpnessEffect, sharpnessLevel, sharpnessDenoise);
}

} // namespace graphics
