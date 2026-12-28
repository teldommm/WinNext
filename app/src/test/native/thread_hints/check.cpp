// Standalone host audit. Include the internal implementation to exercise GuestHints
// directly, with deterministic samples and a recording ADPF table. No Android device.
#include "cpu/thread_worker.cpp"
#include "renderer/pacer/pacer_state.h"
#include <iostream>
#include <vector>

struct APerformanceHintManager {};
struct APerformanceHintSession {};
struct AThermalManager {};

#include <filesystem>
#include <fstream>
#include <thread>
#include "process/process_runtime.h"

struct Limits {
    std::atomic<int> producerLimit{}, hintsDxvkLimit{};
#include "limit.inc"
};

// Redirect the scanner to a synthetic guest. Never enumerate real processes.
extern "C" DIR* __real_opendir(const char*);
extern "C" DIR* __wrap_opendir(const char* name) {
    return __real_opendir(std::strcmp(name, "/proc")==0 ? "./proc" : name);
}
static std::atomic_int scans{};
static size_t reportsAtSecond, reportsAtThird;
static std::weak_ptr<guest::FrameEvents> feed;

using namespace guest;
static int passed, failed;
void check(bool ok, const char* message) {
    std::cout << (ok ? "PASS " : "FAIL ") << message << '\n';
    if (ok) ++passed; else ++failed;
}
static APerformanceHintManager manager;
static APerformanceHintSession session;
static AThermalManager thermal;
static float heat;
static std::vector<int64_t> reports;
std::optional<Frame> guest::readFrame(int64_t, const std::shared_ptr<FrameEvents>& events) {
    if (!scans.load()) feed=events;
    int index=scans.load()+1;
    auto ticks=index * sysconf(_SC_CLK_TCK) * 8 / 10;
    std::string stat="830001 (game.exe) R 1";
    for (int i=5;i<=22;++i) stat+=" "+std::to_string(i==14?ticks:i==22?7:0);
    std::ofstream("proc/830001/stat") << stat << "\n";
    std::ofstream("proc/830001/task/830001/stat") << stat << "\n";
    if(index==2) reportsAtSecond=reports.size();
    if(index==3) reportsAtThird=reports.size();
    scans.store(index);
    return Frame{index==1 ? 100u : 127u,1,60.f,0,830001};
}
static int created, closed;
static int64_t targetNs;
static bool reject;
static platform::AdpfApi mockApi() {
    platform::AdpfApi api;
    api.manager = [] { return &manager; };
    api.preferredRate = [](auto*) -> int64_t { return 16'666'666; };
    api.create = [](auto*, const int32_t*, size_t, int64_t target) {
        ++created;
        targetNs = target;
        return &session;
    };
    api.close = [](auto*) { ++closed; };
    api.report = [](auto*, int64_t work) { reports.push_back(work); return reject ? -1 : 0; };
    api.acquireThermal = [] { return &thermal; };
    api.releaseThermal = [](auto*) {};
    api.headroom = [](auto*, int) { return heat; };
    return api;
}
struct Fixture {
    platform::AdpfApi api = mockApi();
    GuestHints hints{api};
    Controller c{8};
    Frame frame{100, 1, 60.f, 0, 1001};
    int64_t now{};
    Fixture() {
        reports.clear();
        created = closed = 0;
        heat = 0;
        reject = false;
        c.hintEpoch = 1;
        c.processes.emplace_back().top = true;
        add(1001, 0.8);
    }
    Task& add(int tid, double busy, const char* name = "game.exe") {
        auto& t = c.processes.front().tasks[tid];
        t.sample.id = tid;
        t.sample.start = 7;
        t.hintEpoch = c.hintEpoch;
        t.busy = busy;
        std::snprintf(t.sample.name, sizeof(t.sample.name), "%s", name);
        return t;
    }
    void tick(int delta, bool limited=false) {
        frame.frames += delta;
        now += 900'000'000;
        hints.prepare(c, frame);
        hints.update(c, frame, now, limited);
    }
    bool open() const { return hints.listening(); }
    void warm() {
        c.processes.front().tasks.at(1001).busy = 0;
        tick(0);
        c.processes.front().tasks.at(1001).busy = 0.8;
        tick(27);
    }
};
using namespace std::chrono_literals;
FrameCycle measuredCycle() {
    const auto start=FrameClock::now();
    std::this_thread::sleep_for(2ms);
    return {1,60.f,0,start,FrameClock::now()};
}

