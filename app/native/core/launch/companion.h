#pragma once

#include <optional>
#include <string>
#include <string_view>

namespace winlite::launch {

struct CompanionStage {
    std::string batchCommand;
    std::string executableCommand;
    std::string executableDirectory;
};

// Stages the optional companion executable inside the container's drive C and
// writes the ASCII batch file that WinHandler executes. Returns no value when
// the executable is unavailable, outside the mapped drives or cannot be staged.
std::optional<CompanionStage> stageCompanion(std::string_view driveC, std::string_view target,
                                             std::string_view drives);

} // namespace winlite::launch
