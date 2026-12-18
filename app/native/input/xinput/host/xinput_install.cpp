#include "direct_xinput.h"
#include "storage/files/integrity.h"
#include "storage/files/io.h"
#include <android/asset_manager_jni.h>
#include <android/log.h>
#include "storage/files/replacements.h"
#include <array>
#include <dirent.h>
#include <memory>

namespace winlite::xinput {
using namespace winlite::files;
constexpr std::array<string_view,6> dlls{"xinput1_1","xinput1_2","xinput1_3","xinput1_4","xinput9_1_0","xinputuap"};
constexpr string_view marker="WINLITE-XInput";
constexpr int directory=O_RDONLY|O_DIRECTORY|O_CLOEXEC|O_NOFOLLOW;

string normalize(string_view text) {
    string s(text);
    for (auto& ch:s) {
        if (ch=='\\') ch='/';
        else if (ch>='A' && ch<='Z') ch+=32;
    }
    return s;
}
string_view trim(string_view value) {
    constexpr string_view spaces=" \r\n\t";
    auto start=value.find_first_not_of(spaces);
    return start==value.npos ? string_view{} : value.substr(start,value.find_last_not_of(spaces)-start+1);
}
unsigned bit(string_view name) {
    name=trim(name);
    name.remove_prefix(name.rfind('/')+1);
    if (name.starts_with('*')) name.remove_prefix(1);
    if (name.ends_with(".dll")) name.remove_suffix(4);
    for (unsigned i=0;i<dlls.size();++i) if (dlls[i]==name) return 1u<<i;
    return 0;
}
string_view take(string_view& s,char delimiter) {
    auto end=s.find(delimiter);
    auto part=s.substr(0,end);
    s=end==s.npos ? string_view{} : s.substr(end+1);
    return part;
}
unsigned overrides(string_view input) {
    unsigned mask=0;
    while (!input.empty()) {
        auto clause=take(input,';');
        auto equals=clause.find('=');
        if (equals==clause.npos) continue;
        auto list=clause.substr(0,equals);
        while (!list.empty()) mask|=bit(normalize(take(list,',')));
    }
    return mask;
}
struct CloseDir { void operator()(DIR* d) const { closedir(d); } };
using Dir=std::unique_ptr<DIR,CloseDir>;
bool is(int dir,const char* name,mode_t type) {
    struct stat s{};
    return !fstatat(dir,name,&s,0) && (s.st_mode&S_IFMT)==type;
}
unsigned gameLibraries(const string& prefix,string path) {
    std::replace(path.begin(),path.end(),'\\','/');
    auto cmd=trim(path);
    if (cmd.starts_with('"')) {
        cmd.remove_prefix(1);
        cmd=take(cmd,'"');
    }
    auto lower=normalize(cmd);
    auto end=lower.find(".exe ");
    if (end!=string::npos) cmd=cmd.substr(0,end+4);
    if (!normalize(cmd).ends_with(".exe")) return 0;
    auto slash=cmd.rfind('/');
    if (slash==cmd.npos) return 0;
    string folder;
    if (cmd.starts_with('/')) folder=cmd.substr(0,slash+1);
    else if (cmd.size()>3 && cmd.substr(1,2)==":/") {
        folder=prefix+"/dosdevices/"+lower.substr(0,2);
        auto rest=cmd.substr(3,slash-2);
        while (!rest.empty()) {
            auto part=take(rest,'/');
            if (part.empty()) continue;
            string child(part);
            if (!is(AT_FDCWD,(folder+"/"+child).c_str(),S_IFDIR)) {
                Dir dir(opendir(folder.c_str()));
                if (!dir) return 0;
                auto wanted=normalize(part);
                while (auto* entry=readdir(dir.get())) {
                    if (normalize(entry->d_name)==wanted && is(dirfd(dir.get()),entry->d_name,S_IFDIR)) {
                        child=entry->d_name;
                        break;
                    }
                }
            }
            folder+="/"+child;
        }
    } else return 0;
    Dir dir(opendir(folder.c_str()));
    unsigned mask=0;
    if (dir) while (auto* entry=readdir(dir.get())) {
        auto name=normalize(entry->d_name);
        if (name.ends_with(".dll") && bit(name) && is(dirfd(dir.get()),entry->d_name,S_IFREG))
            mask|=bit(name);
    }
    return mask;
}
struct Plan {
    unsigned direct{};
    string suffix;
    Plan(const string& prefix,string_view existing,const string& cmd,bool enabled) {
        if (!enabled) return;
        auto manual=overrides(existing);
        auto local=gameLibraries(prefix,cmd);
        string builtin;
        for (unsigned i=0;i<dlls.size();++i) {
            unsigned flag=1u<<i;
            if (manual&flag) continue;
            string& list=(local&flag) ? builtin : suffix;
            if (!list.empty()) list+=',';
            list+=dlls[i];
            if (!(local&flag)) direct|=flag;
        }
        if (!direct) {
            suffix.clear();
            return;
        }
        suffix+="=n,b";
        if (!builtin.empty()) suffix+=";"+builtin+"=b";
    }
};
Fd folder(int parent,const char* name,bool create) {
    if (create) check(!mkdirat(parent,name,0700) || errno==EEXIST,"Cannot create backup directory");
    Fd fd(openat(parent,name,directory));
    check(fd || (!create && errno==ENOENT),"Cannot open XInput directory");
    return fd;
}
mode_t kind(int dir,const string& name) {
    struct stat st{};
    if (!fstatat(dir,name.c_str(),&st,AT_SYMLINK_NOFOLLOW)) {
        check(S_ISREG(st.st_mode) || S_ISLNK(st.st_mode),"Invalid DLL path");
        return st.st_mode;
    }
    check(errno==ENOENT,"Cannot inspect DLL");
    return 0;
}

class VerifiedAssets {
    AAssetManager* manager;
    string checksums;