int main() {
    {
        Fixture f;
        f.warm();
        check(f.open() && created==1, "hot thread opens a session at 30 of 60 FPS");
        const auto cycle=measuredCycle();
        f.hints.report(cycle);
        const auto measured=std::chrono::duration_cast<std::chrono::nanoseconds>(cycle.end-cycle.begin);
        check(reports.size()==1 && reports[0]==measured.count(), "report exact measured source cycle");
        f.hints.report(cycle);
        check(reports.size()==1, "reject a duplicate cycle");
        f.tick(0);
        f.hints.report(measuredCycle());
        check(!f.open() && reports.size()==1, "first empty sample closes session without extra reports");
        for (int i=0; i<4; ++i) f.tick(0);
        check(!f.open() && closed==1 && created==1, "no restart with a busy thread but zero frames");
        f.tick(27);
        check(f.open() && created==2, "resume on new frames");
        f.hints.report(cycle);
        check(reports.size()==1, "ignore work from the previous session");
    }
    {
        Fixture f;
        f.frame.limit=30;
        f.warm();
        check(!f.open(), "no new session when the 30 FPS cap is met");
        f.tick(18);
        check(f.open(), "a drop below the cap can open a session");
        check(targetNs==33'333'333, "30 FPS uses a full 33.33 ms frame budget");
        f.tick(18, true);
        check(!f.open(), "power restriction closes the session");
    }
    {
        Fixture f;
        f.frame.refresh=120;
        f.warm();
        check(targetNs==8'333'333, "120 Hz uncapped budget");
        f.tick(109);
        for (int i=0;i<12;++i) f.tick(108);
        check(!f.open(), "sustained target pace puts session to sleep");
        f.tick(45);
        check(f.open(), "session wakes when pace drops");
        f.frame.window=0;
        f.tick(0);
        check(!f.open(), "unmapped source stops reporting");
    }
    {
        Fixture f;
        f.warm();
        const auto old=measuredCycle();
        f.add(1002,0.9);
        f.tick(27);
        f.hints.report(old);
        f.hints.report(measuredCycle());
        check(created==2 && closed==1 && reports.size()==1,
              "recreated session ignores work from a previous thread group");
    }
    {
        Fixture f;
        heat=0.96f;
        f.warm();
        check(!f.open(), "thermal cutoff prevents creation");
    }
    {
        Fixture f;
        f.warm();
        reject=true;
        f.hints.report(measuredCycle());
        check(!f.open() && f.hints.sampleAt > nowNs(), "report failure closes and backs off");
    }
    {
        Fixture f;
        f.warm();
        ++f.frame.window;
        f.tick(27);
        check(!f.open() && f.c.lastHint==0, "window change invalidates previous samples");
    }
    {
        Fixture f;
        f.warm();
        auto cycle=measuredCycle();
        cycle.window=2;
        f.hints.report(cycle);
        check(!f.open() && reports.empty(), "reject a foreign window before next scan");
    }
    {
        Fixture f;
        f.warm();
        auto cycle=measuredCycle();
        cycle.limit=30;
        f.hints.report(cycle);
        check(!f.open() && reports.empty(), "stop on a cap change before next scan");
    }
    {
        Fixture f;
        f.warm();
        auto cycle=measuredCycle();
        f.hints.report({1,60.f,0,cycle.begin,cycle.begin});
        f.hints.report({1,60.f,0,cycle.end,cycle.begin});
        std::this_thread::sleep_for(270ms);
        f.hints.report(cycle);
        f.hints.report({1,60.f,0,cycle.end,FrameClock::now()});
        check(reports.empty(), "reject zero, reversed, stale and pause-spanning intervals");
        f.hints.report(measuredCycle());
        check(reports.size()==1, "fresh cycle after a gap");
    }
    {
        Fixture f;
        f.add(1002,0.44,"dxvk-submit");
        f.add(1003,0.40);
        f.add(1004,0.10);
        auto pick=f.c.select(false,{}, {},1);
        check(pick.regular[0].id==1001 && pick.regular[1].id==1002 &&
              !pick.regular[2].id && pick.trial && pick.trial->sample.id==1003,
              "DXVK bonus, regular threshold and trial candidate");
        auto& t=f.c.processes.front().tasks.at(1001);
        t.busy=0.2;
        check(f.c.select(true,pick.regular,{},1).regular[0].id==1001, "retention hysteresis");
        ++t.sample.start;
        check(f.c.select(true,pick.regular,{},1).regular[0].id==1002, "recycled TID loses retention");
        f.add(1005,0.9); f.add(1006,0.8); f.add(1007,0.7);
        auto full=f.c.select(false,{}, {},1).regular;
        check(full[0].id==1005 && full[1].id==1006 && full[2].id==1007, "top three only");
    }
    for (const int after : {30, 33}) {
        Fixture f;
        auto& t=f.add(1002,0.40);
        HintPolicy policy;
        Selection active{};
        for(int i=1;i<=6;++i) {
            f.frame.frames+=i<=3 ? 30 : after;
            auto rate=policy.sample(f.frame,i*Second);
            active=policy.choose(f.c,active,rate,[]{return 20;});
            if(i==3) check(policy.probing.id==1002, "trial starts after stable baseline");
        }
        check(!policy.probing.id && (after==30 ? t.retryTrialAt>policy.lastAt && !active[1].id :
              active[1].id==1002), after==30 ? "failed trial gets cooldown" : "successful trial retained");
    }
    {
        Limits l;
        check(l.HintsFpsLimit()==0, "no active cap");
        l.producerLimit=30;
        check(l.HintsFpsLimit()==30, "standalone WinNext cap");
        l.hintsDxvkLimit=60;
        check(l.HintsFpsLimit()==30, "respect lower WinNext cap");
        l.producerLimit=0;
        l.hintsDxvkLimit=30;
        check(l.HintsFpsLimit()==30, "standalone DXVK cap");
        l.producerLimit=60;
        std::cout << "WinNext 60 + DXVK 30, Vulkan Pacer off: hints limit=" << l.HintsFpsLimit() << "\n";
        check(l.HintsFpsLimit()==30, "respect lower DXVK cap with Vulkan Pacer off");
        l.producerLimit=vulkan_pacer::EffectiveLimit(60,30);
        check(l.HintsFpsLimit()==30, "respect lower DXVK cap with Vulkan Pacer on");
    }
    {
        std::filesystem::create_directories("proc/830001/task/830001");
        std::ofstream("proc/830001/status") << "Name:\tgame\nUid:\t" << getuid() << "\n";
        std::ofstream("proc/830001/environ") << "GUEST_SESSION_TOKEN=audit" << '\0';
        processRuntime().begin("audit");
        reports.clear();
        created=closed=0;
        heat=0;
        reject=false;
        int64_t expected{};
        {
            GuestWorker worker(8,mockApi());
            worker.hints(1,false);
            for (int i=0;i<500 && scans.load()<2;++i) std::this_thread::sleep_for(5ms);
            auto events=scans.load()>=2 ? feed.lock() : nullptr;
            if (events) {
                for (int i=0;i<100;++i) {
                    {
                        std::lock_guard lock(events->mutex);
                        if (events->listening==1) break;
                    }
                    std::this_thread::sleep_for(2ms);
                }
                const auto other=measuredCycle();
                events->publish(2,other);
                std::this_thread::sleep_for(10ms);
                const auto cycle=measuredCycle();
                expected=std::chrono::duration_cast<std::chrono::nanoseconds>(cycle.end-cycle.begin).count();
                events->publish(1,cycle);
                std::this_thread::sleep_for(10ms);
                events->publish(1,cycle);
            }
            for (int i=0;i<600 && scans.load()<4;++i) std::this_thread::sleep_for(10ms);
            worker.stop();
        }
        check(scans.load()>=4 && created==1 && created==closed, "worker opens and releases one session");
        check(reportsAtThird-reportsAtSecond==1 && reports.size()==1 && reports.front()==expected,
              "only the single fresh cycle from the subscribed display is submitted");
        check(reports.size()==reportsAtThird, "worker stops reporting after empty sample");
        check(feed.expired(), "X11 reference does not keep the worker alive");
    }
    std::cout << passed << " passed, " << failed << " failed\n";
    return failed ? 1 : 0;
}
