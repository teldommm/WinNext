#pragma once

#include <array>
#include <cstdint>
#include <sys/types.h>

namespace winlite::guest {

constexpr int MaxCpus = 62;
constexpr int MaxProcesses = 3;
constexpr int MaxHot = 4;
constexpr int MaxHints = 2;

struct Identity {
    pid_t id{};
    uint64_t start{};
    bool operator==(const Identity&) const = default;
};
using Selection = std::array<Identity, MaxHints>;

struct Sample : Identity {
    uint64_t ticks{};
    char name[64]{};
    pid_t parent{};
    char state{};
};

bool parseStat(const char* text, Sample& result);

} // namespace winlite::guest
