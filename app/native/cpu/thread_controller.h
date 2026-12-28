#pragma once

#include <array>
#include <atomic>
#include <cstdint>
#include <list>
#include <vector>
#include <sys/types.h>
#include <unordered_map>

#include "cpu_topology.h"

namespace guest {

int setAffinity(pid_t tid, uint64_t mask);
uint64_t getAffinity(pid_t tid);

struct Placement {
    uint64_t ticks{}, current{}, requested{}, effective{};
    uint64_t rejected{}, retryEpoch{};
    double average{}, scale{1};
    unsigned warm{}, cold{}, foreignCount{};
    bool valid{}, hot{}, foreign{}, inherited{}, selected{};
    void clearOwner();
};

// Match the old newest-first task order within each process, including
// after a hash table resize. Processes themselves remain newest-first.
struct TieOrder {
    uint64_t processIndex{};
    uint64_t sequence{};
    bool before(const TieOrder& other) const {
        if (processIndex != other.processIndex) return processIndex < other.processIndex;
        return sequence > other.sequence;
    }
};

struct Task {
    Sample sample;
    Placement place;
    uint64_t sequence{};
    uint64_t hintEpoch{}, hintTicks{};
    double busy{};
    bool hasBusy{};
    int64_t retryTrialAt{};
    bool seen{};
};

struct HintChoice {
    Selection regular{};
    Task* trial{}; // Valid only until the next scan.
};

struct Process {
    Sample sample;
    std::unordered_map<pid_t, Task> tasks;
    uint64_t base{}, nextSequence{};
    uint64_t preferred{};
    int hotCount{};
    std::array<uint64_t, 8> history{};
    uint64_t hintEpoch{}, hintTicks{}, load{};
    bool seen{}, managed{}, top{}, sampled{};
    void remember(uint64_t mask);
};

// One instance per guest, used only by the worker. The two policies share raw
// samples but keep independent baselines, hysteresis and sampling epochs.
struct Controller {
    explicit Controller(int cpuCount);
    Controller(const Controller&) = delete;
    Controller& operator=(const Controller&) = delete;
    void scan(bool placement, bool hints, int64_t now, uint32_t preferredPid = 0);
    void restorePlacement();
    void resetHints();
    HintChoice select(bool holdingPace, const Selection& active, Identity probing, int64_t now);

    std::list<Process> processes;
    CpuTopology topology;
    int cpus{};
    uint64_t online{}, hintEpoch{}, placeEpoch{};
    int64_t lastHint{}, lastPlace{};
    double hz{};
    unsigned failures{};
    bool disabled{}, refresh{true};
    const std::atomic_bool* cancelPlacement{};
    int (*set)(pid_t, uint64_t) = setAffinity;
    uint64_t (*get)(pid_t) = getAffinity;
    const char* root = "/proc";
    std::vector<Sample> snapshot;

private:
    void discover(const Sample& sample, bool hint, bool rescan);
    void sampleTasks(int dir, Process& process, double dt);
    void placeThreads(double dt);
    void classify(Process& process) const;
    void apply(Process& process, Task& task, uint64_t mask);
};

} // namespace guest