    string read(const string& name) const {
        const auto path="xinput/"+name;
        std::unique_ptr<AAsset,decltype(&AAsset_close)> asset(
                AAssetManager_open(manager,path.c_str(),AASSET_MODE_BUFFER),AAsset_close);
        check(bool(asset),"Missing XInput asset");
        const auto size=AAsset_getLength64(asset.get());
        const auto* data=static_cast<const char*>(AAsset_getBuffer(asset.get()));
        check(data && size>0 && size<=INT32_MAX,"Cannot read XInput asset");
        return {data,size_t(size)};
    }
public:
    explicit VerifiedAssets(AAssetManager* assets)
        :manager(assets),checksums(assets ? read("SHA256SUMS") : string{}) {}

    string dll(const string& name) const {
        auto lines=string_view(checksums);
        while (!lines.empty()) {
            const auto line=take(lines,'\n');
            if (line.size()<66 || line.substr(64,2)!="  " || line.substr(66)!=name) continue;
            auto data=read(name);
            Sha256 hash;
            hash.update(data);
            check(hash.hex()==line.substr(0,64),"Invalid XInput asset checksum");
            return data;
        }
        throw std::runtime_error("Missing XInput asset checksum");
    }
};

void install(const string& prefix,const Plan& plan,bool arm,const VerifiedAssets& assets,Replacements& changes,
             std::array<Fd,4>& dirs) {
    Fd root(open(prefix.c_str(),directory));
    check(bool(root),"Cannot open prefix");
    Fd backups=folder(root.Get(),".winlite-xinput-originals",plan.direct);
    if (!backups) return;
    auto drive=folder(root.Get(),"drive_c",false);
    check(bool(drive),"Missing drive C");
    auto windows=folder(drive.Get(),"windows",false);
    check(bool(windows),"Missing Windows directory");
    std::array<char,32768> buffer;
    for (unsigned sys=0;sys<2;++sys) {
        auto name=sys ? "syswow64" : "system32";
        auto arch=sys ? "i386" : (arm ? "arm64x" : "x86_64");
        dirs[sys]=folder(windows.Get(),name,false);
        if (!dirs[sys]) {
            check(sys || !plan.direct,"Missing system32");
            continue;
        }
        dirs[sys+2]=folder(backups.Get(),name,plan.direct);
        int target=dirs[sys].Get(),backup=dirs[sys+2].Get();
        for (unsigned i=0;i<dlls.size();++i) {
            string file=string(dlls[i])+".dll";
            bool needed=plan.direct&(1u<<i);
            auto mode=kind(target,file);
            string content;
            if (needed) {
                content=assets.dll(string(arch)+"/"+file);
                check(content.find(marker)!=string::npos,"Invalid XInput library");
            }
            bool owned=false,same=false;
            if (S_ISREG(mode)) {
                Fd fd(openat(target,file.c_str(),O_RDONLY|O_CLOEXEC|O_NOFOLLOW|O_NONBLOCK));
                struct stat st{};
                check(fd && !fstat(fd.Get(),&st) && S_ISREG(st.st_mode),"Cannot read DLL");
                same=needed && uint64_t(st.st_size)==content.size();
                scanFile(fd.Get(),buffer,marker.size()-1,[&](string_view chunk,size_t pos) {
                    owned|=chunk.find(marker)!=chunk.npos;
                    if (same && (pos>content.size() || string_view(content).substr(pos,chunk.size())!=chunk))
                        same=false;
                    return owned && !same;
                });
            }
            if (!needed) {
                if (mode && !owned) continue;
                if (backup>=0 && kind(backup,file)) changes.restore(backup,target,file);
                else if (owned) changes.erase(target,file);
                continue;
            }
            if (same && owned) continue;
            Output staged(target);
            writeAll(staged.get(),content.data(),content.size());
            if (mode && !owned) changes.backup(target,backup,file);
            changes.publish(target,file,staged);
        }
    }
}
}

