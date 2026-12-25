#include "archive_path.h"
#include "file_access.h"
#include "save_roots.h"
#include "save_archive.h"
#include <archive.h>
#include <archive_entry.h>
#include <zlib.h>
#include <dirent.h>
#include <filesystem>
#include <memory>
#include <set>
#include <unordered_set>
#include <locale.h>

namespace files::zip {
namespace fs=std::filesystem;

constexpr int Regular=O_RDONLY|O_NOFOLLOW|O_NONBLOCK|O_CLOEXEC;
constexpr size_t MaxFiles=100000;
constexpr uint64_t GiB=uint64_t{1}<<30;
constexpr auto Fingerprint=".fingerprint.json";
constexpr auto Meta=".profile.json";
constexpr auto Owner=".winnext-backup";

using Strings=std::vector<string>;
using Set=std::set<string>;


// The archive codec consults the calling thread's codeset for ZIP UTF-8 flags.
struct Locale {
    locale_t utf=newlocale(LC_CTYPE_MASK,"C.UTF-8",nullptr);
    locale_t old=utf ? uselocale(utf) : nullptr;
    ~Locale() { if (old) uselocale(old); if (utf) freelocale(utf); }
};
Strings list(JNIEnv* env,jobjectArray values) {
    Strings result;
    if (values) {
        auto n=env->GetArrayLength(values);
        for (jsize i=0;i<n;++i) {
            auto arg=static_cast<jbyteArray>(env->GetObjectArrayElement(values,i));
            auto name=clean(path(env,arg));
            env->DeleteLocalRef(arg);
            check(!name.empty(),"Empty relative path");
            result.push_back(std::move(name));
        }
    }
    return result;
}
string lower(string_view s) {
    string result(s);
    for (auto& ch:result) if (ch>='A' && ch<='Z') ch+='a'-'A';
    return result;
}
bool under(string_view name,string_view root) {
    return name.starts_with(root) && (name.size()==root.size() || name[root.size()]=='/');
}
bool identity(string_view name) {
    return under(name,"appdata/roaming/flt") || under(name,"appdata/roaming/gse saves/settings");
}
bool noise(string_view name) {
    for (auto path:{"appdata/local/temp","appdata/local/microsoft","appdata/roaming/microsoft",
                   "appdata/locallow/microsoft","appdata/local/d3dscache","appdata/local/nvidia",
                   "appdata/local/amd"}) if (under(name,path)) return true;
    auto leaf=name.substr(name.rfind('/')+1);
    for (auto n:{"crashdumps","crashes","crashreports","logs","shadercache","gpucache",
                 "code cache","webcache","dxcache"}) if (leaf==n) return true;
    return false;
}
bool excludedSaveFile(string_view key) {
    return key==Meta || key==Owner || key.ends_with(".log") ||
           (key.starts_with("desktop/") && (key.ends_with(".lnk") || key.ends_with(".url") ||
                                            key.ends_with(".desktop")));
}
bool excludedSavePath(const string& path) {
    if (excludedSaveFile(path)) return true;
    auto prefix=string_view(path);
    while (!prefix.empty()) {
        if (noise(prefix)) return true;
        auto slash=prefix.rfind('/');
        if (slash==prefix.npos) break;
        prefix=prefix.substr(0,slash);
    }
    return false;
}
struct Saves {
    Fd root;
    Set files;
    std::vector<char> buffer=std::vector<char>(Block);
    explicit Saves(const string& path):root(open(path.c_str(),directory)) {
        check(bool(root),"Missing save profile");
    }
    void visit(int dir,const char* name,const string& rel,int depth) {
        check(depth<128 && rel.size()<4096 && rel.find(':')==rel.npos &&
              rel.find('\\')==rel.npos,"Unsupported save path");
        struct stat st{};
        check(!fstatat(dir,name,&st,AT_SYMLINK_NOFOLLOW),"Cannot inspect save");
        auto key=lower(rel);
        if (S_ISDIR(st.st_mode)) {
            if (noise(key) || key==Meta || key==Owner) return;
            children(dir,name,[&](int childDir,const char* child) {
                visit(childDir,child,rel.empty()?string(child):rel+"/"+child,depth+1);
                return true;
            });
        } else if (S_ISREG(st.st_mode)) {
            if (excludedSaveFile(key)) return;
            files.insert(rel);
            check(files.size()<=MaxFiles,"Too many save files");
        }
    }
    void collect(const Strings& roots) {
        if (roots.empty()) visit(root.Get(),".","",0);
        else for (const auto& rel:roots) {
            string leaf=rel;
            auto dir=parent(root.Get(),leaf,false);
            visit(dir.Get(),leaf.c_str(),rel,0);
        }
    }
    // A deterministic content index. Rewriting the same data does not trigger a backup.
    string scan(archive* writer) {
        string index="{\"version\":2,\"files\":[";
        std::unique_ptr<archive_entry,decltype(&archive_entry_free)> entry(
            writer ? archive_entry_new() : nullptr,archive_entry_free);
        check(!writer || entry,"Cannot allocate ZIP entry");
        uint64_t total=0;
        for (const auto& rel:files) {
            string leaf=rel;
            auto dir=parent(root.Get(),leaf,false);
            Fd file(openat(dir.Get(),leaf.c_str(),Regular));
            struct stat st{},after{};
            check(file && !fstat(file.Get(),&st) && S_ISREG(st.st_mode),"Cannot read save");
            check(st.st_size>=0 && uint64_t(st.st_size)<=8*GiB &&
                  (total+=st.st_size)<=32*GiB,"Save exceeds ZIP limit");
            if (writer) {
                auto p=archive_entry_clear(entry.get());
                archive_entry_set_pathname(p,rel.c_str());
                archive_entry_set_filetype(p,AE_IFREG);
                archive_entry_set_perm(p,0600);
                archive_entry_set_size(p,st.st_size);
                archive_entry_set_mtime(p,st.st_mtime,st.st_mtim.tv_nsec);
                check(archive_write_header(writer,p)==ARCHIVE_OK,"Cannot write ZIP header");
            }
            uLong crc=crc32(0,nullptr,0);
            for (off_t left=st.st_size;left>0;) {
                auto n=readBlock(file.Get(),buffer.data(),std::min<off_t>(left,Block));
                check(n>0,"Save truncated during backup");
                crc=crc32(crc,reinterpret_cast<Bytef*>(buffer.data()),n);
                if (writer) check(archive_write_data(writer,buffer.data(),n)==la_ssize_t(n),"Incomplete ZIP write");
                left-=n;
            }
            check(!fstatat(dir.Get(),leaf.c_str(),&after,AT_SYMLINK_NOFOLLOW) &&
                  st.st_dev==after.st_dev && st.st_ino==after.st_ino && st.st_size==after.st_size &&
                  st.st_mtime==after.st_mtime && st.st_mtim.tv_nsec==after.st_mtim.tv_nsec &&
                  st.st_ctime==after.st_ctime && st.st_ctim.tv_nsec==after.st_ctim.tv_nsec,
                  "Save changed during backup");
            if (writer) check(archive_write_finish_entry(writer)==ARCHIVE_OK,"Cannot finish ZIP entry");
            if (index.back()==']') index+=',';
            index+="[\"";
            for (unsigned char c:rel) {
                if (c=='"' || c=='\\') index+='\\';
                if (c<32) {
                    constexpr char hex[]="0123456789abcdef";
                    index+="\\u00"; index+=hex[c>>4]; index+=hex[c&15];
                } else index+=char(c);
            }
            index+="\","+std::to_string(st.st_size)+","+std::to_string(crc)+"]";
        }
        return index+"]}";
    }
};
bool matches(int dir,const string& value) {
    Fd fd(openat(dir,Fingerprint,Regular));
    struct stat st{};
    if (!fd || fstat(fd.Get(),&st) || !S_ISREG(st.st_mode) || uint64_t(st.st_size)!=value.size()) return false;
    char data[8192];
    for (size_t pos=0;pos<value.size();) {
        auto n=readBlock(fd.Get(),data,sizeof(data));
        if (!n || value.compare(pos,n,data,n)) return false;
        pos+=n;
    }
    return true;
}
void remember(int dir,const string& index) {
    try {
        Output file(dir);
        writeAll(file.get(),index.data(),index.size());
        file.commit(Fingerprint,0600,false);
    } catch (const std::exception&) {
        // A missing hint only costs another automatic backup.
        unlinkat(dir,Fingerprint,0);
    }
}
// This record identifies the shortcut and profile mode. It never grants access to a path.
void writeOwner(archive* writer,const fs::path& directory,size_t count) {
    string record=directory.filename().string()+"\n"+std::to_string(count);
    std::unique_ptr<archive_entry,decltype(&archive_entry_free)> entry(archive_entry_new(),archive_entry_free);
    check(bool(entry),"Cannot allocate backup metadata");
    archive_entry_set_pathname(entry.get(),Owner);
    archive_entry_set_filetype(entry.get(),AE_IFREG);
    archive_entry_set_perm(entry.get(),0600);
    archive_entry_set_size(entry.get(),record.size());
    check(archive_write_header(writer,entry.get())==ARCHIVE_OK &&
          archive_write_data(writer,record.data(),record.size())==la_ssize_t(record.size()) &&
          archive_write_finish_entry(writer)==ARCHIVE_OK,"Cannot write backup metadata");
}

int backup(Saves& saves,const fs::path& target,bool automatic,bool rememberFingerprint) {
    if (saves.files.empty()) return 0;
    Fd dir(open(target.parent_path().c_str(),directory));
    check(bool(dir),"Cannot open backup directory");
    if (automatic && !faccessat(dir.Get(),Fingerprint,R_OK,0) &&
        matches(dir.Get(),saves.scan(nullptr))) return -1;
    Output output(dir.Get());
    std::unique_ptr<archive,decltype(&archive_write_free)> writer(archive_write_new(),archive_write_free);
    auto a=writer.get();
    check(a && archive_write_set_format_zip(a)==ARCHIVE_OK &&
          archive_write_zip_set_compression_deflate(a)==ARCHIVE_OK,"ZIP DEFLATE unavailable");
    archive_write_set_bytes_per_block(a,Block);
    archive_write_set_bytes_in_last_block(a,1);
    check(archive_write_open_fd(a,output.get())==ARCHIVE_OK,"Cannot open backup");
    writeOwner(a,target.parent_path(),saves.files.size());
    auto index=saves.scan(a);
    check(archive_write_close(a)==ARCHIVE_OK && !fsync(output.get()),"Cannot finish backup");
    output.commit(target.filename().native(),0600,false);
    if (rememberFingerprint) remember(dir.Get(),index);
    return int(saves.files.size());
}

struct Reader {
    std::unique_ptr<archive,decltype(&archive_read_free)> owner{archive_read_new(),archive_read_free};
    archive* a=owner.get();
    Reader() {
        check(a && archive_read_support_format_zip_seekable(a)==ARCHIVE_OK,"Cannot start ZIP reader");
    }
    archive_entry* next() {
        archive_entry* entry=nullptr;
        int status=archive_read_next_header(a,&entry);
        if (status==ARCHIVE_EOF) return nullptr;
        check(status==ARCHIVE_OK && entry && !archive_entry_is_encrypted(entry) &&
              !archive_entry_symlink(entry) && !archive_entry_hardlink(entry) &&
              (archive_entry_filetype(entry)==AE_IFREG || archive_entry_filetype(entry)==AE_IFDIR) &&
              archive_entry_size_is_set(entry) && archive_entry_size(entry)>=0,"Invalid ZIP entry");
        return entry;
    }
    template<class Sink>
    void read(uint64_t expected,Sink sink) {
        uint64_t size=0;
        for (;;) {
            const void* block=nullptr;
            size_t n=0;
            la_int64_t offset=0;
            int status=archive_read_data_block(a,&block,&n,&offset);
            if (status==ARCHIVE_EOF) break;
            check(status==ARCHIVE_OK && offset==la_int64_t(size) && n<=expected-size,"Corrupt ZIP payload");
            if (n) sink(static_cast<const char*>(block),n);
            size+=n;
        }
        check(size==expected,"Incomplete ZIP entry");
    }
    void close() { check(archive_read_close(a)==ARCHIVE_OK,"ZIP close failed"); }
};

// The public Android save volume need not support hard links. Stage flat files
// on that same volume, validate the entire archive, then swap by rename.
struct Batch {
    struct Item {
        string path,staged,old;
        bool saved{},moved{};
    };
    int root;
    string name=temporaryName();
    Fd dir;
    std::vector<Item> items;
    Strings directories,created;
    bool committed{};
    explicit Batch(int fd):root(fd) {
        check(!mkdirat(root,name.c_str(),0700),"Cannot create ZIP staging directory");
        dir.Reset(openat(root,name.c_str(),directory));
        if (!dir) {
            unlinkat(root,name.c_str(),AT_REMOVEDIR);
            throw std::runtime_error("Cannot open ZIP staging directory");
        }
    }
    ~Batch() {
        for (auto i=items.rbegin();i!=items.rend();++i) {
            if (!committed && (i->saved || i->moved)) {
                try {
                    string leaf=i->path;
                    auto dest=parent(root,leaf,false);
                    if (i->saved) renameat(dir.Get(),i->old.c_str(),dest.Get(),leaf.c_str());
                    else unlinkat(dest.Get(),leaf.c_str(),0);
                } catch (...) { /* Keep any unrecovered original in staging. */ }
            }
            if (committed && i->saved) unlinkat(dir.Get(),i->old.c_str(),0);
            if (!i->moved) unlinkat(dir.Get(),i->staged.c_str(),0);
        }
        if (!committed) for (auto i=created.rbegin();i!=created.rend();++i) {
            try {
                string leaf=*i;
                auto dest=parent(root,leaf,false);
                unlinkat(dest.Get(),leaf.c_str(),AT_REMOVEDIR);
            } catch (...) { /* Never follow a changed ancestor during rollback. */ }
        }
        unlinkat(root,name.c_str(),AT_REMOVEDIR);
    }
    int create(const string& path) {
        check(!under(path,name),"Invalid staging path");
        auto key=std::to_string(items.size());
        items.push_back({path,key,"old-"+key});
        return openat(dir.Get(),key.c_str(),O_WRONLY|O_CREAT|O_EXCL|O_NOFOLLOW|O_CLOEXEC,0600);
    }
    int apply(bool saves,bool audio) {
        int count=0;
        for (const auto& path:directories) {
            string leaf=path+"/.";
            parent(root,leaf,true,&created);
        }
        for (auto& i:items) {
            string leaf=i.path;
            auto dest=parent(root,leaf,true,&created);
            struct stat st{};
            if (!fstatat(dest.Get(),leaf.c_str(),&st,AT_SYMLINK_NOFOLLOW)) {
                check(S_ISREG(st.st_mode) && (saves || audio),"Refusing ZIP destination conflict");
                if (saves && identity(lower(i.path))) continue;
                if (audio && (st.st_mode&0111)==0111 &&
                    equalFiles(dest.Get(),leaf.c_str(),dir.Get(),i.staged.c_str())) continue;
                check(!renameat(dest.Get(),leaf.c_str(),dir.Get(),i.old.c_str()),"Cannot preserve old file");
                i.saved=true;
            } else check(errno==ENOENT,"Cannot inspect ZIP destination");
            check(!renameat(dir.Get(),i.staged.c_str(),dest.Get(),leaf.c_str()),"Cannot install ZIP file");
            i.moved=true;
            ++count;
        }
        committed=true;
        return count;
    }
};
int extract(int input,int root,bool saves,const Strings& required,const Strings* allowed=nullptr,
            string_view owner={}) {
    Reader reader;
    check(archive_read_open_fd(reader.a,input,Block)==ARCHIVE_OK,"Cannot open ZIP directory");
    string record;
    if (saves) {
        auto header=reader.next();
        check(!owner.empty() && header && archive_entry_filetype(header)==AE_IFREG &&
              archive_entry_pathname(header) && string_view(archive_entry_pathname(header))==Owner &&
              archive_entry_size(header)<=128,"Missing backup identity");
        reader.read(archive_entry_size(header),[&](const char* data,size_t n){ record.append(data,n); });
        check(record.starts_with(string(owner)+"\n"),"Backup belongs to another game or profile");
    }
    Batch batch(root);
    std::unordered_set<string> seen;
    Set wanted(required.begin(),required.end());
    bool audio=!wanted.empty();
    size_t entries=0;
    uint64_t total=0;
    while (auto entry=reader.next()) {
        check(++entries<=(saves ? MaxFiles : 4096),"Too many ZIP entries");
        auto raw=archive_entry_pathname(entry);
        check(raw && *raw,"Missing ZIP name");
        string path(raw);
        if (saves) std::replace(path.begin(),path.end(),'\\','/');
        check(path.find('\\')==path.npos && path.find(':')==path.npos,"Invalid ZIP name");
        path=clean(path);
        if (saves) {
            check(path==raw && archive_entry_filetype(entry)==AE_IFREG &&
                  !excludedSavePath(lower(path)),"Invalid save entry");
            if (allowed) {
                check(std::any_of(allowed->begin(),allowed->end(),[&](const string& root){
                    return path.size()>root.size() && under(path,root);
                }),"Backup contains files outside this game");
            }
        }
        if (archive_entry_filetype(entry)==AE_IFDIR) {
            if (!audio && !path.empty() && !under(path,batch.name))
                batch.directories.push_back(path);
            continue;
        }
        check(!path.empty() && seen.insert(path).second,"Invalid or duplicate ZIP path");
        uint64_t size=archive_entry_size(entry);
        check(size<=(saves ? 8*GiB : GiB/2) && (total+=size)<=(saves ? 32*GiB : GiB),
              "ZIP extraction limits exceeded");
        if (audio && !wanted.erase(path)) continue;
        Fd fd(batch.create(path));
        check(bool(fd),"Cannot stage ZIP file");
        reader.read(size,[&](const char* data,size_t n){ writeAll(fd.Get(),data,n); });
        if (audio) check(!fchmod(fd.Get(),0755),"Cannot set audio driver permissions");
        if (saves && archive_entry_mtime(entry)>0) {
            timespec times[]={{0,UTIME_OMIT},{archive_entry_mtime(entry),archive_entry_mtime_nsec(entry)}};
            check(!futimens(fd.Get(),times),"Cannot restore save timestamp");
        }
        check(!close(fd.Take()),"Cannot finish ZIP file");
    }
    reader.close();
    check(!batch.items.empty() && wanted.empty(),"ZIP is empty or missing required files");
    if (saves) check(record==string(owner)+"\n"+std::to_string(batch.items.size()),"Incomplete save backup");
    return batch.apply(saves,audio);
}
}
using namespace files;
namespace z=files::zip;
#define ZIP_FN(name) Java_storage_NativeZip_##name
extern "C" JNIEXPORT void JNICALL ZIP_FN(unpackNative)(JNIEnv* e,jclass,jobject stream,
        jbyteArray destination,jobjectArray wanted) {
    try {
        z::Locale locale;
        Fd root(open(path(e,destination).c_str(),directory));
        check(bool(root),"Missing ZIP destination");
        Source source(e,stream);
        Output spool(root.Get(),true);
        uint64_t total=0;
        for (;;) {
            int n=source.next();
            if (!n) break;
            check(n>0 && (total+=n)<=2*z::GiB,"Cannot read ZIP stream or size limit exceeded");
            writeAll(spool.get(),source.data.data(),n);
        }
        check(lseek(spool.get(),0,SEEK_SET)==0,"Cannot rewind ZIP");
        z::extract(spool.get(),root.Get(),false,z::list(e,wanted));
    } catch (const std::exception& ex) { fail(e,ex.what()); }
}
extern "C" JNIEXPORT jbyteArray JNICALL ZIP_FN(single)(JNIEnv* e,jclass,jbyteArray data,jint expected) {
    try {
        z::Locale locale;
        check(expected>=0,"Missing cloud payload size");
        auto source=bytes(e,data);
        z::Reader reader;
        check(archive_read_open_memory(reader.a,source.data(),source.size())==ARCHIVE_OK,"Invalid ZIP payload");
        auto item=reader.next();
        check(item && archive_entry_filetype(item)==AE_IFREG && archive_entry_size(item)==expected,
              "Unexpected cloud entry size");
        auto result=e->NewByteArray(expected);
        if (!result) return nullptr;
        jsize offset=0;
        reader.read(expected,[&](const char* block,size_t n) {
            e->SetByteArrayRegion(result,offset,jsize(n),reinterpret_cast<const jbyte*>(block));
            check(!e->ExceptionCheck(),"Cannot return cloud data");
            offset+=jsize(n);
        });
        check(!reader.next(),"Expected one ZIP entry");
        reader.close();
        return result;
    } catch (const std::exception& ex) { fail(e,ex.what()); return nullptr; }
}

