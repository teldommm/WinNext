#pragma once

#include <string>
#include <string_view>
#include <vector>

#include "common/component_kind.h"

namespace winlite::launch {

// "freedreno" for a freedreno graphics driver (case-insensitive), otherwise "zink".
std::string openGlDriver(std::string_view graphicsDriver);

// Wine audio registry value: "alsa", "pulse", "directaudio" or an empty string.
std::string audioRegistryDriver(std::string_view audioDriver);

// The audio components required for the selected driver, in registration order.
std::vector<ComponentKind> audioComponentKinds(std::string_view audioDriver);

enum class MicAction {
    None,
    Expose,
    PermissionDenied,
};

// DirectAudio exposes its microphone only when requested and permitted.
MicAction directAudioMic(bool requested, bool permitted);

// Audio registry is rewritten only when the resolved driver changed.
bool audioRegistryChanged(std::string_view resolvedDriver, std::string_view storedDriver);

// Wine's X11 driver advertises RandR support by importing libXrandr or using its
// query entry point, and by not carrying the "support not compiled in" marker.
bool x11DriverSupportsRandr(std::string_view wineRoot);

struct X11RegistryMutation {
    std::string name;
    std::string value;
    bool remove = false;
};

// Registry values for Software\Wine\X11 Driver. Removed values have no value.
std::vector<X11RegistryMutation> x11DisplayRegistry(bool randrSupported);

} // namespace winlite::launch
