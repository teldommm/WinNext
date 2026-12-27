#pragma once

#include "process/process_identity.h"
#include <array>

namespace guest {
struct CpuTopology {
    uint64_t prime{}, performance{}, efficiency{};
    std::array<int, MaxCpus> rating{};

    // Empty masks leave scheduling to the OS.
    static CpuTopology read(int count, const char* sys = "/sys/devices/system/cpu",
                            const char* info = "/proc/cpuinfo");
    uint64_t fastMask(uint64_t allowed, int hot) const;
    double exitScale(uint64_t fast, uint64_t other) const;
};
}
