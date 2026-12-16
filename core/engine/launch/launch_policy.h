#pragma once

#include <string>
#include <string_view>
#include <vector>

#include "common/component_kind.h"

namespace winlite::launch {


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


} // namespace winlite::launch
