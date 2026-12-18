#pragma once

#include <cstddef>
#include <cstdint>
#include <string>
#include <string_view>

#include "common/entries.h"

namespace graphics {

// GPU identity written to the WRAPPER_* variables instead of the real device.
// Empty fields keep the driver value. Stored in graphicsDriverConfig as
// spoofVendorId=...;spoofDeviceId=... and so on.
struct GpuSpoof {
    std::string vendorId, deviceId, deviceName, driverId, driverName, driverInfo, driverVersion;

    static constexpr std::size_t MaxTextLength = 255;

    [[nodiscard]] bool isEmpty() const;
    [[nodiscard]] bool isValid() const;
    [[nodiscard]] GpuSpoof normalized() const;
    [[nodiscard]] std::string writeTo(std::string_view config) const;
    void applyEnv(core::Entries& env) const;

    static GpuSpoof fromConfig(std::string_view config);
    static bool isValidId(std::string_view value);
    // Decimal or 0x hexadecimal ID, or -1 when empty or malformed.
    static long long parseId(std::string_view value);
    static bool isValidDriverVersion(std::string_view value);
    static std::string sanitizeText(std::string_view value);
};

bool applyVulkanDriver(core::Entries& env, const core::Entries& graphicsConfig, bool customRequested,
                       std::string_view customVersion, std::string_view systemVersion);

// Trimmed VKD3D feature level, or "Auto" when unsupported.
std::string normalizeVkd3dFeatureLevel(std::string_view level);

// Mip LOD bias for an aspect-fitted spatial upscale, clamped to [-2, 0].
float autoTextureLodBias(int gameWidth, int gameHeight, int panelWidth, int panelHeight);

// Applies the complete pure graphics configuration: DXVK/VKD3D (or WineD3D)
// variables, WSI flags, the wrapper ICD, GPU spoof, memory options, BCN
// emulation and VkBasalt. Platform lookups (installed driver, assets) stay in
// the Kotlin bridge; "null" for absent graphicsConfig keys mirrors the map
// lookup of the former Kotlin implementation.
void applyGraphicsEnvironment(core::Entries& env, std::string_view wrapper, const core::Entries& wrapperConfig,
                              const core::Entries& graphicsConfig, float lodBias, bool useDri3,
                              std::string_view shareDir, std::string_view stateCachePath,
                              bool hasShortcut, std::string_view sharpnessEffect,
                              std::string_view sharpnessLevel, std::string_view sharpnessDenoise,
                              std::uint32_t gpuVendorId);

} // namespace graphics
