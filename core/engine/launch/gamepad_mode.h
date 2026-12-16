#pragma once

#include <string>

namespace winlite::launch {

constexpr int GamepadXInput = 1;
constexpr int GamepadDInput = 2;
constexpr int GamepadNone = 3;

// The DirectInput Joysticks value, or an empty string when no override is needed.
std::string gamepadRegistryValue(int mode);

} // namespace winlite::launch
