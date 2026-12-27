#pragma once

#include "thread_controller.h"
#include "thread_worker.h"
#include <algorithm>
#include <cmath>

namespace guest {
// Independent frame intervals prevent pre-trial frames from entering the result.
struct HintPolicy {
    Frame last{};
    int64_t lastAt{}, heldSince{}, started{};
    unsigned idle{};
    double previous{}, baseline{}, low{}, high{};
    Identity probing{};
    Selection regular{};
    uint64_t startFrames{};

    bool changed(const Frame& f) const {
        return last.window != f.window || last.pid != f.pid || last.limit != f.limit ||
               last.refresh != f.refresh || f.frames < last.frames;
    }

    struct Rate {
        double goal, fps;
        bool holding, sleeping;
    };

    Rate sample(Frame f, int64_t now) {
        const double refresh = f.refresh >= 24 && f.refresh <= 240 ? f.refresh : 60;
        const double goal = f.limit > 0 ? std::min<double>(f.limit, refresh) : refresh;
        const auto dt = now - lastAt;
        const bool valid = lastAt && dt >= 250'000'000 && dt <= 2'000'000'000;
        const double fps = valid ? (f.frames - last.frames) * 1e9 / dt : 0;
        idle = lastAt && f.frames == last.frames ? std::min(5u, idle + 1) : 0;
        last = f;
        lastAt = now;
        // A refresh divisor alone does not establish a game-imposed cap.
        if (fps < goal * 0.97 || fps < 10) heldSince = 0;
        else if (!heldSince) heldSince = now;
        return {goal, fps, heldSince != 0, heldSince && now - heldSince >= 10'000'000'000LL};
    }

    void cancel() {
        previous = 0;
        probing = {};
        regular = {};
    }

    template<class ReadGpu>
    Selection choose(Controller& controller, const Selection& active, Rate rate, ReadGpu readGpu) {
        auto choice = controller.select(rate.holding && !probing.id, probing.id ? regular : active,
                                        probing, lastAt);
        auto next = choice.regular;
        // Never displace a normal candidate to start or continue a trial.
        if (next != (probing.id ? regular : active) || next.back().id || rate.fps < 10) {
            cancel();
            return next;
        }
        auto* candidate = choice.trial;
        if (!candidate || (!probing.id && rate.holding)) {
            cancel();
            return next;
        }
        if (!probing.id) {
            const double mean = (previous + rate.fps) * 0.5;
            const bool stable = previous > 0 && std::abs(previous - rate.fps) <= mean * 0.05;
            previous = rate.fps;
            if (!stable) return next;
            baseline = mean;
        }
        const int gpu = readGpu();
        if (gpu < 0 || gpu >= 80) {
            cancel();
            return next;
        }
        if (!probing.id) {
            regular = next;
            probing = candidate->sample;
            started = lastAt;
            startFrames = last.frames;
            low = high = 0;
        } else {
            low = low ? std::min(low, rate.fps) : rate.fps;
            high = std::max(high, rate.fps);
            const auto elapsed = lastAt - started;
            if (elapsed >= 3'000'000'000LL) {
                const double after = (last.frames - startFrames) * 1e9 / elapsed;
                cancel();
                if (high - low > after * 0.10 || after < baseline * 1.04) {
                    candidate->retryTrialAt = lastAt + 30'000'000'000LL;
                    return next;
                }
                // A successful candidate becomes an ordinary retained thread.
            }
        }
        auto slot = std::find(next.begin(), next.end(), Identity{});
        *slot = candidate->sample;
        std::sort(next.begin(), slot + 1, [](Identity a, Identity b) { return a.id < b.id; });
        return next;
    }
};
}
