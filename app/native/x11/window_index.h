#pragma once
#include "../core/process/process_batch.h"
#include <array>
#include <map>
#include <span>
#include <algorithm>
#include <memory>
#include <string>

namespace tasks {
using Key = std::array<int64_t,4>;
struct Plane {
    int64_t id{}, revision{};
    size_t width{}, height{}, stride{};
    std::shared_ptr<const std::vector<uint8_t>> pixels;
    bool valid() const {
        return pixels && width && height && width <= 1024 && height <= 1024 &&
               stride >= width * 4 && pixels->size() / stride >= height;
    }
};
struct Icon {
    Plane color, mask;
    bool argb{};
    Key key() const {
        return {color.id,color.revision,mask.id,mask.revision};
    }
    std::vector<uint8_t> rgba() const {
        const uint32_t w = color.width, h = color.height;
        std::vector<uint8_t> bytes(8 + w*h*4);
        memcpy(bytes.data(), &w, 4);
        memcpy(bytes.data()+4, &h, 4);
        auto* out = bytes.data()+8;
        for (size_t y=0; y<h; ++y) {
            for (size_t x=0; x<w; ++x) {
                auto* p = color.pixels->data() + y*color.stride + x*4;
                if (argb) {
                    // Android ARGB_8888 stores premultiplied RGBA bytes.
                    for (int c=2; c>=0; --c) *out++ = (p[c]*p[3]+127)/255;
                    *out++ = p[3];
                    continue;
                }
                *out++ = p[2];
                *out++ = p[1];
                *out++ = p[0];
                *out++ = !mask.pixels || (*mask.pixels)[y*mask.stride+x*4] ? 255 : 0;
            }
        }
        return bytes;
    }
};
// EWMH stores runs of width, height and unpremultiplied CARDINAL pixels.
inline Icon netIcon(std::span<const uint8_t> data, uint32_t xid, size_t& budget) {
    if (data.size()%4) return {};
    std::span<const uint8_t> best;
    uint32_t width{}, height{};
    unsigned score = UINT32_MAX;
    for (unsigned i=0; i<128 && data.size()>=8; ++i) {
        uint32_t w, h;
        memcpy(&w,data.data(),4);
        memcpy(&h,data.data()+4,4);
        data = data.subspan(8);
        if (!w || !h || uint64_t(w)*h > data.size()/4) break;
        size_t bytes = size_t(w)*h*4;
        if (w<=1024 && h<=1024 && bytes<=budget) {
            // Prefer a 64px icon or the next larger one before upscaling.
            auto side = std::max(w,h);
            unsigned rank = side>=64 ? side-64 : 1024+64-side;
            if (rank<score) {
                best=data.first(bytes);
                width=w; height=h; score=rank;
            }
        }
        data=data.subspan(bytes);
    }
    if (best.empty()) return {};
    budget-=best.size();
    uint64_t hash=14695981039346656037ull;
    for (auto v : best) hash=(hash^v)*1099511628211ull;
    hash ^= (uint64_t(width)<<32) | height;
    return {{-int64_t(xid)-1,int64_t(hash),width,height,width*4,
             std::make_shared<std::vector<uint8_t>>(best.begin(),best.end())},{},true};
}
inline std::string normalize(std::string s) {
    for (auto& c : s) if (c >= 'A' && c <= 'Z') c += 'a'-'A';
    if (s.ends_with(".exe")) s.resize(s.size()-4);
    return s;
}
struct Window {
    uint32_t xid;
    std::string classes;
    Icon icon;
    uint32_t pid{};
};
class WindowIndex {
    std::map<std::string,const Window*> exact, matches;
    std::map<uint32_t,const Window*> byPid;
public:
    // The vector and its immutable pixel references live through this lookup.
    explicit WindowIndex(std::vector<Window>& windows) {
        for (auto& w : windows) {
            if (w.pid) {
                auto& slot = byPid[w.pid];
                if (!slot || w.xid < slot->xid) slot = &w;
            }
            for (size_t start=0; start<w.classes.size();) {
                auto end = w.classes.find('\0',start);
                auto name = normalize(w.classes.substr(start,end-start));
                if (!name.empty()) {
                    auto& slot = exact[name];
                    if (!slot || w.xid < slot->xid) slot = &w;
                }
                if (end == std::string::npos) break;
                start = end+1;
            }
        }
    }
    const Window* find(std::string raw, uint32_t pid) {
        if (auto i=byPid.find(pid); i!=byPid.end()) return i->second;
        auto name = normalize(std::move(raw));
        if (name.empty()) return nullptr;
        if (auto i=exact.find(name); i!=exact.end()) return i->second;
        auto [it, fresh] = matches.emplace(name,nullptr);
        if (fresh) {
            auto& best = it->second;
            for (auto& [part,w] : exact)
                if ((!best || w->xid < best->xid) && part.find(name)!=std::string::npos) best = w;
        }
        return it->second;
    }
};
}
