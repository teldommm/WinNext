#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>

struct AThermalManager;
struct APerformanceHintManager;
struct APerformanceHintSession;

namespace platform {

// Common dynamically resolved API table. The library stays loaded until the last
// consumer releases its copy, after closing its own independent session.
struct AdpfApi {
    using Manager = APerformanceHintManager;
    using Session = APerformanceHintSession;
    Manager* (*manager)(){};
    int64_t (*preferredRate)(Manager*){};
    Session* (*create)(Manager*, const int32_t*, size_t, int64_t){};
    int (*report)(Session*, int64_t){};
    void (*close)(Session*){};
    int (*updateTarget)(Session*, int64_t){};
    int (*setThreads)(Session*, const int32_t*, size_t){};
    AThermalManager* (*acquireThermal)(){};
    void (*releaseThermal)(AThermalManager*){};
    float (*headroom)(AThermalManager*, int){};
    std::shared_ptr<void> library;

    static const AdpfApi& system();
    bool hasRequiredSymbols() const;
    Manager* get() const;
    // Guest hints require a supported preferred report rate. Render hints instead
    // require updateTarget, and do not depend on preferredRate.
    bool available() const;
};

} // namespace platform
