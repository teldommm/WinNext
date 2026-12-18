#pragma once
#include "platform/native_handles.h"
#include "platform/owned_descriptor.h"
#include "input/xinput/shared/slot_layout.h"
#include <array>
#include <cstdint>
#include <string>

namespace pad {
using Axes=std::array<int32_t, xinput::layout::AxisCount>;
void publish(uint32_t* map,bool connected,uint32_t buttons,const Axes& axes) noexcept;

class Session {
    struct Slot {
        int directory{-1};
        const char* name{};
        uint32_t* map{};
        void create(int dir,unsigned index);
        ~Slot();
    };
    struct TemporaryDirectory {
        std::string path;
        explicit TemporaryDirectory(const std::string& parent);
        ~TemporaryDirectory();
    } temporary;
    platform::OwnedDescriptor directory;
    std::array<Slot,xinput::layout::Slots> slots{};
public:
    explicit Session(const std::string& parent);
    std::string environmentValue() const;
    uint32_t* at(unsigned slot) const noexcept {
        return slot<slots.size() ? slots[slot].map : nullptr;
    }
};
inline platform::NativeHandles<Session, platform::Resource::Slots> sessions;
}
