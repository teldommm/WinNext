#pragma once

#include <atomic>
#include <chrono>
#include <cstddef>
#include <cstdint>
#include <mutex>
#include <optional>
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
    struct Work {
        using Clock = std::chrono::steady_clock;
        bool enabled = false;
        std::optional<Clock::time_point> start;
        Clock::duration elapsed{};

        void pause() {
            if (!start) return;
            elapsed += Clock::now() - *start;
            start.reset();
        }

        void resume() {
            if (enabled && !start) start = Clock::now();
        }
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
