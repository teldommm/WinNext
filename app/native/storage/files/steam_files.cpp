#include "install_io.h"
#include "steam_sha1.h"
#include <set>
#include <strings.h>

using namespace files;
#define STEAM(name) Java_steam_SteamGoldberg_##name
namespace {
constexpr string_view suffix=".winlite-original";

bool api(const string& name) {
    return !strcasecmp(name.c_str(),"steam_api.dll") || !strcasecmp(name.c_str(),"steam_api64.dll");
}

void collect(int parent,const char* dir,const string& prefix,std::set<string>& files,unsigned depth) {
    check(depth<256,"Game directory nesting too deep");
    children(parent,dir,[&](int fd,const char* name) {
        struct stat st{};
        if (fstatat(fd,name,&st,AT_SYMLINK_NOFOLLOW)) {
            check(errno==ENOENT,"Cannot inspect game file");
            return true;
        }
        if (S_ISDIR(st.st_mode)) collect(fd,name,prefix+name+"/",files,depth+1);
        if (S_ISREG(st.st_mode)) {
            string leaf=name;
            if (leaf.ends_with(suffix)) leaf.resize(leaf.size()-suffix.size());
            if (api(leaf)) files.insert(prefix+leaf);
        }
        return true;
    });
}

std::set<string> scan(const string& root) {
    Entry game(root,false,nullptr,true);
    std::set<string> result;
    if (S_ISDIR(statusOf(game).st_mode))
        collect(game.parent.Get(),game.name.c_str(),root+"/",result,0);
    return result;
}
}

extern "C" JNIEXPORT jbyteArray JNICALL STEAM(findApis)(JNIEnv* e,jobject,jbyteArray root) try {
    string names;
    for (const auto& file:scan(path(e,root))) names.append(file).push_back(0);
    return array(e,names);
} catch (const std::exception& ex) { fail(e,ex.what()); return nullptr; }

extern "C" JNIEXPORT void JNICALL STEAM(restoreApis)(JNIEnv* e,jobject,jbyteArray root,jboolean cleanup) try {
    for (const auto& file:scan(path(e,root))) {
        Entry saved(file+string(suffix));
        if (!S_ISREG(statusOf(saved).st_mode)) continue;
        if (cleanup) {
            check(!unlinkat(saved.parent.Get(),saved.name.c_str(),0),"Cannot remove Steam backup");
        } else {
            Entry dst(file);
            installCopy(saved,dst);
        }
    }
} catch (const std::exception& ex) { fail(e,ex.what()); }

extern "C" JNIEXPORT void JNICALL STEAM(prepareApi)(
        JNIEnv* e,jobject,jbyteArray target,jbyteArray bundle,jint id) try {
    auto file=path(e,target);
    Entry dll(file),saved(file+string(suffix));
    check(api(dll.name) && S_ISREG(statusOf(dll).st_mode),"Invalid Steam DLL");
    auto mode=statusOf(saved).st_mode;
    if (!mode) installCopy(dll,saved);
    else check(S_ISREG(mode),"Invalid Steam backup");
    bool x64=!strcasecmp(dll.name.c_str(),"steam_api64.dll");
    Entry src(path(e,bundle)+(x64 ? "/regular/x64/steam_api64.dll" : "/regular/x86/steam_api.dll"));
    installCopy(src,dll);
    string value=std::to_string(id);
    Output out(dll.parent.Get());
    writeAll(out.get(),value.data(),value.size());
    out.commit("steam_appid.txt",0600,false);
} catch (const std::exception& ex) { fail(e,ex.what()); }

// The private installation record selects the ownership ledger. Recheck identity
// and content on an open descriptor before unlinking, never recursively delete.
extern "C" JNIEXPORT jboolean JNICALL Java_steam_SteamStorage_removeUnchangedFile(
        JNIEnv* e,jclass,jbyteArray target,jstring digest) try {
    Entry file(path(e,target),false,nullptr,true);
    if (!file.parent) return false;
    struct stat initial{};
    if (fstatat(file.parent.Get(),file.name.c_str(),&initial,AT_SYMLINK_NOFOLLOW)) {
        check(errno==ENOENT,"Cannot inspect Steam file");
        return false;
    }
    if (!S_ISREG(initial.st_mode)) return false;
    Fd fd(openat(file.parent.Get(),file.name.c_str(),O_RDONLY|O_NOFOLLOW|O_NONBLOCK|O_CLOEXEC));
    struct stat before{},after{};
    check(fd && !fstat(fd.Get(),&before) && same(initial,before) && S_ISREG(before.st_mode),
          "Cannot read Steam file");
    files::cloud::SteamSha1 sha;
    std::vector<char> buffer(Block);
    for (;;) {
        auto n=readBlock(fd.Get(),buffer.data(),buffer.size());
        if (!n) break;
        sha.update(string_view(buffer.data(),n));
    }
    const char* expected=e->GetStringUTFChars(digest,nullptr);
    check(expected,"Missing Steam file digest");
    const bool match=sha.finish()==expected;
    e->ReleaseStringUTFChars(digest,expected);
    if (!match) return false;
    check(!fstatat(file.parent.Get(),file.name.c_str(),&after,AT_SYMLINK_NOFOLLOW),
          "Steam file changed during deletion");
    if (!same(before,after) || before.st_size!=after.st_size ||
        before.st_mtim.tv_sec!=after.st_mtim.tv_sec || before.st_mtim.tv_nsec!=after.st_mtim.tv_nsec ||
        before.st_ctim.tv_sec!=after.st_ctim.tv_sec || before.st_ctim.tv_nsec!=after.st_ctim.tv_nsec) return false;
    check(!unlinkat(file.parent.Get(),file.name.c_str(),0),"Cannot remove Steam file");
    return true;
} catch (const std::exception& ex) { fail(e,ex.what()); return false; }
