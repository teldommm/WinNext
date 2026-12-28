#include "cpu/thread_controller.h"
#include "process/process_runtime.h"
#include <algorithm>
#include <atomic>
#include <cerrno>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <map>
#include <stdexcept>
#include <thread>
#include <unistd.h>
#include <sys/syscall.h>

using namespace guest;
namespace fs = std::filesystem;
using Mask = uint64_t;
std::map<int,Mask> masks;
int writes, passed, failed;
bool useKernel = false;
std::map<int,pid_t> threads;
Mask readMask(int tid) {
    return useKernel ? getAffinity(threads.at(tid)) : masks.at(tid);
}
int writeMask(int tid, Mask m) {
    ++writes;
    if (useKernel) return setAffinity(threads.at(tid),m);
    masks[tid]=m;
    return 0;
}
std::string hexMask(Mask v) {
    char buf[32];
    snprintf(buf,sizeof(buf),"0x%02llx", (unsigned long long)v);
    return buf;
}
void check(const char *name, bool ok, std::string info = {}) {
    std::cout << (ok ? "PASS " : "FAIL ") << name << "   " << info << std::endl;
    if(ok) ++passed; else ++failed;
}
void put(const fs::path& path, const std::string& value) {
    fs::create_directories(path.parent_path());
    std::ofstream out(path);
    out << value;
    if(!out) throw std::runtime_error(path.string());
}
constexpr int a=830001,b=830002, c=830003, d=830004, e=830005, z=830010;
fs::path root;
struct Fixture {
    Controller ctl{8};
    std::map<int,int> owner;
    std::map<int,Mask> ticks, birth;
    std::string proc = (root/"proc").string();
    int64_t now{};
    Fixture() {
        fs::remove_all(root/"proc");
        processRuntime().begin("fixture");
        masks.clear(); writes=0;
        ctl.root=proc.c_str();
        ctl.get=readMask; ctl.set=writeMask;
        ctl.hz=100;
        ctl.topology=CpuTopology::read(8,(root/"sys").c_str(),(root/"cpuinfo").c_str());
        // Keep the injected CPU topology, force a full scan on the first step.
        ctl.placeEpoch=3;
    }
    void add(int tid,Mask mask=255,int pid=a) {
        owner[tid]=pid;
        masks[tid]=mask;
        birth[tid]=10;
        auto dir=fs::path(proc)/std::to_string(pid);
        put(dir/"status","Name:\tgame\nUid:\t"+std::to_string(getuid())+"\n");
        put(dir/"environ",std::string("GUEST_SESSION_TOKEN=fixture")+'\0');
    }
    void step(std::initializer_list<int> busy={},bool hints=false) {
        for(auto id:busy) ticks[id]+=150; // 75% of one CPU over 2 s
        for(auto [id,pid]:owner) {
            auto dir=fs::path(proc)/std::to_string(pid);
            std::string stat=std::to_string(id)+" (game.exe) R 1";
            for(int i=5;i<=22;++i) stat+=" "+std::to_string(i==14?ticks[id]:i==22?birth[id]:0);
            put(dir/"task"/std::to_string(id)/"stat",stat+"\n");
            if(id==pid) put(dir/"stat",stat+"\n");
        }
        now+=2000000000;
        ctl.scan(true,hints,now);
        size_t n=0;
        for(auto& p:ctl.processes) {
            if(!p.sampled) throw std::runtime_error("sample missing");
            n+=p.tasks.size();
        }
        if(n!=owner.size()) throw std::runtime_error("fixture was not scanned");
    }
    void warm(std::initializer_list<int> busy={a},bool hints=false) {
        step({},hints); step(busy,hints); step(busy,hints);
    }
    std::string show() {
        std::string line = "base="+hexMask(ctl.processes.front().base)+" tasks=";
        for(auto [id,pid]:owner) line+=hexMask(readMask(id))+" ";
        return line;
    }
};
void cases() {
    for(int i=0;i<8;i++) put(root/"sys"/("cpu"+std::to_string(i))/"cpu_capacity",
        std::to_string(i<4?450:i<7?800:1024));
    {
        Fixture f; auto t=f.ctl.topology;
        check("4+3+1 topology",t.prime==128 && t.performance==112 && t.efficiency==15);
        bool ok=true;
        for(Mask mask=1;mask<256;++mask) for(int n=0;n<=8;++n) {
            Mask fast=t.fastMask(mask,n);
            ok &= !fast || (n>0 && !(fast & ~mask) && !(fast & 15) && fast!=mask && __builtin_popcountll(fast)>=n);
        }
        check("2295 fastMask safety combinations",ok);
        check("homogeneous and undersized masks",!t.fastMask(0x70,1) && !t.fastMask(0xff,5));
    }
    {
        for(int i=0;i<8;i++) put(root/"dual"/("cpu"+std::to_string(i))/"cpu_capacity",
            std::to_string(i<4?512:1024));
        auto t=CpuTopology::read(8,(root/"dual").c_str(),(root/"cpuinfo").c_str());
        check("4+4 topology",!t.prime && t.performance==240 && t.efficiency==15 && t.fastMask(255,1)==240);
        check("no usable topology",!CpuTopology::read(8,(root/"none").c_str(),(root/"cpuinfo").c_str()).performance);
        check("CPU count guard",Controller(3).disabled && Controller(63).disabled);
    }
    {
        Fixture f; f.add(a); f.add(b); f.add(c,1);
        f.step(); f.step({a});
        check("no early pinning",writes==0);
        f.step({a});
        check("one hot, one cold, one custom",masks[a]==128 && masks[b]==127 && masks[c]==1,f.show());
        masks[a]=masks[b]=255;
        f.step({a});
        check("preserve untouched custom thread when its peers reset",masks[c]==1,f.show());
    }
    {
        Fixture f; f.add(a); f.add(b); f.add(c); f.warm({a,b},true);
        check("two hot plus hints",masks[a]==240 && masks[b]==240 && masks[c]==15,f.show());
    }
    {
        Fixture f; f.add(a,0x3c); f.add(b,0x3c); f.warm();
        check("restricted 0x3c",masks[a]==0x30 && masks[b]==12,f.show());
    }
    {
        Fixture f; f.add(a); f.add(b); f.warm();
        f.add(c,masks[a]); f.add(d,masks[a]); f.add(e,masks[a]);
        f.step({a});
        check("inherited majority must not redefine base",f.ctl.processes.front().base==255,f.show());
        for(int i=0;i<4;i++) f.step({b});
        check("newly hot peer has a separate CPU from cold tasks",!(masks[b]&masks[a]),f.show());
    }
    {
        Fixture f; f.add(a); f.warm();
        auto first=masks[a]; f.step({a}); auto second=masks[a]; f.step({a});
        check("steady single-thread load has stable affinity",first==second && second==masks[a],
            hexMask(first)+" -> "+hexMask(second)+" -> "+hexMask(masks[a]));
    }
    {
        Fixture f; f.add(a); f.add(b); f.add(z,255,z); f.add(z+1,255,z);
        f.warm({a,z});
        check("two processes have at least two CPUs for two busy threads",__builtin_popcountll(masks[a]|masks[z])>=2,f.show());
    }
    {
        Fixture f; f.add(a); f.add(b); f.warm();
        f.step(); f.step(); f.step();
        check("restore after idle",masks[a]==255 && masks[b]==255,f.show());
        f.step({b});
        check("restore on next activity",masks[a]==255 && masks[b]==255,f.show());
    }
    {
        Fixture f; f.add(a); f.add(b); f.step(); f.step({b});
        f.birth[b]++; f.step({b});
        check("TID reuse resets warmup",writes==0);
    }
    {
        Fixture f; f.add(a); f.add(b); std::atomic_bool cancel{true};
        f.ctl.cancelPlacement=&cancel; f.warm();
        check("cancel prevents new writes",writes==0);
    }
    {
        Fixture f; f.add(a); f.add(b); f.add(c,1); f.warm();
        masks[b]=0x20;
        f.ctl.restorePlacement();
        check("stop preserves external and custom affinity",masks[a]==255 && masks[b]==0x20 && masks[c]==1,f.show());
        f.step({a});
        check("restart uses fresh warmup",masks[a]==255 && masks[b]==0x20);
    }
    {
        Fixture f; f.add(a); f.add(b); f.warm();
        const auto dir=fs::path(f.proc)/std::to_string(a)/"task"/std::to_string(b);
        std::ifstream in(dir/"stat"); std::string stat; std::getline(in,stat);
        put(dir/"stat",stat.substr(0,stat.rfind(' '))+" 9999\n");
        f.ctl.restorePlacement();
        check("stop rejects recycled TID",masks[a]==255 && masks[b]==127);
    }
    {
        Fixture f; f.add(a); f.add(b); f.warm();
        masks[a]=masks[b]=0x3c; f.step({a});
        check("real process reset changes base",f.ctl.processes.front().base==0x3c &&
              masks[a]==0x30 && masks[b]==12,f.show());
        f.ctl.restorePlacement();
        check("stop uses updated baseline",masks[a]==0x3c && masks[b]==0x3c);
    }
    {
        Fixture f; f.add(a); f.add(b); f.add(z,0x70,z); f.add(z+1,0x70,z);
        f.ctl.topology={0xc0,0x3f,0,{}};
        f.warm({a,z});
        check("6+2 shared prime",masks[a]==0xc0 && masks[b]==0x3f && !(masks[z]&~0x70),f.show());
    }
    {
        Fixture f; f.add(a); f.add(b); f.add(c);
        f.ctl.topology={0x80,0x7f,0,{}};
        f.warm({a,b});
        check("all-big fallback leaves enough CPUs",masks[a]==255 && masks[b]==255 && masks[c]==255);
    }
}
// The only real affinity targets are threads created here. The scanner reads
// fixtures. Each numerical fixture TID maps to one private Linux test thread.
void kernel() {
    if((getAffinity(getpid()) & 255)!=255) {
        std::cout<<"SKIP kernel check (need CPUs 0..7 and a 64-bit kernel affinity mask)\n"; return;
    }
    std::atomic_int tids[5]{};
    std::atomic_bool spawn{};
    auto wait=[](std::stop_token s){ while(!s.stop_requested()) usleep(1000); };
    std::jthread mainThread([&](std::stop_token token){
        std::vector<std::jthread> children;
        tids[0]=syscall(SYS_gettid);
        while(!token.stop_requested()) {
            if(spawn.load() && children.empty()) {
                for(int i=2;i<=4;i++) {
                    children.emplace_back([&,i](std::stop_token s){
                        tids[i]=syscall(SYS_gettid);
                        wait(s);
                    });
                }
            }
            usleep(1000);
        }
    });
    std::jthread peer([&](std::stop_token s){ tids[1]=syscall(SYS_gettid); wait(s); });
    auto bind=[&](int i) {
        for(int n=0;n<3000 && !tids[i];++n) usleep(1000);
        if(!tids[i]) throw std::runtime_error("test thread timeout");
        threads[a+i]=tids[i];
    };
    bind(0); bind(1);
    useKernel=true;
    if(setAffinity(threads[a],255) || setAffinity(threads[b],255))
        throw std::runtime_error("cannot set test thread affinity");
    Fixture f; f.add(a); f.add(b); f.warm();
    check("kernel initial split",readMask(a)==128 && readMask(b)==127,f.show());
    spawn=true;
    for(int i=2;i<=4;i++) { bind(i); f.add(a+i,readMask(a+i)); }
    check("kernel inheritance",readMask(c)==128 && readMask(d)==128 && readMask(e)==128,f.show());
    f.step({a});
    check("kernel preserve base after spawn",f.ctl.processes.front().base==255,f.show());
    for(int i=0;i<4;i++) f.step({b});
    check("kernel separate newly busy peer from cold tasks",!(readMask(b)&readMask(a)),f.show());
    if(setAffinity(threads[a],255) || setAffinity(threads[b],255) || setAffinity(threads[c],1))
        throw std::runtime_error("cannot set custom test affinity");
    Fixture g; g.add(a); g.add(b); g.add(c,1); g.warm();
    check("kernel custom thread before reset",readMask(c)==1,g.show());
    if(setAffinity(threads[a],255) || setAffinity(threads[b],255))
        throw std::runtime_error("cannot reset test affinity");
    g.step({a});
    check("kernel preserve third thread on peer reset",readMask(c)==1,g.show());
    g.ctl.restorePlacement();
    check("kernel restore at stop",readMask(a)==255 && readMask(b)==255 && readMask(c)==1,g.show());
}
int main(int argc,char**) {
    char temp[] = "./fixtures.XXXXXX";
    if(!mkdtemp(temp)) throw std::runtime_error("mkdtemp failed");
    root=fs::absolute(temp);
    cases();
    if(argc>1) kernel();
    fs::remove_all(root);
    std::cout<<passed<<" passed, "<<failed<<" failed\n";
    return failed?1:0;
}
