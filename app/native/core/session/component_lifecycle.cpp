#include "component_lifecycle.h"

#include <algorithm>
#include <array>

namespace session {
namespace {

bool dependsOn(core::ComponentKind kind, core::ComponentKind prerequisite) {
    switch (kind) {
    case core::ComponentKind::NativeX11:
        return prerequisite == core::ComponentKind::SharedMemory;
    case core::ComponentKind::PulseAudio:
        return prerequisite == core::ComponentKind::Alsa;
    case core::ComponentKind::GuestLauncher:
        return prerequisite == core::ComponentKind::SharedMemory ||
               prerequisite == core::ComponentKind::NativeX11 ||
               prerequisite == core::ComponentKind::Alsa ||
               prerequisite == core::ComponentKind::PulseAudio;
    case core::ComponentKind::SharedMemory:
    case core::ComponentKind::Alsa:
        return false;
    }
    return false;
}

} // namespace

std::vector<int> componentStartOrder(const std::vector<core::ComponentKind>& registered) {
    const int count = static_cast<int>(registered.size());
    std::vector<int> order;
    order.reserve(registered.size());
    std::vector<bool> placed(registered.size(), false);

    for (int step = 0; step < count; ++step) {
        int selected = -1;
        for (int candidate = 0; candidate < count; ++candidate) {
            if (placed[candidate]) continue;
            bool ready = true;
            for (int prerequisite = 0; prerequisite < count; ++prerequisite) {
                if (placed[prerequisite]) continue;
                if (prerequisite == candidate) continue;
                if (!dependsOn(registered[candidate], registered[prerequisite])) continue;
                ready = false;
                break;
            }
            if (!ready) continue;
            selected = candidate;
            break;
        }
        if (selected < 0) {
            // Unknown kinds cannot participate in dependency resolution. Keep them
            // in registration order after the known graph has been scheduled.
            for (int candidate = 0; candidate < count; ++candidate) {
                if (!placed[candidate]) {
                    selected = candidate;
                    break;
                }
            }
        }
        if (selected < 0) break;
        placed[selected] = true;
        order.push_back(selected);
    }
    return order;
}

} // namespace session
