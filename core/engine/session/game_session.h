#pragma once

#include <cstdint>
#include <functional>

namespace winlite::session {

// Command values shared with GameSession.kt.
enum class GameSessionCommand : int32_t {
    Start = 0,
    Started = 1,
    Pause = 2,
    Resume = 3,
    RequestStop = 4,
    Drain = 5,
    Release = 6,
    StopOrphan = 7,
};

std::int64_t openGameSession(std::int32_t container);

// `interrupted` returns true when pipeline-cache saving must stop early. An
// empty function disables cache saving, matching a missing caller method.
bool gameSessionCommand(std::int64_t token, GameSessionCommand command,
                        const std::function<bool()>& interrupted);

bool acquireContainerEdit(std::int32_t container);
void releaseContainerEdit(std::int32_t container);

} // namespace winlite::session
