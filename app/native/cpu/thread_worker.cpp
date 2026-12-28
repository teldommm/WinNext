#include "thread_worker.h"
#include "hint_policy.h"
#include "hint_gpu.h"

#include <algorithm>
#include <chrono>
#include <cerrno>
#include <cmath>
#include <limits>
#include <memory>
#include <system_error>
#include <sys/resource.h>
#ifdef __ANDROID__
#include <android/log.h>
#define GUEST_LOG(...) __android_log_print(ANDROID_LOG_DEBUG, "GameThreadHints", __VA_ARGS__)
#else
#define GUEST_LOG(...) ((void)0)
#endif

namespace guest {
using platform::AdpfApi;
namespace {
constexpr int64_t Second = 1'000'000'000;
constexpr int64_t Idle = std::numeric_limits<int64_t>::max();
constexpr int64_t ScanInterval = 900'000'000;
constexpr float ThermalCutoff = 0.95f;

int64_t nowNs() {
    timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return ts.tv_sec * Second + ts.tv_nsec;
}

void check(int error) {
    if (error) throw std::system_error(error, std::generic_category());
}

class GuestHints {
    const AdpfApi& api;
    std::unique_ptr<AdpfApi::Session, decltype(AdpfApi::close)> session;
    std::unique_ptr<AThermalManager, decltype(AdpfApi::releaseThermal)> thermal;
    Selection active{};
    HintPolicy policy;
    HintGpu gpu;
    int64_t target{}, nextThermal{}, interval{};
    FrameClock::time_point lastEnd{};
    float heat{};
    unsigned failures{};

    void fail() {
        close();
        policy.cancel();
        constexpr int delays[] = {1, 3, 10, 30};
        const auto delay = delays[std::min(failures, 3u)];
        failures = std::min(failures + 1, 4u);
        sampleAt = nowNs() + delay * Second;
        GUEST_LOG("ADPF session failed, retry in %d s", delay);
    }

    bool configure(const Selection& next, int64_t desired) {
        std::array<int32_t, MaxHints> tids{};
        size_t count = 0;
        for (auto thread : next) if (thread.id) tids[count++] = thread.id;
        if (session && next != active) {
            if (!api.setThreads || api.setThreads(session.get(), tids.data(), count)) close();
            else lastEnd = FrameClock::now();
        }
        if (session && desired != target) {
            if (api.updateTarget && !api.updateTarget(session.get(), desired)) {
                target = desired;
                lastEnd = FrameClock::now();
            } else close();
        }
        if (!session) {
            auto* manager = api.get();
            if (!manager) return false;
            session.reset(api.create(manager, tids.data(), count, desired));
            if (!session) return false;
            const auto rate = api.preferredRate ? api.preferredRate(manager) : 0;
            interval = std::clamp<int64_t>(rate > 0 ? rate : 45'000'000, 30'000'000, 60'000'000);
            reportAt = nowNs() + interval;
            target = desired;
            lastEnd = FrameClock::now();
        }
        active = next;
        return true;
    }

public:
    int64_t reportAt{Idle};
    int64_t sampleAt{Idle};
    explicit GuestHints(const AdpfApi& functions) : api(functions), session(nullptr, api.close),
        thermal(nullptr, api.releaseThermal) {}

    void close() {
        reportAt = Idle;
        session.reset();
        active = {};
    }

    void reset() {
        close();
        policy = {};
        heat = 0;
        nextThermal = 0;
        failures = 0;
        thermal.reset();
    }

    void prepare(Controller& controller, Frame frame) {
        if (!policy.lastAt || !policy.changed(frame)) return;
        close();
        policy = {};
        controller.resetHints();
    }

    void suspend() {
        close();
        policy = {};
    }

    void report(const FrameCycle& cycle) {
        if (!session) return;
        reportAt = nowNs() + interval;
        if (cycle.window != policy.last.window || cycle.limit != policy.last.limit ||
            cycle.refresh != policy.last.refresh) {
            close();
            policy.cancel();
            return;
        }
        // Reject cycles spanning a session/thread change, duplicates, stale work
        // and the gap across a pause. Never turn a missing sample into a boost.
        const auto now = FrameClock::now();
        if (cycle.begin < lastEnd || cycle.end <= cycle.begin || cycle.end > now) return;
        lastEnd = cycle.end;
        const auto work = std::chrono::duration_cast<std::chrono::nanoseconds>(cycle.end - cycle.begin);
        if (work.count() > std::max(Second / 4, target * 2) ||
            now - cycle.end > std::chrono::milliseconds(250)) return;
        if (api.report(session.get(), work.count())) fail();
        else failures = 0;
    }

