#pragma once
#include <bit>
#include <cmath>
#include <cstdint>

namespace input {
constexpr int ScreenGestureStateSize = 10;

// Slots: primary/secondary pointer IDs + 1, pair down time, last midpoint,
// scroll residual, scroll/movement flags, and both start positions (X/Y).
template<class State>
int ScreenGesture(State* s, int action, int id, int64_t time,
                  const float* points, uint32_t present, float density) {
    if (id < 0 || id >= 32 || !(density > 0) || s[0] < 0 || s[0] > 32 ||
            s[1] < 0 || s[1] > 32) return 0;
    auto active = [&](int slot) { return s[slot] && (present & (1u << (s[slot] - 1))); };
    auto point = [&](int slot, int axis) { return points[2 * (s[slot] - 1) + axis]; };
    auto midpoint = [&] { return (point(0, 1) + point(1, 1)) * .5f / density; };
    auto load = [&](int slot) { return std::bit_cast<float>(int32_t(s[slot])); };
    auto store = [&](int slot, float value) { s[slot] = std::bit_cast<int32_t>(value); };
    constexpr int Scrolled = 1, Moved = 2;
    auto checkTravel = [&] {
        if (!active(0) || !active(1)) return;
        for (int i = 0; i < 2; ++i) {
            if (std::hypot(point(i, 0) - load(6 + 2 * i),
                           point(i, 1) - load(7 + 2 * i)) >= 8.f * density)
                s[5] |= Moved;
        }
    };
    int result = 0;
    if (action == 0 || action == 5) { // down, pointer down
        if (!s[0]) {
            s[0] = id + 1;
            result = 1;
        } else if (!s[1] && active(0) && s[0] != id + 1) {
            s[1] = id + 1;
            s[2] = time;
            store(3, midpoint());
            s[4] = s[5] = 0;
            for (int i = 0; i < 2; ++i) {
                store(6 + 2 * i, point(i, 0));
                store(7 + 2 * i, point(i, 1));
            }
        } else if (s[1]) {
            s[5] |= Moved; // a third contact cannot form a two-finger tap
        }
    } else if (action == 2 && active(0)) {
        if (!s[1]) result = 32 + int(s[0] - 1);
        else if (active(1)) {
            checkTravel();
            float mid = midpoint();
            float delta = load(4) + mid - load(3);
            store(3, mid);
            if (std::abs(delta) >= 36.f) {
                result = delta > 0 ? 2 : 3;
                s[5] |= Scrolled;
                delta = 0;
            }
            store(4, delta);
        }
    } else if (action == 1 || action == 6) { // up, pointer up
        const bool primaryUp = s[0] == id + 1;
        const bool secondaryUp = s[1] == id + 1;
        if (primaryUp || secondaryUp) {
            checkTravel(); // MotionEvent includes the lifting pointer's last position.
            const bool rightTap = active(0) && active(1) && !(s[5] & (Scrolled | Moved)) &&
                                  time >= s[2] && time - s[2] < 300;
            if (primaryUp) {
                result = rightTap ? 4 : 5;
                s[0] = s[1] = 0;
            } else {
                if (rightTap) result = 4;
                s[1] = 0;
            }
        }
        if (action == 1) {
            if (s[0] && !result) result = 5;
            s[0] = s[1] = 0;
        }
    }
    return result;
}
}
