#pragma once

#include <cstdint>

namespace winlite {

// Stable identifiers shared with the Kotlin component tags. Component ordering and
// dependencies belong to the Core; Kotlin only supplies the matching tag when it
// registers its platform-owned component object.
enum class ComponentKind : int32_t {
    SharedMemory = 1,
    NativeX11 = 2,
    Alsa = 3,
    PulseAudio = 4,
    GuestLauncher = 5,
};

} // namespace winlite
