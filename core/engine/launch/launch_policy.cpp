#include "launch_policy.h"

#include <algorithm>
#include <array>
#include <cctype>
#include <filesystem>
#include <fstream>
#include <utility>

namespace winlite::launch {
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

bool hasRandrSupport(const std::filesystem::path& path) {
    std::ifstream input(path.string(), std::ios::binary);
    if (!input) return false;
    constexpr std::string_view unsupported = "XRandR support not compiled in.";
    constexpr std::array<std::string_view, 2> markers{"libXrandr.so", "RRQueryVersion"};
    constexpr std::size_t overlap = 64;
    std::array<char, 1u << 18> buffer{};
    std::string previous;
    bool supported = false;
    while (input) {
        input.read(buffer.data(), static_cast<std::streamsize>(buffer.size()));
        const auto count = static_cast<std::size_t>(input.gcount());
        if (count == 0) break;
        std::string window = std::move(previous);
        window.append(buffer.data(), count);
        if (window.find(unsupported) != std::string_view::npos) return false;
        if (!supported) {
            for (const auto marker : markers) {
                if (window.find(marker) != std::string_view::npos) {
                    supported = true;
                    break;
                }
            }
        }
        const auto keep = std::min(overlap, window.size());
        previous.assign(window.data() + window.size() - keep, keep);
    }
    return supported;
}

} // namespace

std::string openGlDriver(std::string_view graphicsDriver) {
    return equalsIgnoreCase(graphicsDriver, "freedreno") ? "freedreno" : "zink";
}

std::string audioRegistryDriver(std::string_view audioDriver) {
    if (audioDriver == "alsa-oboe") return "alsa";
    if (audioDriver == "pulseaudio-oboe") return "pulse";
    if (audioDriver == "directaudio") return "directaudio";
    return {};
}

std::vector<ComponentKind> audioComponentKinds(std::string_view audioDriver) {
    std::vector<ComponentKind> kinds{ComponentKind::Alsa};
    if (audioDriver == "pulseaudio-oboe") kinds.push_back(ComponentKind::PulseAudio);
    return kinds;
}

MicAction directAudioMic(bool requested, bool permitted) {
    if (!requested) return MicAction::None;
    return permitted ? MicAction::Expose : MicAction::PermissionDenied;
}

bool audioRegistryChanged(std::string_view resolvedDriver, std::string_view storedDriver) {
    return resolvedDriver != storedDriver;
}

bool x11DriverSupportsRandr(std::string_view wineRoot) {
    namespace fs = std::filesystem;
    const fs::path root{std::string(wineRoot)};
    const auto arm = root / "lib/wine/aarch64-unix/winex11.so";
    std::error_code error;
    const auto driver = fs::is_regular_file(arm, error)
            ? arm
            : root / "lib/wine/x86_64-unix/winex11.so";
    if (!fs::is_regular_file(driver, error)) return false;
    return hasRandrSupport(driver);
}

std::vector<X11RegistryMutation> x11DisplayRegistry(bool randrSupported) {
    std::vector<X11RegistryMutation> result;
    for (const auto* name : {"EmulateModelist", "EmulateModeset"}) {
        if (randrSupported) result.push_back({name, "Y", false});
        else result.push_back({name, {}, true});
    }
    result.push_back({"ClientSideWithRender", "N", false});
    return result;
}

} // namespace winlite::launch
