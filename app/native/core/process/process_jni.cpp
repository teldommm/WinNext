#include "process/process_runtime.h"
#include "process/proc_reader.h"
#include "storage/files/io.h"
#include <csignal>

using namespace winlite::guest;
#define PROCESS(name) Java_com_winlite_runtime_guest_GuestProcesses_##name

// A stale audio daemon can outlive the app. Require a same-UID identity
// and an exact argv[0] match before targeting it, even for a cached PID.
extern "C" JNIEXPORT jboolean JNICALL PROCESS(daemon)(
        JNIEnv* env, jclass, jint pid, jbyteArray executable, jboolean stop) {
    try {
        auto path = winlite::files::path(env, executable);
        proc::Directory root(opendir("/proc"));
        if (!root) return false;
        int fd = dirfd(root.get());
        if (pid > 1) return ProcessRuntime::daemon(fd, pid, path, stop);
        if (pid != 0 || !stop) return false;
        bool killed = false;
        while (auto entry = readdir(root.get())) {
            auto id = proc::number(entry->d_name);
            if (id > 1 && ProcessRuntime::daemon(fd, id, path, true)) killed = true;
        }
        return killed;
    } catch (const std::exception& ex) { winlite::files::fail(env, ex.what()); return false; }
}

extern "C" JNIEXPORT void JNICALL PROCESS(killLauncher)(JNIEnv*, jclass, jint pid) {
    if (pid > 1) processRuntime().control(SIGKILL, pid);
}
extern "C" JNIEXPORT jintArray JNICALL PROCESS(pids)(JNIEnv* env,jclass) {
    proc::File root(AT_FDCWD,"/proc",O_DIRECTORY);
    std::vector<Sample> entries;
    if (root.fd >= 0) processRuntime().snapshot(root.fd,true,entries);
    auto result = env->NewIntArray(jsize(entries.size()));
    if (result && !entries.empty()) {
        std::vector<jint> ids;
        ids.reserve(entries.size());
        for (const auto& s : entries) ids.push_back(s.id);
        env->SetIntArrayRegion(result,0,jsize(ids.size()),ids.data());
    }
    return result;
}
extern "C" JNIEXPORT jboolean JNICALL PROCESS(running)(JNIEnv*,jclass) {
    proc::File root(AT_FDCWD,"/proc",O_DIRECTORY);
    return root.fd < 0 || processRuntime().running(root.fd);
}
