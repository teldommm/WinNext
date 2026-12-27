#include "cpu_topology.h"
#include "process/proc_reader.h"
#include <algorithm>
#include <bit>
#include <climits>
#include <cstdlib>

namespace guest {
namespace {
using Values = std::array<int, MaxCpus>;

int value(int dir, const char* path) {
    char buf[64];
    if (proc::readFile(dir, path, buf) < 0) return 0;
    buf[std::strcspn(buf, " \t\r\n")] = 0;
    return proc::number(buf);
}

bool distinct(const Values& values, int n) {
    auto [lo, hi] = std::minmax_element(values.begin(), values.begin() + n);
    return *lo > 0 && *hi > *lo;
}

// A policy can cover several CPUs and its number need not equal their IDs.
void fillPolicies(int dir, Values& clocks, int count) {
    for (int i = 0; i < count; ++i) {
        char path[64], list[512];
        std::snprintf(path, sizeof(path), "cpufreq/policy%d", i);
        proc::File policy(dir, path, O_PATH | O_DIRECTORY);
        if (policy.fd < 0) continue;
        int khz = value(policy.fd, "cpuinfo_max_freq");
        if (!khz || proc::readFile(policy.fd, "related_cpus", list) < 0) continue;
        char* pos = list;
        while (*pos) {
            char* end;
            long id = std::strtol(pos, &end, 10);
            if (end == pos || id < 0 || id >= count) break;
            if (!clocks[id]) clocks[id] = khz;
            pos = end;
        }
    }
}

enum Tier { Unknown, Efficiency, Performance, Prime };
Tier design(unsigned vendor, unsigned part) {
    if (vendor != 0x41) return Unknown;
    switch (part) {
    case 0xd03: case 0xd04: case 0xd05: case 0xd46: case 0xd80: case 0xd88: case 0xd8a:
        return Efficiency; // A35/A53/A55, A510/A520, C1-Nano
    case 0xd07: case 0xd08: case 0xd09: case 0xd0a: case 0xd0b: case 0xd0d:
    case 0xd0e: case 0xd41: case 0xd42: case 0xd47: case 0xd4b: case 0xd4d:
    case 0xd81: case 0xd87: case 0xd89: case 0xd8b: case 0xd90:
        return Performance;
    case 0xd44: case 0xd48: case 0xd4c: case 0xd4e: case 0xd82: case 0xd85: case 0xd8c:
        return Prime; // Cortex-X, C1-Ultra
    default: return Unknown;
    }
}

void readDesigns(int dir, const char* info, Values& tiers, int count) {
    char line[512];
    if (auto* file = std::fopen(info, "r")) {
        int id = -1;
        unsigned vendor = 0, part = 0;
        while (std::fgets(line, sizeof(line), file)) {
            if (std::sscanf(line, "processor : %d", &id) == 1) {
                vendor = part = 0;
            } else if (id >= 0 && id < count &&
                       (std::sscanf(line, "CPU implementer : %x", &vendor) == 1 ||
                        std::sscanf(line, "CPU part : %x", &part) == 1)) {
                tiers[id] = design(vendor, part);
            }
        }
        std::fclose(file);
    }
    for (int i = 0; i < count; ++i) {
        if (tiers[i]) continue;
        char path[80];
        std::snprintf(path, sizeof(path), "cpu%d/regs/identification/midr_el1", i);
        if (proc::readFile(dir, path, line) < 0) continue;
        char* end;
        auto midr = std::strtoull(line, &end, 16);
        if (end != line && !end[std::strspn(end, " \r\n\t")])
            tiers[i] = design((midr >> 24) & 255, (midr >> 4) & 4095);
    }
}
} // namespace

CpuTopology CpuTopology::read(int count, const char* sys, const char* info) {
    if (count < 4 || count > MaxCpus) return {};
    proc::File root(AT_FDCWD, sys, O_PATH | O_DIRECTORY);
    CpuTopology result;
    auto& scores = result.rating;
    auto load = [&](const char* field) {
        for (int i = 0; i < count; ++i) {
            char path[80];
            std::snprintf(path, sizeof(path), "cpu%d/%s", i, field);
            scores[i] = value(root.fd, path);
        }
    };
    load("cpu_capacity");
    if (!distinct(scores, count)) {
        load("cpufreq/cpuinfo_max_freq");
        if (std::find(scores.begin(), scores.begin() + count, 0) != scores.begin() + count)
            fillPolicies(root.fd, scores, count);
    }
    Values tiers{};
    readDesigns(root.fd, info, tiers, count);
    const bool measured = distinct(scores, count);
    if (!measured) {
        scores.fill(0); // Ordinal design tiers are not capacity ratios.
        if (!distinct(tiers, count)) return {};
    }
    const int peak = *std::max_element(scores.begin(), scores.begin() + count);
    for (int i = 0; i < count; ++i) {
        const auto bit = uint64_t{1} << i;
        if (tiers[i] == Efficiency || (!tiers[i] && scores[i] * 100LL < peak * 70LL))
            result.efficiency |= bit;
        else if (measured ? scores[i] == peak : tiers[i] == Prime)
            result.prime |= bit;
        else
            result.performance |= bit;
    }
    // A single big cluster has no separate Prime tier.
    if (!result.performance) {
        result.performance = result.prime;
        result.prime = 0;
    }
    if (!result.performance || !(result.efficiency | result.prime)) return {};
    return result;
}

uint64_t CpuTopology::fastMask(uint64_t allowed, int hot) const {
    if (hot <= 0 || (allowed & ~(prime | performance | efficiency))) return 0;
    auto pool = allowed & prime;
    if (std::popcount(pool) < hot) pool |= allowed & performance;
    // Keep peers together. Never squeeze more hot tasks onto fewer CPUs
    // or split a homogeneous user mask by CPU number.
    return pool != allowed && std::popcount(pool) >= hot ? pool : 0;
}

double CpuTopology::exitScale(uint64_t fast, uint64_t other) const {
    int hi = 0, lo = INT_MAX;
    for (int i = 0; i < MaxCpus; ++i) {
        auto bit = uint64_t{1} << i;
        if (fast & bit) hi = std::max(hi, rating[i]);
        if (other & bit) lo = std::min(lo, rating[i]);
    }
    return lo > 0 && hi > lo ? static_cast<double>(hi) / lo : 1;
}
}
