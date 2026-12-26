#pragma once
#include <array>
#include <algorithm>
#include <chrono>
#include <cstdint>
#include <cstdio>

namespace renderer {

// Render-thread only. Times describe successful vkQueuePresentKHR returns.
// Preserve the preceding timestamp across reports but never across swapchains.
class NativePresentHistory {
    struct Sample { uint32_t us; bool generated; };
    std::array<Sample,256> samples{};
    size_t count{};
    // Independent of the raw interval log, which may flush several times per report.
    std::array<uint32_t,1024> intervals{};
    size_t usedIntervals{};
    uint32_t peak{};
    using Clock=std::chrono::steady_clock;
    Clock::time_point previous{};
    bool initialized=false;
public:
    template<class Emit> void flush(Emit emit) {
        if (!count) return;
        // A decimal uint32, a kind and a separator fit in 12 bytes per sample.
        char line[12*256+1];
        size_t used=0;
        for (size_t i=0;i<count;i++) {
            int n=std::snprintf(line+used,sizeof(line)-used,"%c%u,",
                    samples[i].generated?'G':'R',unsigned(samples[i].us));
            if (n<=0 || size_t(n)>=sizeof(line)-used) break;
            used+=size_t(n);
        }
        if (used) { line[used-1]=0; emit(line); }
        count=0;
    }
    template<class Emit> void record(Clock::time_point now,bool generated,Emit emit) {
        if (initialized && now>=previous) {
            auto us=std::chrono::duration_cast<std::chrono::microseconds>(now-previous).count();
            const auto gap = uint32_t(std::min<int64_t>(us, UINT32_MAX));
            samples[count++]={gap,generated};
            intervals[usedIntervals++ % intervals.size()] = gap;
            peak = std::max(peak, gap);
        }
        initialized=true;
        previous=now;
        if (count==samples.size()) flush(emit);
    }
    struct Summary { uint32_t p95, maximum; };
    Summary takeSummary() {
        const size_t n = std::min(usedIntervals, intervals.size());
        if (!n) return {};
        auto rank = intervals.begin() + (95*n + 99)/100 - 1;
        std::nth_element(intervals.begin(), rank, intervals.begin()+n);
        Summary result{*rank, peak};
        usedIntervals = peak = 0;
        return result;
    }
    void reset() { initialized=false; count=usedIntervals=peak=0; }
};

} // namespace renderer
