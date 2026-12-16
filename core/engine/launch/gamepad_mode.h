#pragma once

#include <string>

namespace winlite::launch {

constexpr int GamepadBoth = 0;
constexpr int GamepadXInput = 1;
constexpr int GamepadDInput = 2;
constexpr int GamepadNone = 3;

int gamepadModeFromSettings(bool exclusive, int inputType);
// The DirectInput Joysticks value, or an empty string when no override is needed.
std::string gamepadRegistryValue(int mode);

} // namespace winlite::launch