namespace files::zip {

SAVE_ARCHIVE_API int backupSave(std::string_view profile,
                                       const std::vector<std::string>& roots,
                                       std::string_view output, bool skipUnchanged, bool rememberFingerprint) {
    Locale locale;
    Saves saves{fs::canonical(fs::path(profile)).string()};
    saves.collect(roots);
    return backup(saves, fs::path(std::string(output)), skipUnchanged, rememberFingerprint);
}

SAVE_ARCHIVE_API int restoreSave(std::string_view profile,
                                        const std::vector<std::string>& roots,
                                        std::string_view input, std::string_view game, bool restrictRoots) {
    Locale locale;
    Saves saves{fs::canonical(fs::path(profile)).string()};
    Fd file(open(std::string(input).c_str(), Regular));
    struct stat st{};
    check(file && !fstat(file.Get(), &st) && S_ISREG(st.st_mode), "Cannot open save ZIP");
    Fd dir(open(std::string(game).c_str(), directory));
    int count = extract(file.Get(), saves.root.Get(), true, {}, restrictRoots ? &roots : nullptr,
                        fs::path(game).filename().string());
    if (dir) {
        try {
            saves.collect(roots);
            remember(dir.Get(), saves.scan(nullptr));
        } catch (const std::exception&) {
            unlinkat(dir.Get(), Fingerprint, 0);
        }
    }
    return count;
}

SAVE_ARCHIVE_API std::vector<std::string> discoverSave(
        std::string_view profile, std::string_view name, std::string_view executable,
        std::string_view wmClass, bool exactOnly) {
    Locale locale;
    RootFinder finder;
    finder.identify(name);
    auto file = executable.substr(executable.find_last_of("/\\") + 1);
    auto dot = file.rfind('.');
    finder.identify(dot == std::string_view::npos ? file : file.substr(0, dot));
    finder.identify(wmClass);
    const auto packed = finder.search(fs::canonical(fs::path(profile)).string(),exactOnly);
    std::vector<std::string> roots;
    std::size_t start = 0;
    while (start < packed.size()) {
        const auto end = packed.find('\0', start);
        roots.emplace_back(packed.substr(start, end == std::string::npos ? end : end - start));
        if (end == std::string::npos) break;
        start = end + 1;
    }
    return roots;
}

} // namespace files::zip
