#include "direct_xinput.h"
#include "../files/io.h"
#include <atomic>
#include <chrono>
#include <filesystem>
#include <sys/mman.h>

namespace winlite::pad {
using namespace winlite::files;
using namespace winlite::xinput::layout;
namespace {
using Word=std::atomic_ref<uint32_t>;
static_assert(Word::is_always_lock_free && Word::required_alignment<=4);
constexpr const char* names[]{"pad0","pad1","pad2","pad3"};
uint32_t get(uint32_t& word) { return Word(word).load(std::memory_order_relaxed); }
void put(uint32_t& word,uint32_t value) { Word(word).store(value,std::memory_order_relaxed); }
uint32_t* copyAt(uint32_t* map,uint32_t index) {
    return map+copyOffset(index);
}
}

// Format 1, shared with the Windows DLL. One writer per slot.
// Readers may still be consuming an older copy when the ring wraps.
void publish(uint32_t* map,bool connected,uint32_t buttons,const Axes& axes) noexcept {
    if (!map) return;
    uint32_t index=get(map[PublishedWord]);
    auto* prev=copyAt(map,index)+1;
    auto flags=get(prev[Flags]);
    uint32_t unplug=get(prev[Unplugs])+(flags && !connected);
    uint32_t pressed=(buttons&0xff)|((buttons&0x300)<<1);
    std::array<uint32_t,ButtonCount> counts;
    bool changed=flags!=connected;
    for (size_t i=0;i<counts.size();++i) {
        auto old=get(prev[Buttons+i]);
        counts[i]=old+((old^(pressed>>i))&1);
        changed|=counts[i]!=old;
    }
    for (size_t i=0;i<axes.size();++i) changed|=get(prev[Axis+i])!=uint32_t(axes[i]);
    if (!changed) return;
    auto* copy=copyAt(map,++index);
    auto seq=get(*copy);
    put(*copy,seq+1);
    std::atomic_thread_fence(std::memory_order_seq_cst);
    auto* state=copy+1;
    put(state[Publication],index);
    put(state[Flags],connected);
    put(state[Unplugs],unplug);
    for (size_t i=0;i<counts.size();++i) put(state[Buttons+i],counts[i]);
    for (size_t i=0;i<axes.size();++i) put(state[Axis+i],uint32_t(axes[i]));
    Word(*copy).store(seq+2,std::memory_order_release);
    Word(map[PublishedWord]).store(index,std::memory_order_release);
}

void Session::Slot::create(int dir,unsigned index) {
    Fd fd(openat(dir,names[index],O_CREAT|O_EXCL|O_CLOEXEC|O_NOFOLLOW|O_RDWR,0600));
    check(bool(fd),"Cannot create XInput slot");
    directory=dir;
    name=names[index];
    check(ftruncate(fd.Get(),FileBytes)==0,"Cannot size XInput slot");
    void* memory=mmap(nullptr,FileBytes,PROT_READ|PROT_WRITE,MAP_SHARED,fd.Get(),0);
    check(memory!=MAP_FAILED,"Cannot map XInput slot");
    map=static_cast<uint32_t*>(memory);
    using namespace std::chrono;
    uint64_t id=duration_cast<nanoseconds>(steady_clock::now().time_since_epoch()).count();
    id^=uint64_t(getpid())<<32;
    if (!id) id=1;
    put(map[FormatWord],Major);
    put(map[FileSizeWord],FileBytes);
    put(map[HeaderSizeWord],HeaderBytes);
    put(map[CopySizeWord],CopyBytes);
    put(map[CopyCountWord],Copies);
    put(map[JournalWord],JournalLength);
    put(map[SlotWord],index);
    put(map[InstanceWord],uint32_t(id));
    put(map[InstanceWord+1],uint32_t(id>>32));
    put(map[WriterPidWord],getpid());
    put(map[1],MagicHigh);
    Word(map[0]).store(MagicLow,std::memory_order_release);
}
Session::Slot::~Slot() {
    if (map) {
        publish(map,false,0,{});
        Word(map[RetiredWord]).store(1,std::memory_order_release);
        munmap(map,FileBytes);
    }
    if (name) unlinkat(directory,name,0);
}
Session::TemporaryDirectory::TemporaryDirectory(const std::string& parent)
    :path(parent+"/winlite-xinput-XXXXXX") {
    check(parent.find(';')==std::string::npos,"Invalid XInput slot directory");
    std::filesystem::create_directories(parent);
    check(mkdtemp(path.data()),"Cannot create XInput slot directory");
}
Session::TemporaryDirectory::~TemporaryDirectory() { rmdir(path.c_str()); }

Session::Session(const std::string& parent) :temporary(parent),
    directory(open(temporary.path.c_str(),O_RDONLY|O_DIRECTORY|O_CLOEXEC|O_NOFOLLOW)) {
    check(bool(directory),"Cannot open XInput directory");
    for (unsigned i=0;i<slots.size();++i) slots[i].create(directory.Get(),i);
}
std::string Session::environmentValue() const {
    std::string result;
    for (unsigned i=0;i<slots.size();++i) {
        if (i) result+=';';
        result+=std::to_string(i)+'='+temporary.path+'/'+names[i];
    }
    return result;
}
}

#define SLOT_JNI(name) Java_com_winlator_cmod_inputcontrols_DirectXInputSlots_##name
extern "C" JNIEXPORT void JNICALL SLOT_JNI(nativeClose)(JNIEnv*,jclass,jlong handle) {
    winlite::pad::sessions.take(handle);
}
