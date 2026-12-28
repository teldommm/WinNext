#include "renderer/hint/perf_hint.h"
#include "renderer/pacer/pacer_state.h"
#include <cassert>
#include <cstdio>
#include <sched.h>
#include <thread>
#include <vector>

using namespace std::chrono_literals;
using Clock = std::chrono::steady_clock;
extern "C" {
extern int created, closed, updated, reported, reject;
extern int64_t target, actual;
}

struct VulkanRendererContext {
    int64_t perfTargetNs{};
    void setPerfFrameRates(int, float);
};
#include "target.inc"
struct NativeScreen {
    std::mutex state;
    bool optionsDirty{};
    int pacerDxvkLimit{};
    std::atomic<int> producerLimit{}, hintsDxvkLimit{};
    std::atomic<vulkan_pacer::State*> pacerState{};
    void UpdateFpsLimit(int);
    void SetHintsDxvkLimit(int);
    int GetProducerFpsLimit() const;
#include "hints.inc"
};
#include "limit.inc"
#include "dxvk.inc"
#include "producer.inc"

int64_t cpuNs() {
    timespec ts{};
    assert(clock_gettime(CLOCK_THREAD_CPUTIME_ID, &ts) == 0);
    return ts.tv_sec * 1000000000LL + ts.tv_nsec;
}
void busy(int64_t ns) {
    const auto stop = cpuNs() + ns;
    while (cpuNs() < stop) {}
}
void probe(renderer::PerfHint& hint) {
    cpu_set_t allowed;
    if (sched_getaffinity(0, sizeof(allowed), &allowed)) { puts("SKIP affinity"); return; }
    cpu_set_t one; CPU_ZERO(&one);
    for (int i=0; i<CPU_SETSIZE; ++i) if (CPU_ISSET(i,&allowed)) { CPU_SET(i,&one); break; }
    if (sched_setaffinity(0, sizeof(one), &one)) { puts("SKIP affinity"); return; }
    std::atomic<int> ready{};
    std::atomic<bool> stop{};
    std::vector<std::thread> contenders;
    for (int i=0; i<3; ++i) contenders.emplace_back([&]{
        ++ready;
        while (!stop.load(std::memory_order_relaxed)) {}
    });
    while (ready != 3) std::this_thread::yield();
    for (int n=0; n<3; ++n) {
        auto start = hint.beginWork();
        const auto before = Clock::now();
        busy(8000000);
        const auto elapsed = std::chrono::duration_cast<std::chrono::nanoseconds>(Clock::now()-before).count();
        hint.reportWork(start, 16666666);
        assert(actual >= elapsed);
        printf("CPU contention %d: elapsed %.3f ms, ADPF %.3f ms, target %.3f ms%s\n",
            n+1, elapsed/1e6, actual/1e6, target/1e6,
            elapsed>target && actual<target ? " [miss hidden]" : "");
    }
    stop = true;
    for (auto& t: contenders) t.join();
    assert(sched_setaffinity(0, sizeof(allowed), &allowed) == 0);
}

// Bracket each interval by monotonic timestamps. The bounds tolerate
// preemption of the test itself without depending on sleep accuracy.
void testSegments(renderer::PerfHint& hint) {
    auto now = [] {
        return std::chrono::duration_cast<std::chrono::nanoseconds>(
            Clock::now().time_since_epoch()).count();
    };
    const int count = reported;
    int64_t lower = 0, upper = 0;
    auto outside = now();
    auto work = hint.beginWork();
    for (int i = 0; i < 4; ++i) {
        if (i) {
            outside = now();
            work.resume();
        }
        const auto inside = now();
        std::this_thread::sleep_for(2ms);
        lower += now() - inside;
        work.pause();
        upper += now() - outside;
        std::this_thread::sleep_for(12ms);
    }
    hint.reportWork(work, 16666666);
    assert(reported == count + 1 && actual >= lower && actual <= upper);
    work.resume();
    hint.reportWork(work, 16666666);
    assert(reported == count + 1);
    printf("PASS four segments, one report %.3f ms, four 12 ms waits excluded\n", actual/1e6);
}

int main(int argc, char**) {
    renderer::PerfHint hint;
    auto frame = [&](int64_t ns) {
        auto work = hint.beginWork();
        busy(100000);
        hint.reportWork(work,ns);
    };
    auto disabled = hint.beginWork();
    hint.setEnabled(true);
    disabled.resume();
    hint.reportWork(disabled,16666666);
    assert(created==0);
    if (argc>1) {
        frame(16666666);
        assert(created==0);
        puts("PASS missing updateTarget symbol");
        return 0;
    }
    frame(0);
    assert(created==0);
    frame(16666666); frame(16666666);
    assert(created==1 && updated==0 && reported==2 && target==16666666);
    frame(8333333);
    assert(updated==1 && target==8333333 && reported==3);
    hint.close(); hint.close();
    assert(closed==1);
    frame(33333333);
    assert(created==2 && target==33333333);
    hint.setEnabled(false);
    frame(16666666);
    assert(closed==2 && created==closed);
    puts("PASS disabled, invalid samples, TID, target updates, close, reopen");
    for (int failure : {1,2,3}) {
        hint.setEnabled(true);
        if (failure==2) frame(33333333);
        reject=failure;
        frame(16666666);
        assert(created==closed);
        reject=0;
        frame(16666666);
        assert(created==closed);
        if (failure==3) {
            std::this_thread::sleep_for(5100ms);
            frame(16666666);
            assert(created==closed+1);
        }
        hint.setEnabled(false);
    }
    puts("PASS failed create/update/report, backoff and retry");
    hint.setEnabled(true);
    VulkanRendererContext ctx;
    ctx.setPerfFrameRates(0,120); assert(ctx.perfTargetNs==8333333);
    ctx.setPerfFrameRates(30,120); assert(ctx.perfTargetNs==33333333);
    ctx.setPerfFrameRates(120,60); assert(ctx.perfTargetNs==16666666);
    for (bool on : {false,true}) {
        NativeScreen screen;
        vulkan_pacer::State pacer{};
        if (on) {
            screen.pacerState = &pacer;
            screen.pacerDxvkLimit = 30;
        }
        screen.UpdateFpsLimit(60);
        screen.SetHintsDxvkLimit(30);
        assert(screen.optionsDirty);
        screen.optionsDirty = false;
        screen.SetHintsDxvkLimit(30);
        assert(!screen.optionsDirty);
        ctx.setPerfFrameRates(screen.HintsFpsLimit(),120);
        frame(ctx.perfTargetNs);
        assert(target==33333333 && screen.HintsFpsLimit()==30);
        assert(screen.GetProducerFpsLimit()==(on ? 30 : 60));
        assert(pacer.Limit()==(on ? 30 : 0));
        printf("PASS 120 Hz, app 60, DXVK 30, Pacer %s: renderer %.3f ms\n",
            on?"on":"off", target/1e6);
        screen.UpdateFpsLimit(24);
        assert(screen.HintsFpsLimit()==24);
        screen.UpdateFpsLimit(0);
        assert(screen.HintsFpsLimit()==30);
        if (!on) {
            assert(screen.GetProducerFpsLimit()==0);
            screen.SetHintsDxvkLimit(0);
            assert(screen.optionsDirty && screen.HintsFpsLimit()==0);
            ctx.setPerfFrameRates(screen.HintsFpsLimit(),120);
            frame(ctx.perfTargetNs);
            assert(target==8333333);
        }
    }
    testSegments(hint);
    probe(hint);
    hint.close();
    assert(created==closed);
    puts("PASS Vulkan Perf checks");
}
