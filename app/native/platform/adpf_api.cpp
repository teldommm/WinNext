#include "adpf_api.h"
#include <dlfcn.h>

namespace platform {

const AdpfApi& AdpfApi::system() {
    static const AdpfApi api = [] {
        AdpfApi result;
        auto* library = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
        if (!library) return result;
        result.library = std::shared_ptr<void>(library, [](void* handle) { dlclose(handle); });
        auto bind = [library]<typename T>(T& dst, const char* symbol) {
            dst = reinterpret_cast<T>(dlsym(library, symbol));
        };
        bind(result.manager, "APerformanceHint_getManager");
        bind(result.preferredRate, "APerformanceHint_getPreferredUpdateRateNanos");
        bind(result.create, "APerformanceHint_createSession");
        bind(result.report, "APerformanceHint_reportActualWorkDuration");
        bind(result.close, "APerformanceHint_closeSession");
        bind(result.updateTarget, "APerformanceHint_updateTargetWorkDuration");
        bind(result.setThreads, "APerformanceHint_setThreads");
        bind(result.acquireThermal, "AThermal_acquireManager");
        bind(result.releaseThermal, "AThermal_releaseManager");
        bind(result.headroom, "AThermal_getThermalHeadroom");
        return result;
    }();
    return api;
}

bool AdpfApi::hasRequiredSymbols() const {
    return manager && create && report && close;
}

AdpfApi::Manager* AdpfApi::get() const {
    return hasRequiredSymbols() ? manager() : nullptr;
}

bool AdpfApi::available() const {
    if (!preferredRate) return false;
    auto* m = get();
    return m && preferredRate(m) >= 0;
}

} // namespace platform
