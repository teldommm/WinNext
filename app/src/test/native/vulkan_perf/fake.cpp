#include <cstddef>
#include <cstdint>
#include <cassert>
#include <unistd.h>
#include <sys/syscall.h>

struct APerformanceHintManager {} manager;
struct APerformanceHintSession {} session;
extern "C" {
int created, closed, updated, reported, reject;
int64_t target, actual;
APerformanceHintManager* APerformanceHint_getManager() { return &manager; }
APerformanceHintSession* APerformanceHint_createSession(APerformanceHintManager* m, const int32_t* ids, size_t count, int64_t ns) {
    assert(m == &manager && count == 1 && *ids == syscall(SYS_gettid) && ns > 0);
    if (reject == 1) return nullptr;
    ++created;
    target = ns;
    return &session;
}
#ifndef NO_UPDATE
int APerformanceHint_updateTargetWorkDuration(APerformanceHintSession* s, int64_t ns) {
    assert(s == &session && ns > 0);
    if (reject == 2) return -1;
    ++updated;
    target = ns;
    return 0;
}
#endif
int APerformanceHint_reportActualWorkDuration(APerformanceHintSession* s, int64_t ns) {
    assert(s == &session && ns > 0);
    ++reported;
    actual = ns;
    return reject == 3 ? -1 : 0;
}
void APerformanceHint_closeSession(APerformanceHintSession* s) {
    assert(s == &session);
    ++closed;
    assert(closed == created);
}
}
