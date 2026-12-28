#pragma once

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <memory>
#include <optional>
#include "frame_events.h"
#include "platform/joined_thread.h"
#include "platform/adpf_api.h"

namespace guest {
struct Frame {
    uint64_t frames{};
    uint32_t window{};
    float refresh{};
    int limit{};
    uint32_t pid{};
};

// Implemented next to the X11 session registry. No server reference escapes.
std::optional<Frame> readFrame(int64_t display, const std::shared_ptr<FrameEvents>& events);

// One worker per guest. UI calls publish commands without waiting for X11,
// procfs or ADPF. A separate cleanup thread owns the final join.
class GuestWorker final {
public:
    explicit GuestWorker(int cpus, const platform::AdpfApi& api = platform::AdpfApi::system());
    ~GuestWorker();
    GuestWorker(const GuestWorker&) = delete;
    GuestWorker& operator=(const GuestWorker&) = delete;
    void placement(bool enabled);
    void hints(int64_t display, bool limited);
    void power(bool limited);
    void stop();

private:
    void run();
    static void* entry(void* arg) noexcept;
    const int cpus_;
    const platform::AdpfApi api_;
    const std::shared_ptr<FrameEvents> events_ = std::make_shared<FrameEvents>();
    platform::JoinedThread thread_;
    std::atomic_bool cancelPlacement_{false};
    bool quit_{}, placement_{}, limited_{};
    int64_t display_{};
    uint64_t placementEpoch_{}, hintsEpoch_{};
};
} // namespace guest
