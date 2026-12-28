#include "cpu/thread_controller.h"
#include <cerrno>
#include <cstdio>
#include <map>

using namespace guest;
using Mask = uint64_t;
struct Cpu {
    Mask mask, permitted = 255;
};
static std::map<int, Cpu> cpus;
static int errors;
static int reject, denied;
static Mask restrictOnWrite;
static int writeMask(int id, Mask mask) {
    auto& cpu = cpus.at(id);
    if (reject) return -reject;
    if (id == 10 && restrictOnWrite) {
        // Simulate a cpuset transition between sampling and sched_setaffinity.
        cpu.permitted = restrictOnWrite;
        cpu.mask &= cpu.permitted;
        restrictOnWrite = 0;
    }
    if (!(mask & cpu.permitted)) {
        ++denied;
        return -EINVAL;
    }
    cpu.mask = mask & cpu.permitted;
    return 0;
}
static void check(const char* label, bool pass) {
    std::printf("%s %s\n", pass ? "PASS" : "FAIL", label);
    errors += !pass;
}

// Drive the production policy without relying on the host's CPU topology.
struct Case {
    Controller ctl{8};
    Case() {
        cpus.clear();
        reject = 0;
        restrictOnWrite = 0;
        ctl.topology = {0x80, 0x70, 0x0f, {}};
        ctl.hz = 100;
        ctl.set = writeMask;
        ctl.get = [](int id) { return cpus.at(id).mask; };
    }
    void add(int pid, Mask base, int count = 2) {
        auto& p = ctl.processes.emplace_back();
        p.sampled = true;
        for (int id = pid; id < pid + count; ++id) {
            cpus[id] = {base};
            p.tasks[id].sample.id = id;
        }
    }
    void step(int busy = 1, int first = 0) {
        for (auto& p : ctl.processes) {
            for (auto& [id, t] : p.tasks) {
                t.place.current = ctl.get(id);
                if (id % 10 >= first && id % 10 < first + busy) t.sample.ticks += 150;
            }
        }
        ++ctl.placeEpoch;
        ctl.placeThreads(2);
    }
    void warm() { step(); step(); step(); }
};
int main() {
    {
        Case c; c.add(10,255); c.add(20,127); c.warm();
        check("separate prime and performance pools",cpus[10].mask==128 && cpus[20].mask==112);
    }
    {
        Case c; c.add(10,255); c.add(20,255); c.warm();
        check("shared prime needs expansion",cpus[10].mask==240 && cpus[20].mask==240);
    }
    {
        Case c; c.ctl.topology={192,48,15,{}}; c.add(10,127); c.add(20,191); c.warm();
        check("disjoint prime CPUs with common performance CPUs",cpus[10].mask==64 && cpus[20].mask==128);
    }
    {
        Case c; c.add(10,255,1); c.warm();
        for(int i=0;i<30;++i) c.step();
        check("single pin stable",cpus[10].mask==128);
    }
    {
        Case c; c.add(10,255); c.step(); c.step();
        restrictOnWrite=63;
        for(int i=0;i<30;++i) c.step();
        check("concurrent change is protected",cpus[10].mask==63);
        cpus[10]={255}; c.step();
        check("recovers after external base restoration",cpus[10].mask==128);
    }
    {
        Case c; c.add(10,255,3); c.add(20,255,3);
        for (int i = 0; i < 3; ++i) c.step(2);
        check("two hot threads per process share four fast CPUs",
              cpus[10].mask == 240 && cpus[11].mask == 240 && cpus[12].mask == 15 &&
              cpus[20].mask == 240 && cpus[21].mask == 240 && cpus[22].mask == 15);
    }
    {
        Case c; c.add(10,255,3); c.step(); c.step(1,1); c.step(1,1);
        cpus[10].permitted = 127;
        c.step(0); c.step(); c.step();
        check("separate fallback on first rejection", cpus[10].mask == 0x70 && cpus[11].mask == 0x8f);
        cpus[10].permitted = 255;
        c.step(2); c.step(2);
        check("new target bypasses retry delay", cpus[10].mask == 0xf0 &&
              cpus[11].mask == 0xf0 && cpus[12].mask == 0x0f);
    }
    // The longer idle interval also exercises a clipped restore to the guest base.
    for (int idle : {1, 2}) {
        Case c; c.add(10,255); c.step(); c.step(1,1); c.step(1,1);
        check("initially cold thread excludes prime",cpus[10].mask==127);
        // Keep the existing pin legal while blocking promotion to prime.
        cpus[10].permitted=127;
        c.step(0);
        if (idle == 2) c.step(0);
        for(int i=0;i<30;++i) c.step();
        check("temporary restriction does not disable placement",!c.ctl.disabled);
        check("performance fallback when prime is blocked",cpus[10].mask==112);
        denied = 0;
        bool separate = true;
        for (int i = 0; i < 10; ++i) {
            c.step();
            separate &= cpus[10].mask == 0x70 && !(cpus[10].mask & cpus[11].mask);
        }
        check("background excludes fallback CPUs", separate);
        std::printf("Rejected attempts over 10 scans: %d\n", denied);
        check("bounded retry rate", denied >= 3 && denied <= 4);
        cpus[10].permitted = 255;
        for (int i = 0; i < 3; ++i) c.step();
        check("prime and background recover within three scans",
              cpus[10].mask == 0x80 && cpus[11].mask == 0x7f);
    }
    {
        Case c; c.add(10,255); c.step(); c.step();
        reject=EPERM;
        for(int i=0;i<30;++i) c.step();
        check("permanent permission errors still disable placement",c.ctl.disabled);
    }
    return errors ? 1 : 0;
}
