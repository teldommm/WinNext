#pragma once
#include <algorithm>
#include <array>
#include <chrono>
#include <cstdint>

namespace x11 {
// Source frames only. Both producer and HUD snapshot hold the display lock.
class FrameIntervals {
    std::array<int64_t, 512> times{};
    size_t cursor{}, count{};
public:
    void reset() { cursor = count = 0; }
    void record(std::chrono::steady_clock::duration elapsed) {
        if (elapsed <= decltype(elapsed)::zero()) return;
        times[cursor] = std::chrono::duration_cast<std::chrono::nanoseconds>(elapsed).count();
        cursor = (cursor + 1) % times.size();
        count = std::min(times.size(), count + 1);
    }
    int64_t p99() const {
        if (count < 2) return 0;
        auto sample = times;
        auto rank = sample.begin() + (99 * count - 1) / 100;
        std::nth_element(sample.begin(), rank, sample.begin() + count);
        return *rank;
    }
};
}
