#include "gamepad_mode.h"

namespace launch {

std::string gamepadRegistryValue(int mode) {
    switch (mode) {
    case GamepadXInput:
    case GamepadNone:
        return "disabled";
    case GamepadDInput:
        return "override";
    default:
        return {};
    }
}

} // namespace launch
