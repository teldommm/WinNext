// Guest ADPF selection ported from WinLite GameThreadHints, adapted from
// Bannerlator (GPL-3.0) and DroidDeck by kmnkv1, Tapuuk and xlulx.
#include "thread_controller.h"
#include <algorithm>
#include <cstring>
#include <strings.h>

namespace guest {
void Controller::resetHints() {
    for (auto& p : processes)
        for (auto& entry : p.tasks) entry.second.retryTrialAt = 0;
    lastHint = 0;
    ++hintEpoch; // Invalidate both previous process and task samples.
}

// GamePerformanceBooster selection policy from Winlator-Ludashi (35f6b2d).
static bool graphicsThread(const char* name) {
    for (auto prefix : {"dxvk-submit", "dxvk-cs", "dxvk-queue", "vkd3d_queue", "vkd3d_swapchain"})
        if (!strncasecmp(name, prefix, std::strlen(prefix))) return true;
    return false;
}

HintChoice Controller::select(bool holdingPace, const Selection& active, Identity probing, int64_t now) {
    struct Candidate {
        Identity identity;
        double busy{};
        TieOrder order;
        bool before(const Candidate& other) const {
            if (busy != other.busy) return busy > other.busy;
            return order.before(other.order);
        }
    };
    std::array<Candidate, MaxHints> best{};
    HintChoice choice;
    Candidate extra{};
    uint64_t processIndex = 0;
    for (auto& p : processes) {
        ++processIndex;
        if (!p.top) continue;
        for (auto& [tid, t] : p.tasks) {
            if (t.hintEpoch != hintEpoch) continue;
            const Identity& identity = t.sample;
            bool keep = std::find(active.begin(), active.end(), identity) != active.end();
            if (holdingPace && !keep) continue;
            const double score = t.busy + (t.busy >= 0.28 && graphicsThread(t.sample.name) ? 0.12 : 0.0);
            Candidate item{identity, score + (keep ? 0.10 : 0.0), {processIndex, t.sequence}};
            if (score < (keep ? 0.18 : 0.55)) {
                if (!holdingPace && t.busy >= 0.35 && now >= t.retryTrialAt &&
                    (!probing.id || identity == probing) && (!choice.trial || item.before(extra))) {
                    extra = item;
                    choice.trial = &t;
                }
                continue;
            }
            for (auto& slot : best) {
                if (!slot.identity.id || item.before(slot))
                    std::swap(item, slot);
                if (!item.identity.id) break;
            }
        }
    }
    // A ranking swap does not require reopening the session. A new task
    // with an old numerical TID does, even when both TIDs are unchanged.
    auto& selected = choice.regular;
    size_t count = 0;
    for (const auto& candidate : best)
        if (candidate.identity.id) selected[count++] = candidate.identity;
    std::sort(selected.begin(), selected.begin() + count,
              [](Identity a, Identity b) { return a.id < b.id; });
    return choice;
}
} // namespace guest
