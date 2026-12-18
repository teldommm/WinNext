#include "launch_policy.h"

namespace launch {

std::vector<core::ComponentKind> audioComponentKinds(std::string_view audioDriver) {
    std::vector<core::ComponentKind> kinds{core::ComponentKind::Alsa};
    if (audioDriver == "pulseaudio-oboe") kinds.push_back(core::ComponentKind::PulseAudio);
    return kinds;
}

} // namespace launch
