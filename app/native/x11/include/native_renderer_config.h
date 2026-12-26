#pragma once
#include <string>

namespace x11 {
// Immutable startup options, initialized before the screen worker is created.
struct NativeRendererConfig {
    std::string driverPath, libraryName, nativeLibDir, cacheDirectory;
    bool swapRB = false;
    int presentMode = 2; // VK_PRESENT_MODE_FIFO_KHR
};
}
