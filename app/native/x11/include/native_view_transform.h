#pragma once
#include <algorithm>
#include <cmath>
#include <mutex>

namespace x11 {
// Coordinates are in surface pixels; the renderer converts these same values
// to Vulkan's container coordinate space. Input inverts the published geometry.
struct NativeViewTransform {
    int surfaceWidth{}, surfaceHeight{}, viewX{}, viewY{}, viewWidth{}, viewHeight{};
    float offsetX{}, offsetY{}, scaleX{}, scaleY{};
    bool stretch{};

    static NativeViewTransform Build(int outW, int outH, int desktopW, int desktopH,
                                     bool fullscreen, bool integerScaling, float zoom,
                                     float panX, float panY, float keyboardShift) {
        if (outW <= 0 || outH <= 0 || desktopW <= 0 || desktopH <= 0 || !(zoom > 0))
            return {};
        NativeViewTransform t;
        t.surfaceWidth = outW;
        t.surfaceHeight = outH;
        t.stretch = fullscreen && !integerScaling;
        double aspect = std::min(double(outW) / desktopW, double(outH) / desktopH);
        const int integerFactor = std::min(outW / desktopW, outH / desktopH);
        if (integerScaling && integerFactor >= 1) aspect = integerFactor;
        t.viewWidth = t.stretch ? outW : std::max(1, int(std::lround(desktopW * aspect)));
        t.viewHeight = t.stretch ? outH : std::max(1, int(std::lround(desktopH * aspect)));
        t.viewX = (outW - t.viewWidth) / 2;
        t.viewY = (outH - t.viewHeight) / 2;
        const float baseSx = float(t.viewWidth) / desktopW;
        const float baseSy = float(t.viewHeight) / desktopH;
        t.offsetX = t.viewX - panX * baseSx;
        t.offsetY = t.viewY - (panY + (t.stretch ? 0.f : keyboardShift)) * baseSy;
        t.scaleX = baseSx * zoom;
        t.scaleY = baseSy * zoom;
        return t;
    }

    bool Map(float x, float y, float viewW, float viewH, float* out) const {
        if (surfaceWidth <= 0 || surfaceHeight <= 0 || !(scaleX > 0) || !(scaleY > 0) ||
                !(viewW > 0) || !(viewH > 0) || !std::isfinite(x) || !std::isfinite(y))
            return false;
        out[0] = (x * surfaceWidth / viewW - offsetX) / scaleX;
        out[1] = (y * surfaceHeight / viewH - offsetY) / scaleY;
        return true;
    }
};

class NativeViewMapping {
public:
    void Publish(const NativeViewTransform& value) {
        std::lock_guard lock(mutex);
        transform = value;
    }
    NativeViewTransform Snapshot() const {
        std::lock_guard lock(mutex);
        return transform;
    }
private:
    mutable std::mutex mutex;
    NativeViewTransform transform;
};
}
