#pragma once

#include "process/proc_reader.h"
#include <cstdint>

namespace guest {
// Only read percentage nodes. Avoid resetting driver counters shared with the HUD.
class HintGpu {
    const char* path{};
    int64_t rediscoverAt{};
public:
    static int percentage(const char* text) {
        text += std::strspn(text, " \t");
        int load{};
        auto [end, error] = std::from_chars(text, text + std::strlen(text), load);
        if (error != std::errc{} || load < 0 || load > 100) return -1;
        end += std::strspn(end, " \t");
        if (*end == '%') ++end;
        return end[std::strspn(end, " \t\r\n")] ? -1 : load;
    }

    int read(int64_t now) {
        auto sample = [](const char* node) {
            char buf[64];
            auto n = proc::readFile(AT_FDCWD, node, buf);
            return n > 0 && n < 63 ? percentage(buf) : -1;
        };
        if (path) {
            const int value = sample(path);
            if (value >= 0) return value;
            path = nullptr;
        }
        if (now < rediscoverAt) return -1;
        rediscoverAt = now + 30'000'000'000LL;
        for (auto node : {"/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
                          "/sys/class/drm/card0/device/gpu_busy_percent",
                          "/sys/class/kgsl/kgsl-3d0/devfreq/gpu_load",
                          "/sys/class/misc/mali0/device/utilisation",
                          "/sys/class/misc/mali0/device/utilization",
                          "/sys/module/ged/parameters/gpu_loading"}) {
            const int value = sample(node);
            if (value >= 0) {
                path = node;
                return value;
            }
        }
        return -1;
    }
};
}
