#pragma once

#include <array>
#include <cstdint>

namespace winlite::session {

// The prefix remains reserved until after the optional save.
enum class ShutdownStep : int32_t {
    BeforeDrain = 0, Drain = 1, StopComponents = 2,
    SaveIfStopped = 3, Release = 4, Complete = 5,
};

inline constexpr std::array shutdownOrder{
    ShutdownStep::BeforeDrain, ShutdownStep::Drain, ShutdownStep::StopComponents,
    ShutdownStep::SaveIfStopped, ShutdownStep::Release, ShutdownStep::Complete
};

} // namespace winlite::session
