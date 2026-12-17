#include "launch_policy.h"

namespace winlite::launch {

std::vector<ComponentKind> audioComponentKinds(std::string_view audioDriver) {
    std::vector<ComponentKind> kinds{ComponentKind::Alsa};
    if (audioDriver == "pulseaudio-oboe") kinds.push_back(ComponentKind::PulseAudio);
    return kinds;
}

} // namespace winlite::launch