    void update(Controller& controller, Frame frame, int64_t sampled, bool limited) {
        if (limited || !frame.window) {
            if (policy.lastAt) controller.resetHints();
            suspend();
            return;
        }
        const auto rate = policy.sample(frame, sampled);
        if (rate.fps <= 0 || rate.sleeping) {
            policy.cancel();
            close();
            return;
        }
        if (sampled >= nextThermal && api.acquireThermal && api.releaseThermal && api.headroom) {
            if (!thermal) thermal.reset(api.acquireThermal());
            const float reading = thermal ? api.headroom(thermal.get(), 5) : 0.f;
            heat = std::isfinite(reading) ? reading : 0.f;
            nextThermal = nowNs() + 10 * Second;
        }
        if (heat >= ThermalCutoff) {
            policy.cancel();
            close();
            return;
        }
        auto next = policy.choose(controller, active, rate, [&] { return gpu.read(sampled); });
        // Use three full one-second intervals to avoid a short, noisy tail.
        if (policy.probing.id) sampleAt = sampled + Second;
        if (!next[0].id) {
            close();
            return;
        }
        const int64_t budget = std::llround(Second / rate.goal);
        if (!configure(next, budget)) fail();
    }
};

} // namespace

GuestWorker::GuestWorker(int cpus, const AdpfApi& api) : cpus_(cpus), api_(api) {
    pthread_condattr_t attr;
    check(pthread_condattr_init(&attr));
    int err = pthread_condattr_setclock(&attr, CLOCK_MONOTONIC);
    if (!err) err = pthread_cond_init(&wake_, &attr);
    pthread_condattr_destroy(&attr);
    check(err);
    err = thread_.start(entry, this);
    if (err) {
        pthread_cond_destroy(&wake_);
        check(err);
    }
}

GuestWorker::~GuestWorker() {
    stop();
    thread_.join();
    pthread_cond_destroy(&wake_);
}

void* GuestWorker::entry(void* arg) noexcept {
#ifdef __ANDROID__
    pthread_setname_np(pthread_self(), "WinLiteGuest");
#endif
    setpriority(PRIO_PROCESS, 0, 10);
    try {
        static_cast<GuestWorker*>(arg)->run();
    } catch (const std::exception& e) {
        GUEST_LOG("Guest worker stopped: %s", e.what());
    } catch (...) {
        GUEST_LOG("Guest worker stopped");
    }
    return nullptr;
}

void GuestWorker::run() {
    Controller controller(cpus_);
    controller.cancelPlacement = &cancelPlacement_;
    GuestHints hints(api_);
    int64_t placeAt = Idle;
    uint64_t placementEpoch = 0, hintsEpoch = 0;
    std::unique_lock lock(mutex_);
    while (!quit_) {
        const auto now = nowNs();
        if (placementEpoch != placementEpoch_) {
            placementEpoch = placementEpoch_;
            if (controller.lastPlace) {
                lock.unlock();
                controller.restorePlacement();
                lock.lock();
                if (quit_ || placementEpoch != placementEpoch_) continue;
            }
            placeAt = placement_ && !controller.disabled ? now + 2 * Second : Idle;
        }
        // Generation changes catch stop/start pairs coalesced during a slow scan.
        if (hintsEpoch != hintsEpoch_) {
            hintsEpoch = hintsEpoch_;
            hints.sampleAt = display_ ? now : Idle;
            lock.unlock();
            controller.resetHints();
            hints.reset();
            lock.lock();
            continue;
        }
        if (limited_ && hints.reportAt != Idle) {
            lock.unlock();
            hints.suspend();
            lock.lock();
            continue;
        }
        // Coalesce placement with the nearest hints scan, retaining the two-second
        // placement cadence on average without enumerating /proc twice.
        const bool share = hints.sampleAt != Idle && placeAt != Idle &&
            std::abs(placeAt - hints.sampleAt) <= ScanInterval / 2;
        const auto scanAt = share ? hints.sampleAt : std::min(placeAt, hints.sampleAt);
        const auto due = std::min(scanAt, hints.reportAt);
        if (due == Idle) {
            check(pthread_cond_wait(&wake_, mutex_.native_handle()));
            continue;
        }
        if (due > now) {
            timespec until{static_cast<time_t>(due / Second), static_cast<long>(due % Second)};
            const int err = pthread_cond_timedwait(&wake_, mutex_.native_handle(), &until);
            if (err != ETIMEDOUT) check(err);
            continue;
        }
        if (hints.reportAt < scanAt) {
            const auto display = display_;
            lock.unlock();
            const auto cycle = readCycle(display);
            lock.lock();
            if (quit_ || limited_ || hintsEpoch != hintsEpoch_) continue;
            lock.unlock();
            if (cycle) hints.report(*cycle);
            else hints.suspend();
            lock.lock();
            continue;
        }
        bool place = share || now >= placeAt, hint = now >= hints.sampleAt;
        if (place) cancelPlacement_.store(false);
        const auto display = display_;
        lock.unlock();
        const auto frame = hint ? readFrame(display) : std::nullopt;
        lock.lock();
        if (quit_ || hintsEpoch != hintsEpoch_ || placementEpoch != placementEpoch_) continue;
        lock.unlock();
        if (hint && frame) hints.prepare(controller, *frame);
        const auto sampled = nowNs();
        controller.scan(place, hint, sampled, frame ? frame->pid : 0);
        if (hint) hints.sampleAt = sampled + ScanInterval;
        if (place) placeAt = std::max(placeAt + 2 * Second, sampled + Second);
        if (controller.disabled) {
            placeAt = Idle;
            if (controller.lastPlace) controller.restorePlacement();
        }
        lock.lock();
        if (hint && !quit_ && hintsEpoch == hintsEpoch_) {
            bool limited = limited_ || !frame;
            lock.unlock();
            hints.update(controller, frame.value_or(Frame{}), sampled, limited);
            lock.lock();
        }
    }
    lock.unlock();
    if (controller.lastPlace) controller.restorePlacement();
}

void GuestWorker::placement(bool enabled) {
    std::lock_guard lock(mutex_);
    if (placement_ == enabled) return;
    placement_ = enabled;
    if (!enabled) cancelPlacement_.store(true);
    ++placementEpoch_;
    pthread_cond_signal(&wake_);
}

void GuestWorker::hints(int64_t display, bool limited) {
    std::lock_guard lock(mutex_);
    display_ = display;
    limited_ = limited;
    ++hintsEpoch_;
    pthread_cond_signal(&wake_);
}

void GuestWorker::power(bool limited) {
    std::lock_guard lock(mutex_);
    if (limited_ == limited) return;
    limited_ = limited;
    pthread_cond_signal(&wake_);
}

void GuestWorker::stop() {
    std::lock_guard lock(mutex_);
    quit_ = true;
    cancelPlacement_.store(true);
    pthread_cond_signal(&wake_);
}
} // namespace guest
