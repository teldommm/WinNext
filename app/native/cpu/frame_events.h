#pragma once

#include <chrono>
#include <cstdint>

namespace guest {
using FrameClock = std::chrono::steady_clock;

// A guest cycle runs from one accepted source frame to the next. It includes
// producer waits and measures wall time at the X11 input boundary.
struct FrameCycle {
    uint32_t window;
    float refresh;
    int limit;
    FrameClock::time_point begin, end;
};

} // namespace guest
