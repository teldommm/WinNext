#pragma once
#include "../../shared/slot_layout.h"
#include <algorithm>
#include <array>
#include <bit>
#include <optional>

namespace winlite::xinput {
using Snapshot = std::array<uint32_t, layout::CopyWords>;
using Counts = std::array<uint32_t, layout::ButtonCount>;

inline constexpr uint16_t Guide = 0x0400;
inline constexpr size_t GuideIndex = 8;
inline constexpr Counts ButtonBits{
    0x1000, 0x2000, 0x4000, 0x8000, 0x0100, 0x0200, 0x0020, 0x0010, Guide, 0x0040, 0x0080,
};

struct Pad {
    uint16_t buttons{};
    uint8_t lt{}, rt{};
    int16_t lx{}, ly{}, rx{}, ry{};
};
struct Keystroke {
    uint16_t key, unicode, flags;
    uint8_t user, hid;
};
static_assert(sizeof(Pad) == 12 && sizeof(Keystroke) == 8);

inline uint16_t pressed(const Snapshot& snapshot) {
    uint16_t mask = 0;
    for (size_t i = 0; i < layout::ButtonCount; ++i)
        mask |= (snapshot[layout::Buttons + i] & 1) << i;
    return mask;
}

inline uint16_t missedTaps(const Snapshot& snapshot, const Counts& seen) {
    uint16_t mask = 0;
    for (size_t i = 0; i < seen.size(); ++i) {
        const auto count = snapshot[layout::Buttons + i];
        if (((count | seen[i]) & 1) == 0 && count - seen[i] >= 2)
            mask |= 1u << i;
    }
    return mask;
}

inline Pad mapPad(const Snapshot& snapshot, uint16_t buttons, bool guide) {
    Pad pad{};
    for (size_t i = 0; i < ButtonBits.size(); ++i)
        if (buttons & (1u << i)) pad.buttons |= ButtonBits[i];

    const auto axis = [&](size_t i) { return std::bit_cast<int32_t>(snapshot[layout::Axis + i]); };
    const auto stick = [](int64_t value) { return int16_t(std::clamp<int64_t>(value, -32768, 32767)); };
    if (axis(6) < 0) pad.buttons |= 0x0004;
    if (axis(6) > 0) pad.buttons |= 0x0008;
    if (axis(7) < 0) pad.buttons |= 0x0001;
    if (axis(7) > 0) pad.buttons |= 0x0002;
    if (!guide) pad.buttons &= ~Guide;
    pad.lx = stick(axis(0));
    pad.ly = stick(-int64_t(axis(1)));
    pad.rx = stick(axis(2));
    pad.ry = stick(-int64_t(axis(3)));
    pad.lt = uint8_t(std::clamp(axis(4), 0, 255));
    pad.rt = uint8_t(std::clamp(axis(5), 0, 255));
    return pad;
}

inline uint16_t thumbKey(int16_t x, int16_t y, uint16_t base) {
    const bool up = y > 20000, down = y < -20000, right = x > 20000, left = x < -20000;
    if (up && left) return base + 4;
    if (up && right) return base + 5;
    if (down && right) return base + 6;
    if (down && left) return base + 7;
    if (up) return base;
    if (down) return base + 1;
    if (right) return base + 2;
    if (left) return base + 3;
    return 0;
}

class KeyReader {
    uint32_t mask{};
    uint16_t left{}, right{};
public:
    std::optional<Keystroke> next(const Pad& pad, uint8_t user) {
        constexpr std::array<uint16_t, 16> bits{
            0x1000, 0x2000, 0x4000, 0x8000, 0x0200, 0x0100, 0, 0,
            0x0001, 0x0002, 0x0004, 0x0008, 0x0010, 0x0020, 0x0040, 0x0080,
        };
        uint32_t current = (uint32_t(pad.lt > 30) << 6) | (uint32_t(pad.rt > 30) << 7);
        for (size_t i = 0; i < bits.size(); ++i)
            if (pad.buttons & bits[i]) current |= 1u << i;

        const auto event = [user](uint16_t key, bool down) {
            return Keystroke{key, 0, uint16_t(down ? 1 : 2), user, 0};
        };
        if (const auto diff = current ^ mask) {
            const auto bit = std::countr_zero(diff);
            mask ^= 1u << bit;
            const auto key = uint16_t(bit < 8 ? 0x5800 + bit : 0x5810 + bit - 8);
            return event(key, (current >> bit) & 1);
        }

        const auto direction = [&](uint16_t& previous, uint16_t now) -> std::optional<Keystroke> {
            if (previous == now) return std::nullopt;
            if (previous) {
                const auto result = event(previous, false);
                previous = 0;
                return result;
            }
            previous = now;
            return event(now, true);
        };
        if (auto key = direction(left, thumbKey(pad.lx, pad.ly, 0x5820))) return key;
        return direction(right, thumbKey(pad.rx, pad.ry, 0x5830));
    }
};

inline constexpr uint16_t RumblePort = 7947, RumbleDuration = 3000;
struct Motors {
    uint16_t low{}, high{};
    bool operator==(const Motors&) const = default;
    bool active() const { return low || high; }
};
struct Rumble {
    Motors wanted{}, sent{};
    uint64_t sentAt{};
    bool sentValid{};
    std::optional<Motors> due(bool enabled, uint64_t now) const {
        const auto next = enabled ? wanted : Motors{};
        if (!sentValid) {
            if (!next.active()) return std::nullopt;
        } else if (next == sent) {
            if (!next.active() || now - sentAt < 1500) return std::nullopt;
        } else if (next.active() && now - sentAt < 8) {
            return std::nullopt;
        }
        return next;
    }
};

inline std::array<uint8_t, 12> rumblePacket(uint8_t slot, Motors motors) {
    return {14, 'W', 'X', 'R', '1', slot, uint8_t(motors.low), uint8_t(motors.low >> 8),
            uint8_t(motors.high), uint8_t(motors.high >> 8), uint8_t(RumbleDuration),
            uint8_t(RumbleDuration >> 8)};
}

template<class Char>
uint16_t parsePort(const Char* text) {
    uint32_t value = 0;
    while (*text >= '0' && *text <= '9' && value <= 65535)
        value = value * 10 + (*text++ - '0');
    return !*text && value && value <= 65535 ? uint16_t(value) : RumblePort;
}
}
