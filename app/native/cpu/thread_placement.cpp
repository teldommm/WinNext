#include "thread_controller.h"
#include <algorithm>
#include <cerrno>
#include <utility>

namespace guest {
void Process::remember(uint64_t mask) {
    for (auto& previous : history) {
        auto old = std::exchange(previous, mask);
        if (old == mask || !old) break;
        mask = old;
    }
}

void Placement::clearOwner() {
    requested = effective = 0;
    foreign = inherited = false;
    foreignCount = 0;
    scale = 1;
}

// A Wine process-wide reset must have a strict majority. Find its only possible
// candidate without allocating a map, then verify both support and ownership.
void Controller::classify(Process& p) const {
    if (!p.base) {
        for (auto& [tid, t] : p.tasks) p.base |= t.place.current;
        // A narrower mask observed before our first write belongs to the guest.
        for (auto& [tid, t] : p.tasks)
            if (t.place.current && t.place.current != p.base) t.place.foreign = true;
        return;
    }
    const auto ours = [&](uint64_t mask) {
        for (auto entry : p.history) if (entry == mask) return true;
        return false;
    };
    uint64_t base = p.base, candidate = 0;
    unsigned votes = 0, known = 0, count = 0;
    for (auto& [tid, t] : p.tasks) {
        auto mask = t.place.current;
        if (!mask) continue;
        ++known;
        if (!votes) candidate = mask;
        if (candidate == mask) ++votes;
        else --votes;
    }
    // A burst of children can inherit our mask. Require evidence of a
    // change on an existing, managed thread before replacing the baseline.
    bool changed = false;
    for (auto& [tid, t] : p.tasks) {
        const auto& m = t.place;
        if (!candidate || m.current != candidate) continue;
        ++count;
        if (m.valid && !m.foreign && !m.inherited &&
            candidate != (m.requested ? m.effective : base)) changed = true;
    }
    if (count * 2 > known && changed) {
        if (candidate != base) p.history = {};
        p.base = base = candidate;
        for (auto& [tid, t] : p.tasks) {
            auto& m = t.place;
            if (m.current == candidate) m.clearOwner();
        }
    }
    for (auto& [tid, t] : p.tasks) {
        auto& m = t.place;
        const bool mayInherit = !m.valid || m.inherited;
        m.inherited = false;
        if (!m.current) continue;
        if (m.requested == base && m.current == base) m.clearOwner();
        if (m.foreign) {
            if (m.current == base) m.foreign = false;
            continue;
        }
        auto expected = m.requested ? m.effective : base;
        if (m.current == expected) m.foreignCount = 0;
        else if (mayInherit && !m.requested && ours(m.current)) {
            m.inherited = true;
            m.foreignCount = 0;
        } else if (++m.foreignCount >= 2) {
            m.clearOwner();
            m.foreign = true;
        }
    }
}

void Controller::apply(Process& p, Task& t, uint64_t want) {
    auto& m = t.place;
    if (get(t.sample.id) != m.current) return;
    if (cancelPlacement && cancelPlacement->load()) return;
    int err = set(t.sample.id, want);
    // A cpuset change can invalidate a sampled destination. Try the
    // remaining fast CPUs, then release our pin if no split is possible.
    if (err == -EINVAL && want != p.base) {
        const auto alternate = m.selected ? topology.fastMask(p.base & ~want, 1) : 0;
        want = alternate ? alternate : p.base;
        if (m.requested == want || (!m.requested && m.current == want)) return;
        if (get(t.sample.id) != m.current || (cancelPlacement && cancelPlacement->load())) return;
        err = set(t.sample.id, want);
    }
    if (err) {
        if (err != -EINVAL && err != -ESRCH && ++failures >= 24) disabled = true;
        return;
    }
    failures = 0;
    m.inherited = false;
    // Even a successful restore may have been clipped by the kernel.
    // Keep that readback as the expected mask until the restriction lifts.
    const auto actual = get(t.sample.id) & online;
    if (want == p.base && (!actual || actual == want)) {
        m.clearOwner();
    } else {
        m.requested = want;
        m.effective = actual ? actual : want;
        p.remember(m.effective);
    }
}

void Controller::placeThreads(double dt) {
    struct Candidate {
        Task* task{};
        TieOrder order;
        const Process* process{};
        uint64_t preferred{};
    };
    std::array<Candidate, MaxHot> hot{};
    uint64_t processIndex = 0;
    for (auto& p : processes) {
        ++processIndex;
        if (!p.sampled) continue;
        classify(p);
        for (auto& [tid, t] : p.tasks) {
            auto& m = t.place;
            m.selected = false;
            if (!m.valid) m.scale = 1;
            else if (dt >= 0.2) {
                auto delta = t.sample.ticks > m.ticks ? t.sample.ticks - m.ticks : 0;
                double inst = delta / hz / dt * m.scale;
                m.average = (m.average + inst) * 0.5;
                m.warm = inst >= 0.45 ? m.warm + 1 : 0;
                m.cold = inst < 0.25 ? m.cold + 1 : 0;
                if (m.warm >= 2) m.hot = true;
                if (m.cold >= 3) m.hot = false;
            }
            m.ticks = t.sample.ticks;
            m.valid = true;
        }
        for (auto& [tid, t] : p.tasks) {
            const auto& m = t.place;
            if (!m.hot || m.foreign || m.foreignCount || !m.current) continue;
            Candidate item{&t, {processIndex, t.sequence}, &p};
            for (auto& slot : hot) {
                if (!slot.task || item.task->place.average > slot.task->place.average ||
                    (item.task->place.average == slot.task->place.average && item.order.before(slot.order)))
                    std::swap(slot, item);
                if (!item.task) break;
            }
        }
    }
    for (auto& slot : hot) {
        if (!slot.task) break;
        slot.task->place.selected = true;
        // Only competing first choices justify expanding the fast pool.
        const auto local = std::count_if(hot.begin(), hot.end(), [&](const Candidate& other) {
            return other.process == slot.process;
        });
        const auto base = slot.process->base;
        slot.preferred = topology.fastMask(base, local);
        if (!slot.preferred) slot.preferred = base;
    }
    for (auto& p : processes) {
        if (!p.sampled || !p.base) continue;
        const auto allowed = p.base;
        uint64_t preferred = 0;
        for (const auto& slot : hot)
            if (slot.process == &p) preferred = slot.preferred;
        int demand = 0;
        for (const auto& slot : hot)
            if (slot.preferred & preferred) ++demand;
        const auto fast = topology.fastMask(allowed, demand);
        auto others = p.base & ~fast;
        double factor = fast ? topology.exitScale(fast, allowed & ~fast) : 1;
        for (auto& [tid, t] : p.tasks) {
            if (disabled) return;
            auto& m = t.place;
            if (!m.current || m.foreign || m.foreignCount) continue;
            auto want = !fast ? p.base : m.selected ? fast : others;
            if (m.requested ? m.requested != want : want != p.base || m.inherited)
                apply(p, t, want);
            m.scale = m.requested && m.requested == fast && fast != others ? factor : 1;
        }
    }
}
} // namespace guest
