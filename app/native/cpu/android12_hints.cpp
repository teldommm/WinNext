#include "android12_hints.h"
#include <atomic>
#include <mutex>

namespace guest {
namespace {
using Api = platform::AdpfApi;

// API 31/32 expose PerformanceHintManager only through the framework.
// Publish one application service, never an Activity or a shared session.
struct Framework {
    JavaVM* vm{};
    jobject manager{};
    jmethodID create{}, report{}, update{}, close{};
    jlong rate{};
};
std::atomic<Framework*> service{};

bool failed(JNIEnv* env) {
    if (!env->ExceptionCheck()) return false;
    env->ExceptionClear();
    return true;
}

// GuestWorker owns the session on one native pthread. Local references remain
// valid until explicitly deleted or the thread detaches.
struct WorkerEnv {
    JavaVM* vm;
    JNIEnv* env{};
    bool attached{};

    explicit WorkerEnv(JavaVM* vm) : vm(vm) {
        void* current = nullptr;
        const auto status = vm->GetEnv(&current, JNI_VERSION_1_6);
        if (status == JNI_EDETACHED)
            attached = vm->AttachCurrentThread(&env, nullptr) == JNI_OK;
        else if (status == JNI_OK)
            env = static_cast<JNIEnv*>(current);
    }
    ~WorkerEnv() {
        if (attached) vm->DetachCurrentThread();
    }
};

JNIEnv* workerEnv() {
    thread_local WorkerEnv worker(service.load()->vm);
    return worker.env;
}

Api::Session* create(Api::Manager* manager, const int32_t* ids, size_t count, int64_t target) {
    auto* env = workerEnv();
    if (!env) return nullptr;
    auto* framework = reinterpret_cast<Framework*>(manager);
    auto tids = env->NewIntArray(static_cast<jsize>(count));
    if (failed(env) || !tids) return nullptr;
    env->SetIntArrayRegion(tids, 0, static_cast<jsize>(count), ids);
    jobject session = nullptr;
    if (!failed(env)) {
        session = env->CallObjectMethod(framework->manager, framework->create, tids, jlong(target));
        if (failed(env)) session = nullptr;
    }
    env->DeleteLocalRef(tids);
    return reinterpret_cast<Api::Session*>(session);
}

int duration(Api::Session* session, jmethodID method, int64_t nanos) {
    auto* env = workerEnv();
    env->CallVoidMethod(reinterpret_cast<jobject>(session), method, jlong(nanos));
    return failed(env) ? -1 : 0;
}
} // namespace

bool bindAndroid12Hints(JNIEnv* env, jobject manager) {
    static std::mutex mutex;
    std::lock_guard lock(mutex);
    if (service.load()) return true;
    Framework f;
    if (env->GetJavaVM(&f.vm) != JNI_OK) return false;
    auto cls = env->GetObjectClass(manager);
    if (failed(env) || !cls) return false;
    auto rate = env->GetMethodID(cls, "getPreferredUpdateRateNanos", "()J");
    if (failed(env) || !rate) return false;
    f.rate = env->CallLongMethod(manager, rate);
    if (failed(env) || f.rate < 0) return false;
    f.create = env->GetMethodID(cls, "createHintSession", "([IJ)Landroid/os/PerformanceHintManager$Session;");
    if (failed(env) || !f.create) return false;
    auto session = env->FindClass("android/os/PerformanceHintManager$Session");
    if (failed(env) || !session) return false;
    f.report = env->GetMethodID(session, "reportActualWorkDuration", "(J)V");
    if (failed(env) || !f.report) return false;
    f.update = env->GetMethodID(session, "updateTargetWorkDuration", "(J)V");
    if (failed(env) || !f.update) return false;
    f.close = env->GetMethodID(session, "close", "()V");
    if (failed(env) || !f.close) return false;
    f.manager = env->NewGlobalRef(manager);
    if (failed(env) || !f.manager) return false;
    static Framework shared = f;
    service.store(&shared);
    return true;
}

Api android12Hints() {
    auto api = Api::system(); // Preserve the native thermal callbacks.
    api.manager = [] { return reinterpret_cast<Api::Manager*>(service.load()); };
    api.preferredRate = [](Api::Manager* m) -> int64_t { return reinterpret_cast<Framework*>(m)->rate; };
    api.create = create;
    api.setThreads = nullptr; // Reopen when the selected thread IDs change.
    api.report = [](Api::Session* s, int64_t ns) { return duration(s, service.load()->report, ns); };
    api.updateTarget = [](Api::Session* s, int64_t ns) { return duration(s, service.load()->update, ns); };
    api.close = [](Api::Session* s) {
        auto* env = workerEnv();
        auto session = reinterpret_cast<jobject>(s);
        env->CallVoidMethod(session, service.load()->close);
        failed(env);
        env->DeleteLocalRef(session);
    };
    return api;
}
} // namespace guest
