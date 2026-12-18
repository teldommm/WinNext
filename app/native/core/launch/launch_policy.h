#pragma once

#include <string_view>
#include <vector>

#include "common/component_kind.h"

namespace launch {

// The audio components required for the selected driver, in registration order.
std::vector<core::ComponentKind> audioComponentKinds(std::string_view audioDriver);

} // namespace launch
