#pragma once

#include <string>
#include <string_view>
#include <vector>

namespace launch {
std::vector<std::string> box64Preset(std::string_view prefix, std::string_view id);
std::vector<std::string> fexPreset(std::string_view id);
}
