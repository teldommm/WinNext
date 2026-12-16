#pragma once

#include <cstdint>
#include <vector>

#include "common/component_kind.h"

namespace winlite::session {

// Returns the start pass order as indexes into the registration list. Dependencies
// are resolved here, with registration order serving as the stable tie-breaker.
std::vector<int> componentStartOrder(const std::vector<ComponentKind>& registered);

} // namespace winlite::session
