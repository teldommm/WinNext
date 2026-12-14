#include "translator_presets.h"

#include <algorithm>
#include <array>

namespace winlite::launch {
namespace {
template<size_t Size>
struct Preset {
    std::string_view id;
    std::array<std::string_view, Size> values;
};

constexpr std::array box64Keys{
    "DYNAREC_SAFEFLAGS", "DYNAREC_FASTNAN", "DYNAREC_FASTROUND", "DYNAREC_X87DOUBLE",
    "DYNAREC_BIGBLOCK", "DYNAREC_STRONGMEM", "DYNAREC_FORWARD", "DYNAREC_CALLRET",
    "DYNAREC_WAIT", "AVX", "UNITYPLAYER", "MMAP32"
};
constexpr Preset<box64Keys.size()> box64Presets[]{
    {"STABILITY",                 {"2", "0", "0", "1", "0", "2", "128", "0", "0", "0", "1", "0"}},
    {"COMPATIBILITY",             {"2", "0", "0", "1", "0", "1", "128", "0", "1", "0", "1", "0"}},
    {"INTERMEDIATE",              {"2", "1", "0", "1", "1", "0", "128", "1", "1", "0", "0", "1"}},
    {"PERFORMANCE",               {"1", "1", "1", "0", "3", "0", "512", "1", "1", "0", "0", "1"}},
    {"DENUVO",                    {"2", "0", "0", "1", "0", "3", "512", "0", "0", "0", "1", "0"}},
    {"UNITY",                     {"1", "1", "1", "0", "3", "1", "512", "1", "0", "2", "0", "0"}},
    {"UNITY_MONO_BLEEDING_EDGE",  {"1", "1", "1", "0", "0", "1", "512", "1", "0", "0", "0", "0"}},
};

constexpr std::array fexKeys{
    "TSOENABLED", "VECTORTSOENABLED", "MEMCPYSETTSOENABLED", "HALFBARRIERTSOENABLED",
    "X87REDUCEDPRECISION", "MULTIBLOCK", "DYNAMICL1CACHE", "DISABLEL2CACHE",
    "SMALLTSCSCALE", "VOLATILEMETADATA", "SMCCHECKS", "HIDEHYPERVISORBIT"
};
constexpr Preset<fexKeys.size()> fexPresets[]{
    {"STABILITY",       {"1", "1", "1", "1", "0", "0"}},
    {"COMPATIBILITY",   {"1", "1", "1", "1", "0", "1"}},
    {"INTERMEDIATE",    {"1", "0", "0", "1", "1", "1"}},
    {"PERFORMANCE",     {"0", "0", "0", "0", "1", "1", "1", "0"}},
    {"PERFORMANCE_TSO", {"1", "0", "0", "0", "1", "1", "1", "0"}},
    {"EXTREME",         {"0", "0", "0", "0", "1", "1", "", "", "1", "1"}},
    {"DENUVO",          {"0", "0", "0", "0", "1", "1", "", "", "1", "1", "full", "1"}},
};

template<size_t Size, size_t Count>
std::vector<std::string> resolve(const std::array<const char*, Size>& keys,
                                 const Preset<Size> (&presets)[Count], std::string_view prefix,
                                 std::string_view id, size_t keyCount) {
    const auto selected = std::ranges::find(presets, id, &Preset<Size>::id);
    if (selected == std::end(presets)) return {};

    std::vector<std::string> entries;
    for (size_t i = 0; i < keyCount; ++i) {
        const auto value = selected->values[i];
        if (!value.empty()) entries.push_back(std::string(prefix) + '_' + keys[i] + '=' + std::string(value));
    }
    return entries;
}
}

std::vector<std::string> box64Preset(std::string_view prefix, std::string_view id) {
    return resolve(box64Keys, box64Presets, prefix, id, prefix == "BOX64" ? box64Keys.size() : 9);
}

std::vector<std::string> fexPreset(std::string_view id) {
    return resolve(fexKeys, fexPresets, "FEX", id, fexKeys.size());
}
}
