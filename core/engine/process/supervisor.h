#pragma once

#include <cstddef>
#include <cstdint>
#include <optional>
#include <string>

namespace winlite::guest {

std::int32_t startSupervisor(std::int32_t ticket, std::string args, std::string vars,
                             std::string cwd, std::optional<std::string> session, bool debug);

// Copies at most `capacity` bytes of the next event into buffer and returns its tag.
std::int64_t nextSupervisorEvent(char* buffer, std::size_t capacity);

std::int32_t runSupervisorTimed(std::string args, std::string env, std::string cwd, int timeout);

} // namespace winlite::guest
