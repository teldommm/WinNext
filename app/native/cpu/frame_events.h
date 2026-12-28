#pragma once

#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <mutex>
#include <optional>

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

// Commands and frames share one wakeup. X11 holds only a weak reference and
// never waits for a scan or an ADPF call. Keep only the newest complete cycle.
struct FrameEvents {
    std::mutex mutex;
    std::condition_variable wake;
    int64_t listening{};
    std::optional<FrameCycle> pending;

    void publish(int64_t display, FrameCycle cycle) {
        std::unique_lock lock(mutex, std::try_to_lock);
        if (!lock || !listening || listening != display) return;
        pending = cycle;
        wake.notify_one();
    }
};
} // namespace guest
