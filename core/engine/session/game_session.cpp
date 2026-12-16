#include "process/process_runtime.h"
#include "process/pipeline_cache.h"
#include "process/proc_reader.h"
#include "game_session.h"

#include <chrono>
#include <cstdio>
#include <csignal>
#include <cstdint>
#include <exception>
#include <functional>
#include <mutex>
#include <new>
#include <optional>
#include <thread>
#include <unordered_set>

namespace {
using winlite::guest::processRuntime;
namespace proc = winlite::guest::proc;
namespace pipeline = winlite::guest::pipeline;

using winlite::session::GameSessionCommand;
using Command = GameSessionCommand;
enum class State { Preparing, Starting, Running, Stopping, Draining, Stopped };

struct Session {
    std::int32_t container;
    std::int64_t token;
    uint64_t previousGuest;
    State state = State::Preparing;
    bool paused = false;

    bool canStopOrPause() const {
        return state == State::Preparing || state == State::Starting || state == State::Running;
    }
};

std::mutex guard;
std::optional<Session> active;
std::optional<std::int32_t> unconfirmedContainer;
std::unordered_set<std::int32_t> edits;
std::int64_t nextToken = 0;
bool stoppingOrphan = false;

void reportFailure(const char* detail) {
    std::fputs(detail, stderr);
    std::fputc('\n', stderr);
}

void savePipelineCache(const std::function<bool()>& interrupted, uint64_t guest) {
    if (!interrupted) return;
    auto& runtime = processRuntime();
    auto directory = runtime.pipelineDirectory(guest);
    if (directory.empty()) return;

    auto result = pipeline::save(directory, [&] {
        if (runtime.session() != guest) return true;
        return interrupted();
    });
    if (result == pipeline::Timeout) reportFailure("Pipeline cache save timed out");
    if (result == pipeline::Failed) reportFailure("Pipeline cache save failed");
}

bool waitForGuest(int procFd, uint64_t guest, std::chrono::milliseconds timeout) {
    using namespace std::chrono;
    auto& runtime = processRuntime();
    auto deadline = steady_clock::now() + timeout;
    while (runtime.session() == guest && runtime.running(procFd)) {
        if (steady_clock::now() >= deadline) return false;
        std::this_thread::sleep_for(milliseconds(50));
    }
    return true;
}

bool stopGuest(const std::function<bool()>& interrupted, uint64_t guest) {
    using namespace std::chrono_literals;
    if (!guest) return true;

    auto& runtime = processRuntime();
    runtime.control(SIGCONT, 0, guest);
    try {
        savePipelineCache(interrupted, guest);
    } catch (const std::exception& error) {
        reportFailure(error.what());
    }
    runtime.control(SIGTERM, 0, guest);
    proc::File root(AT_FDCWD, "/proc", O_DIRECTORY);
    if (root.fd < 0) return false;
    if (waitForGuest(root.fd, guest, 1500ms)) return true;

    runtime.control(SIGKILL, 0, guest);
    return waitForGuest(root.fd, guest, 1000ms);
}

bool guestStillRunning() {
    if (!unconfirmedContainer) return false;
    proc::File root(AT_FDCWD, "/proc", O_DIRECTORY);
    if (root.fd < 0 || processRuntime().running(root.fd)) return true;
    unconfirmedContainer.reset();
    return false;
}

bool drain(const std::function<bool()>& interrupted, int64_t token, std::unique_lock<std::mutex>& lock) {
    const bool orphan = token == 0;
    auto guest = processRuntime().session();
    if (orphan) {
        if (active || stoppingOrphan || edits.contains(0)) return false;
        stoppingOrphan = true;
    } else {
        if (active->state != State::Stopping) return false;
        active->state = State::Draining;
        if (guest == active->previousGuest) guest = 0;
    }

    lock.unlock();
    bool stopped = false;
    try {
        stopped = stopGuest(interrupted, guest);
    } catch (const std::exception& error) {
        reportFailure(error.what());
    }
    if (!stopped) reportFailure("Could not confirm Wine stopped");
    lock.lock();
    if (orphan) {
        stoppingOrphan = false;
        if (stopped) unconfirmedContainer.reset();
    } else {
        if (!stopped) unconfirmedContainer = active->container;
        active->state = State::Stopped;
    }
    return stopped;
}
}

namespace winlite::session {

std::int64_t openGameSession(std::int32_t container) {
    std::lock_guard lock(guard);
    if (active || stoppingOrphan || edits.contains(container) || edits.contains(0) || guestStillRunning()) return 0;
    if (nextToken == INT64_MAX) nextToken = 0;
    active.emplace(Session{container, ++nextToken, processRuntime().session()});
    return active->token;
}

bool gameSessionCommand(std::int64_t token, GameSessionCommand command,
                        const std::function<bool()>& interrupted) {
    try {
        std::unique_lock lock(guard);
        const auto action = command;
        if (!token && action == Command::StopOrphan) return drain(interrupted, token, lock);
        if (!active || active->token != token) return false;

        auto& session = *active;
        switch (action) {
        case Command::Start:
            if (session.state != State::Preparing) return false;
            session.state = State::Starting;
            return true;
        case Command::Started:
            if (session.state != State::Starting) return false;
            session.state = State::Running;
            if (!session.paused) return true;
            [[fallthrough]];
        case Command::Pause:
        case Command::Resume:
            if (!session.canStopOrPause()) return false;
            session.paused = action != Command::Resume;
            if (session.state == State::Running) {
                auto guest = processRuntime().session();
                if (guest != session.previousGuest) {
                    processRuntime().control(session.paused ? SIGSTOP : SIGCONT, 0, guest);
                }
            }
            return true;
        case Command::RequestStop:
            if (!session.canStopOrPause()) return false;
            session.state = State::Stopping;
            return true;
        case Command::Drain:
            return drain(interrupted, token, lock);
        case Command::Release:
            if (session.state != State::Stopped) return false;
            active.reset();
            return true;
        case Command::StopOrphan:
            return false;
        }
    } catch (const std::exception& error) {
        reportFailure(error.what());
    }
    return false;
}

bool acquireContainerEdit(std::int32_t container) {
    std::lock_guard lock(guard);
    if (edits.contains(0)) return false;
    // Container ID zero reserves the shared runtime and its settings for maintenance.
    if (container == 0) {
        if (active || stoppingOrphan || !edits.empty() || guestStillRunning()) return false;
    } else {
        if (active && active->container == container) return false;
        if (unconfirmedContainer == container && (stoppingOrphan || guestStillRunning())) return false;
    }
    return edits.insert(container).second;
}

void releaseContainerEdit(std::int32_t container) {
    std::lock_guard lock(guard);
    edits.erase(container);
}

} // namespace winlite::session
