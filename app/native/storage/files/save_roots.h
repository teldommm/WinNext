#pragma once
#include "file_access.h"
#include <cwchar>
#include <cwctype>
#include <set>

namespace files::zip {
class RootFinder {
    using Text=std::wstring;
    std::set<Text> ids;
    std::set<string, std::less<>> hits;

    static Text normalize(string_view name) {
        Text result;
        std::mbstate_t state{};
        while (!name.empty()) {
            wchar_t c{};
            size_t n=std::mbrtowc(&c,name.data(),name.size(),&state);
            if (!n || n>name.size()) return {};
            if (std::iswalnum(c)) result+=std::towlower(c);
            name.remove_prefix(n);
        }
        return result;
    }
    void descend(int parent,const char* folder,const string& prefix,bool second) {
        struct stat st{};
        if (fstatat(parent,folder,&st,AT_SYMLINK_NOFOLLOW) || !S_ISDIR(st.st_mode)) return;
        children(parent,folder,[&](int dir,const char* child) {
            if (fstatat(dir,child,&st,AT_SYMLINK_NOFOLLOW) || !S_ISDIR(st.st_mode)) return true;
            auto relative=prefix+"/"+child;
            if (ids.contains(normalize(child))) hits.insert(relative);
            if (second) descend(dir,child,relative,false);
            return true;
        });
    }
public:
    void identify(string_view raw) {
        auto key=normalize(raw);
        if (!key.empty()) ids.insert(std::move(key));
    }
    std::vector<string> search(const string& profile) {
        if (ids.empty()) return {};
        Fd root(open(profile.c_str(),directory));
        check(bool(root),"Cannot open save profile");
        for (string base:{"Documents/My Games","Saved Games","AppData/Roaming","Documents",
                          "AppData/Local","AppData/LocalLow","Public Documents"}) {
            auto slash=base.find('/');
            if (slash==base.npos) descend(root.Get(),base.c_str(),base,true);
            else {
                Fd parent(openat(root.Get(),base.substr(0,slash).c_str(),directory));
                if (parent) descend(parent.Get(),base.c_str()+slash+1,base,true);
            }
        }
        // Sorted paths place a parent before its descendants, including overlapping search bases.
        std::set<string,std::less<>> accepted;
        for (const auto& hit:hits) {
            if (hit=="Documents/My Games" || hit=="AppData/Roaming/FLT" ||
                hit=="AppData/Roaming/GSE Saves" || hit=="AppData/Roaming/Goldberg SteamEmu Saves") continue;
            string_view part=hit;
            while (part.rfind('/')!=part.npos) {
                part=part.substr(0,part.rfind('/'));
                if (accepted.contains(part)) break;
            }
            if (!accepted.contains(part)) accepted.insert(hit);
        }
        return {accepted.begin(),accepted.end()};
    }
};
}
