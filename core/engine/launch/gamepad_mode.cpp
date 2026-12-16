#include "gamepad_mode.h"

namespace winlite::launch {

int gamepadModeFromSettings(bool exclusive, int inputType) {
    if (!exclusive) return GamepadBoth;
    const bool xinput = (inputType & 0x04) != 0;
    const bool dinput = (inputType & 0x08) != 0;
    if (xinput && dinput) return GamepadBoth;
    if (xinput) return GamepadXInput;
    if (dinput) return GamepadDInput;
    return GamepadNone;
}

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

} // namespace winlite::launch