extern "C" JNIEXPORT jlong JNICALL Java_com_winlite_input_xinput_DirectXInput_prepare(
        JNIEnv* env,jclass,jbyteArray prefix,jbyteArray tmpDir,jbyteArray overrides,jbyteArray command,
        jboolean arm,jobject assets,jobjectArray values) {
    using namespace winlite::files;
    using namespace winlite::xinput;
    try {
        const auto root=path(env,prefix);
        try {
            const auto existing=bytes(env,overrides);
            const Plan plan(root,existing,bytes(env,command),assets!=nullptr);
            AAssetManager* manager=plan.direct ? AAssetManager_fromJava(env,assets) : nullptr;
            check(!plan.direct || manager,"Cannot access XInput assets");
            const VerifiedAssets libraries(manager);
            auto session=plan.direct ? std::make_shared<winlite::pad::Session>(path(env,tmpDir)) : nullptr;
            std::array<Fd,4> dirs;
            Replacements changes;
            install(root,plan,arm,libraries,changes,dirs);
            if (session) {
                const auto effective=existing.empty() ? plan.suffix : existing+";"+plan.suffix;
                env->SetObjectArrayElement(values,0,array(env,effective));
                check(!env->ExceptionCheck(),"Cannot return XInput overrides");
                env->SetObjectArrayElement(values,1,array(env,session->environmentValue()));
                check(!env->ExceptionCheck(),"Cannot return XInput slots");
            }
            const auto handle=winlite::pad::sessions.add(std::move(session));
            changes.commit();
            return handle;
        } catch (const std::exception&) {
            // The install batch has rolled back. Restore previous Wine DLLs because
            // this launch will proceed without a live shared-slot session.
            if (assets) {
                try {
                    std::array<Fd,4> dirs;
                    Replacements changes;
                    install(root,Plan(root,{},{},false),false,VerifiedAssets(nullptr),changes,dirs);
                    changes.commit();
                } catch (const std::exception& restoreError) {
                    __android_log_print(ANDROID_LOG_WARN,"DirectXInput","Cannot restore Wine DLLs: %s",
                                        restoreError.what());
                }
            }
            throw;
        }
    } catch (const std::exception& e) {
        fail(env,e.what());
        return 0;
    }
}
