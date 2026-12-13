#include "winlator/process/process_runtime.h"
#include "winlator/process/pipeline_cache.h"
#include "winlator/process/proc_reader.h"

#include <android/log.h>
#include <jni.h>
#include <chrono>
#include <csignal>
#include <cstdint>
#include <mutex>
#include <new>
#include <optional>
#include <thread>
#include <unordered_set>

namespace {
using winlite::guest::processRuntime;
namespace proc = winlite::guest::proc;
namespace pipeline = winlite::guest::pipeline;

enum class Command : jint { Start, Started, Pause, Resume, RequestStop, Drain, Release, StopOrphan };
enum class State { Preparing, Starting, Running, Stopping, Draining, Stopped };

struct Session {
    jint container;
    jlong token;
    uint64_t previousGuest;
    State state = State::Preparing;
    bool paused = false;

    bool canStopOrPause() const {
        return state == State::Preparing || state == State::Starting || state == State::Running;
    }
};

std::mutex guard;
std::optional<Session> active;
std::unordered_set<jint> edits;
jlong nextToken = 0;
bool stoppingOrphan = false;

void reportFailure(const char* detail) {
    __android_log_print(ANDROID_LOG_WARN, "WinLiteSession", "%s", detail);
}

void savePipelineCache(JNIEnv* env, jobject caller, uint64_t guest) {
    auto& runtime = processRuntime();
    auto directory = runtime.pipelineDirectory(guest);
    if (directory.empty()) return;
    auto type = env->GetObjectClass(caller);
    if (!type) return;
    auto interrupted = env->GetMethodID(type, "isInterrupted", "()Z");
    env->DeleteLocalRef(type);
    if (!interrupted) return;

    auto result = pipeline::save(directory, [&] {
        if (runtime.session() != guest) return true;
        bool stop = env->CallBooleanMethod(caller, interrupted);
        return env->ExceptionCheck() || stop;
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

bool stopGuest(JNIEnv* env, jobject caller, uint64_t guest) {
    using namespace std::chrono_literals;
    if (!guest) return true;

    auto& runtime = processRuntime();
    runtime.control(SIGCONT, 0, guest);
    try {
        savePipelineCache(env, caller, guest);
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

bool drain(JNIEnv* env, jobject caller, jlong token, std::unique_lock<std::mutex>& lock) {
    const bool orphan = token == 0;
    auto guest = processRuntime().session();
    if (orphan) {
        if (active || stoppingOrphan) return false;
        stoppingOrphan = true;
    } else {
        if (active->state != State::Stopping) return false;
        active->state = State::Draining;
        if (guest == active->previousGuest) guest = 0;
    }

    lock.unlock();
    bool stopped = false;
    try {
        stopped = stopGuest(env, caller, guest);
    } catch (const std::exception& error) {
        reportFailure(error.what());
    }
    if (!stopped) reportFailure("Could not confirm Wine stopped");
    lock.lock();
    if (orphan) stoppingOrphan = false;
    else active->state = State::Stopped;
    return stopped;
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_winlator_cmod_core_GameSession_nativeOpen(JNIEnv*, jclass, jint container) {
    std::lock_guard lock(guard);
    if (active || stoppingOrphan || edits.contains(container)) return 0;
    if (nextToken == INT64_MAX) nextToken = 0;
    active.emplace(Session{container, ++nextToken, processRuntime().session()});
    return active->token;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_GameSession_nativeCommand(
        JNIEnv* env, jclass, jlong token, jint command, jobject caller) {
    try {
        std::unique_lock lock(guard);
        const auto action = static_cast<Command>(command);
        if (!token && action == Command::StopOrphan) return drain(env, caller, token, lock);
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
            return drain(env, caller, token, lock);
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

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_GuestProcesses_acquireContainerEdit(JNIEnv* env, jclass, jint container) {
    try {
        std::lock_guard lock(guard);
        if (active && active->container == container) return false;
        return edits.insert(container).second;
    } catch (const std::bad_alloc&) {
        if (auto error = env->FindClass("java/lang/OutOfMemoryError")) {
            env->ThrowNew(error, "Could not reserve container access");
        }
        return false;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_winlator_cmod_core_GuestProcesses_releaseContainerEdit(JNIEnv*, jclass, jint container) {
    std::lock_guard lock(guard);
    edits.erase(container);
}
