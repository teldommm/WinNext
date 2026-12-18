#pragma once

#include <cstdint>
#include <vector>

#include "common/component_kind.h"

namespace session {

// Returns the start pass order as indexes into the registration list. Dependencies
// are resolved here, with registration order serving as the stable tie-breaker.
std::vector<int> componentStartOrder(const std::vector<core::ComponentKind>& registered);

} // namespace session
