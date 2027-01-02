// Host regression: c++ -std=c++20 -pthread app/native/input/tests/test_touchscreen.cpp -o /tmp/test_touchscreen
#include "../screen_gesture.h"
#include "../../x11/include/native_view_transform.h"
#include <cassert>
#include <iostream>

struct Touch {
    int64_t s[input::ScreenGestureStateSize]{};
    float points[64]{};
    uint32_t mask{};
    void position(int id, float x, float y) {
        points[id * 2] = x; points[id * 2 + 1] = y;
    }
    int event(int action, int id, int time) {
        if (action == 0 || action == 5) mask |= 1u << id;
        const int result = input::ScreenGesture(s, action, id, time, points, mask, 2.f);
        if (action == 1 || action == 6) mask &= ~(1u << id);
        return result;
    }
    void pair() {
        position(7, 100, 100); position(31, 130, 180);
        assert(event(0, 7, 0) == 1);
        assert(event(5, 31, 10) == 0);
    }
};
static void gestures() {
    for (int first : {7, 31}) {
        Touch t; t.pair();
        assert(t.event(2, 7, 30) == 0); // static separation is not scrolling
        assert(t.event(6, first, 50) == 4); // both lift orders
        const int remaining = first == 7 ? 31 : 7;
        assert(t.event(1, remaining, 80) != 4);
    }
    for (int first : {7, 31}) {
        Touch t; t.pair();
        t.position(7, 140, 100); t.position(31, 170, 180);
        assert(t.event(2, 7, 30) == 0); // horizontal swipe
        // Returning to the starting position must not resurrect a tap.
        t.position(7, 100, 100); t.position(31, 130, 180);
        assert(t.event(6, first, 50) != 4);
    }
    {
        Touch t; t.pair();
        t.position(31, 170, 180); // final up coordinate even without a MOVE
        assert(t.event(6, 31, 50) != 4);
    }
    for (int direction : {-1, 1}) {
        for (int first : {7, 31}) {
            Touch t; t.pair();
            t.position(7, 100, 100 + direction * 80);
            t.position(31, 130, 180 + direction * 80); // 40 dp
            assert(t.event(2, 7, 30) == (direction > 0 ? 2 : 3));
            assert(t.event(6, first, 50) != 4);
        }
    }
    { Touch t; t.pair(); assert(t.event(6, 31, 310) != 4); }
    { Touch t; t.pair(); t.position(0, 0, 0); assert(t.event(5, 0, 20) == 0);
      assert(t.event(6, 31, 40) != 4); }
    { Touch t; t.position(7, 60, 90); assert(t.event(0, 7, 0) == 1);
      assert(t.event(2, 7, 40) == 39); assert(t.event(1, 7, 50) == 5); }
    { Touch t; t.position(31, 60, 90); assert(t.event(0, 31, 0) == 1);
      assert(t.event(2, 31, 40) == 63); assert(t.event(1, 31, 50) == 5); }
}
static void near(float a, float b) { assert(std::abs(a - b) < .001f); }
static void mapping() {
    using namespace x11;
    NativeViewMapping state;
    float point[2]{};
    assert(!state.Snapshot().Map(100, 200, 2000, 1000, point));
    auto map = [&](NativeViewTransform t, float x, float y, float w, float h,
                   float expectedX, float expectedY) {
        state.Publish(t);
        assert(state.Snapshot().Map(x, y, w, h, point));
        near(point[0], expectedX); near(point[1], expectedY);
    };
    // 1920x1080 viewport; 800x600 guest. Fractional fit has 240px side bars.
    auto fit = NativeViewTransform::Build(1920,1080,800,600,false,false,1,0,0,0);
    assert(fit.viewX == 240 && fit.viewWidth == 1440);
    map(fit, 960,540,1920,1080,400,300);
    // Relative Android view dimensions may differ from actual surface dimensions.
    map(fit, 480,270,960,540,400,300);
    auto stretched = NativeViewTransform::Build(1920,1080,800,600,true,false,1,0,0,150);
    assert(stretched.stretch); map(stretched,960,540,1920,1080,400,300);
    // Fullscreen + integer means no stretch; keyboard offset must still apply.
    auto integer = NativeViewTransform::Build(1920,1080,800,600,true,true,1,0,0,150);
    assert(!integer.stretch && integer.viewX == 560 && integer.viewY == 240);
    map(integer,960,390,1920,1080,400,300);
    // Zoom, pan and keyboard shift all operate in the renderer's pre-zoom space.
    auto zoomed = NativeViewTransform::Build(1920,1080,800,600,true,true,2,300,200,150);
    map(zoomed,1060,490,1920,1080,400,300);
    // RandR desktop size change; integer downscale is fractional when necessary.
    auto smaller = NativeViewTransform::Build(720,480,1600,900,false,true,1,0,0,0);
    map(smaller,360,239.5f,720,480,800,450);
    state.Publish({}); assert(!state.Snapshot().Map(100,200,2000,1000,point));
}
int main() { gestures(); mapping(); std::cout << "Touchscreen gesture and inverse mapping tests passed" << std::endl; }
