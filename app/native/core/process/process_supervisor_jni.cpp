#include <jni.h>

#include <cstdint>
#include <exception>
#include <optional>
#include <string>
#include <vector>

#include "storage/files/io.h"
#include "process/supervisor.h"

namespace {

using winlite::files::bytes;
using winlite::files::fail;
using winlite::files::path;

} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_winlite_runtime_process_ProcessSupervisor_start(
        JNIEnv* env, jclass, jint ticket, jbyteArray args, jbyteArray vars, jbyteArray cwd,
        jbyteArray session, jboolean debug) {
    try {
        std::optional<std::string> sessionPath;
        if (session) sessionPath = path(env, session);
        auto argsValue = bytes(env, args);
        auto varsValue = bytes(env, vars);
        auto cwdValue = cwd ? path(env, cwd) : std::string{};
        return winlite::guest::startSupervisor(
                ticket, std::move(argsValue), std::move(varsValue), std::move(cwdValue),
                std::move(sessionPath), debug);
    } catch (const std::exception& error) {
        fail(env, error.what());
        return -1;
    }
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_winlite_runtime_process_ProcessSupervisor_nextEvent(
        JNIEnv* env, jclass, jbyteArray buffer) {
    try {
        const jsize capacity = env->GetArrayLength(buffer);
        std::vector<char> block(static_cast<std::size_t>(capacity));
        const auto event = winlite::guest::nextSupervisorEvent(block.data(), block.size());
        if (event == 0) return 0;
        const auto raw = static_cast<std::uint32_t>(event);
        const auto signedLength = static_cast<std::int32_t>(raw);
        const auto length = signedLength < 0
                ? static_cast<std::size_t>(-static_cast<std::int64_t>(signedLength))
                : static_cast<std::size_t>(signedLength);
        if (length > 0 && length <= block.size()) {
            env->SetByteArrayRegion(buffer, 0, static_cast<jsize>(length),
                                    reinterpret_cast<const jbyte*>(block.data()));
        }
        return event;
    } catch (const std::exception& error) {
        fail(env, error.what());
        return 0;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlite_runtime_process_ProcessSupervisor_runTimed(
        JNIEnv* env, jclass, jbyteArray args, jbyteArray environment, jbyteArray cwd, jint timeout) {
    try {
        auto argsValue = bytes(env, args);
        auto environmentValue = bytes(env, environment);
        auto cwdValue = path(env, cwd);
        return winlite::guest::runSupervisorTimed(
                std::move(argsValue), std::move(environmentValue), std::move(cwdValue), timeout);
    } catch (const std::exception& error) {
        fail(env, error.what());
        return -1;
    }
}
