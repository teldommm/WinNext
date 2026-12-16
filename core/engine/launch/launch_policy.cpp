#include "launch_policy.h"

namespace winlite::launch {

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

} // namespace winlite::launch
