#pragma once

#include <atomic>
#include <chrono>
#include <cstddef>
#include <cstdint>
#include <mutex>
#include "platform/adpf_api.h"

namespace renderer {

// The NDK Performance Hint API (Android 13 / API 33+) is loaded at runtime. Only
// the render thread is in the session. Enabling and closing are serialized with reporting.
class PerfHint {
public:
    ~PerfHint();
    void setEnabled(bool value);

    // One sample per renderFrame. Count scheduling delays during CPU work,
    // but pause across explicit GPU and presentation waits.
    class Work {
    public:
        void pause() {
            if (state != State::Running) return;
            elapsed += Clock::now() - start;
            state = State::Paused;
        }
        void resume() {
            if (state != State::Paused) return;
            start = Clock::now();
            state = State::Running;
        }

    private:
        friend class PerfHint;
        using Clock = std::chrono::steady_clock;
        enum class State { Disabled, Paused, Running };
        Work() = default;
        explicit Work(Clock::time_point now) : state(State::Running), start(now) {}
        State state = State::Disabled;
        Clock::time_point start{};
        Clock::duration elapsed{};
    };

    Work beginWork();
    void reportWork(Work& work, int64_t targetNs);

    // Drop the session while the surface is detached. The setting is retained.
    void close();

private:
    bool resolveApi();
    void closeSession();
    void retryLater();

    platform::AdpfApi api;

    std::atomic<bool> enabled{false};
    std::mutex mutex;
    platform::AdpfApi::Session* session = nullptr;
    int64_t sessionTargetNs = 0;
    std::chrono::steady_clock::time_point retryAt{};
    bool resolved = false;
    bool creationLogged = false;
    bool failureLogged = false;
};

} // namespace renderer
