#pragma once
#include "native_io.h"

namespace files {
// Retain the previous file until the whole batch succeeds. All directory
// descriptors are borrowed and must outlive the transaction.
class Replacements {
    struct Undo { int dir; string name, saved; };
    std::vector<Undo> undo;
    bool done{};
    // Some Android filesystems deny hard links even inside the app's store.
    // Keep the live name readable until the new file is ready to replace it.
    static void copyPrevious(Undo& step) {
        const int dir=step.dir;
        Fd source(openat(dir,step.name.c_str(),O_RDONLY|O_CLOEXEC|O_NOFOLLOW|O_NONBLOCK));
        if (!source && errno==ENOENT) {
            step.saved.clear();
            return;
        }
        struct stat st{};
        check(source && !fstat(source.Get(),&st) && S_ISREG(st.st_mode),"Cannot read previous file");
        Fd backup(openat(dir,step.saved.c_str(),O_WRONLY|O_CREAT|O_EXCL|O_CLOEXEC|O_NOFOLLOW,0600));
        check(bool(backup),"Cannot create backup");
        try {
            std::vector<char> buffer(64*1024);
            while (auto n=readBlock(source.Get(),buffer.data(),buffer.size()))
                writeAll(backup.Get(),buffer.data(),n);
            check(fchmod(backup.Get(),st.st_mode&0777)==0 && fsync(backup.Get())==0,
                  "Cannot sync backup");
            check(close(backup.Take())==0,"Cannot close backup");
        } catch (...) {
            unlinkat(dir,step.saved.c_str(),0);
            throw;
        }
    }
    void remember(int dir, const string& name) {
        undo.push_back({dir,name,temporaryName()});
        auto& step=undo.back();
        try {
            if (linkat(dir,name.c_str(),dir,step.saved.c_str(),0)==0) return;
            switch (errno) {
                case ENOENT: step.saved.clear(); break;
                case EPERM: case EACCES: case EOPNOTSUPP: case EMLINK: case ENOSYS:
                    copyPrevious(step);
                    break;
                default: throw std::runtime_error("Cannot preserve previous file");
            }
        } catch (...) {
            undo.pop_back();
            throw;
        }
    }
public:
    Replacements()=default;
    Replacements(const Replacements&)=delete;
    Replacements& operator=(const Replacements&)=delete;
    ~Replacements() {
        for (auto i=undo.rbegin();i!=undo.rend();++i) {
            if (i->saved.empty()) {
                if (!done) unlinkat(i->dir,i->name.c_str(),0);
            } else {
                // A failed rollback must leave the saved inode recoverable.
                if (!done && renameat(i->dir,i->saved.c_str(),i->dir,i->name.c_str())) continue;
                unlinkat(i->dir,i->saved.c_str(),0);
            }
        }
    }
    void publish(int dir,const string& name,Output& output) {
        remember(dir,name);
        output.commit(name,0600,true);
    }
    void erase(int dir,const string& name) {
        remember(dir,name);
        if (!undo.back().saved.empty())
            check(unlinkat(dir,name.c_str(),0)==0,"Cannot remove file");
    }
    void backup(int from,int to,const string& name) {
        undo.push_back({to,name,{}});
        if (linkat(from,name.c_str(),to,name.c_str(),0)) {
            undo.pop_back();
            throw std::runtime_error("Cannot back up DLL");
        }
    }
    void restore(int from,int to,const string& name) {
        remember(to,name);
        remember(from,name);
        check(!undo.back().saved.empty() &&
              renameat(from,name.c_str(),to,name.c_str())==0,"Cannot restore DLL");
    }
    void commit() noexcept { done=true; }
};
}
