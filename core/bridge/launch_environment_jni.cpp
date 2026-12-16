#include <jni.h>
#include <algorithm>
#include <array>
#include <limits>
#include <new>
#include <optional>
#include <string>
#include <string_view>
#include <utility>
#include <vector>
#include "common/entries.h"
#include "jni_chars.h"
#include "launch/launch_engine.h"
#include "launch/runtime_selection.h"
#include "launch/translator_presets.h"

namespace {
using winlite::Entries;
using winlite::launch::addGuestDefaults;
using winlite::launch::applyDriver;
using winlite::launch::asciiLower;
using winlite::launch::clearDriverEnvironment;
using winlite::launch::configured;
using winlite::launch::configurePreloads;
using winlite::launch::emulator32;
using winlite::launch::fileName;
using winlite::launch::removeDisplayX;
using winlite::launch::splitCommand;
using winlite::launch::trim;
using winlite::launch::videoOverride;
using winlite::launch::videoOverrideDisabled;

using JniReadError = winlite::jni::ReadError;
using UtfChars = winlite::jni::StringChars;

Entries readEntries(JNIEnv* env, jobjectArray array) {
    Entries entries;
    if (!array) return entries;
    const auto count = env->GetArrayLength(array);
    for (jsize i = 0; i < count; ++i) {
        auto value = static_cast<jstring>(env->GetObjectArrayElement(array, i));
        if (!value) throw JniReadError{};
        {
            UtfChars chars(env, value);
            auto text = chars.view();
            auto separator = text.find('=');
            if (separator != std::string_view::npos && separator > 0) {
                entries.put(text.substr(0, separator), text.substr(separator + 1));
            }
        }
        env->DeleteLocalRef(value);
    }
    return entries;
}

jobjectArray toJava(JNIEnv* env, const Entries& entries, const std::string* command = nullptr) {
    const auto& items = entries.items();
    auto type = env->FindClass("java/lang/String");
    if (!type) return nullptr;
    auto result = env->NewObjectArray(static_cast<jsize>(items.size() + (command ? 1 : 0)), type, nullptr);
    env->DeleteLocalRef(type);
    if (!result) return nullptr;
    jsize i = 0;
    if (command) {
        auto value = env->NewStringUTF(command->c_str());
        if (!value) return nullptr;
        env->SetObjectArrayElement(result, i++, value);
        env->DeleteLocalRef(value);
        if (env->ExceptionCheck()) return nullptr;
    }
    for (const auto& [name, value] : items) {
        auto entry = env->NewStringUTF((name + '=' + value).c_str());
        if (!entry) return nullptr;
        env->SetObjectArrayElement(result, i++, entry);
        env->DeleteLocalRef(entry);
        if (env->ExceptionCheck()) return nullptr;
    }
    return result;
}

std::string arrayValue(JNIEnv* env, jobjectArray array, jsize index, std::string fallback = {}) {
    if (!array) return fallback;
    auto value = static_cast<jstring>(env->GetObjectArrayElement(array, index));
    if (env->ExceptionCheck()) throw JniReadError{};
    if (!value) return fallback;
    {
        UtfChars text(env, value);
        fallback.assign(text.view());
    }
    env->DeleteLocalRef(value);
    return fallback;
}

void configurePipelineCache(JNIEnv* env, Entries& entries, std::string_view wrapperCache, jobject cacheDirectory) {
    if (!winlite::launch::pipelineCacheRequested(entries, wrapperCache)) return;

    auto supplier = env->FindClass("java/util/function/Supplier");
    if (!supplier) throw JniReadError{};
    auto get = env->GetMethodID(supplier, "get", "()Ljava/lang/Object;");
    env->DeleteLocalRef(supplier);
    if (!get) throw JniReadError{};

    auto result = static_cast<jstring>(env->CallObjectMethod(cacheDirectory, get));
    if (env->ExceptionCheck()) throw JniReadError{};
    std::optional<std::string> directory;
    if (result) {
        directory.emplace(UtfChars(env, result).view());
        env->DeleteLocalRef(result);
    }
    winlite::launch::applyPipelineCache(entries, wrapperCache, directory ? &*directory : nullptr);
}

jobjectArray stringsToJava(JNIEnv* env, const std::vector<std::string>& values) {
    auto type = env->FindClass("java/lang/String");
    if (!type) return nullptr;
    auto result = env->NewObjectArray(static_cast<jsize>(values.size()), type, nullptr);
    env->DeleteLocalRef(type);
    if (!result) return nullptr;
    for (jsize i = 0; i < static_cast<jsize>(values.size()); ++i) {
        auto value = env->NewStringUTF(values[i].c_str());
        if (!value) return nullptr;
        env->SetObjectArrayElement(result, i, value);
        env->DeleteLocalRef(value);
        if (env->ExceptionCheck()) return nullptr;
    }
    return result;
}

void outOfMemory(JNIEnv* env) {
    if (env->ExceptionCheck()) return;
    if (auto type = env->FindClass("java/lang/OutOfMemoryError")) {
        env->ThrowNew(type, "Could not resolve the launch environment");
    }
}
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_LaunchEnvironment_nativeConfigured(
        JNIEnv* env, jclass, jobjectArray container, jobjectArray shortcut, jboolean automaticMesa) {
    try {
        const auto containerEntries = readEntries(env, container);
        Entries shortcutEntries;
        const bool hasShortcut = shortcut != nullptr;
        if (hasShortcut) shortcutEntries = readEntries(env, shortcut);
        return toJava(env, configured(containerEntries, hasShortcut ? &shortcutEntries : nullptr, automaticMesa));
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
        // JNI has already raised the exception.
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_LaunchEnvironment_nativePrepare(
        JNIEnv* env, jclass, jobjectArray base, jobjectArray container, jobjectArray shortcut,
        jboolean automaticMesa, jstring locale, jstring prefix, jstring debugChannels,
        jstring driverDirectory, jstring fallbackLibraryPath, jboolean freedreno, jstring cpuTopology) {
    try {
        auto entries = readEntries(env, base);
        entries.put("LC_ALL", UtfChars(env, locale).view());
        entries.put("WINEPREFIX", UtfChars(env, prefix).view());
        std::string debug = "-all";
        if (debugChannels) {
            UtfChars channels(env, debugChannels);
            if (!channels.view().empty()) {
                debug = "+";
                for (char ch : channels.view()) {
                    debug += ch;
                    if (ch == ',') debug += '+';
                }
            }
        }
        entries.put("WINEDEBUG", debug);
        const auto containerEntries = readEntries(env, container);
        Entries shortcutEntries;
        const bool hasShortcut = shortcut != nullptr;
        if (hasShortcut) shortcutEntries = readEntries(env, shortcut);
        entries.overlay(configured(containerEntries, hasShortcut ? &shortcutEntries : nullptr, automaticMesa));
        applyDriver(entries, UtfChars(env, driverDirectory).view(),
                    UtfChars(env, fallbackLibraryPath).view(), freedreno);
        UtfChars topology(env, cpuTopology);
        if (!topology.view().empty()) entries.put("WINE_CPU_TOPOLOGY", topology.view());
        entries.setDefault("WINEESYNC", "1");
        entries.setDefault("WINE_FAST_YIELD", "1");
        return toJava(env, entries);
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
        // JNI has already raised the exception.
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_LaunchEnvironment_nativeGuest(
        JNIEnv* env, jclass, jobjectArray configured, jobjectArray boxPreset, jobjectArray fexPreset,
        jstring root, jstring home, jstring user, jstring wineBin, jstring box64Path,
        jstring sharedMemorySocket, jstring inputDirectory, jobjectArray preloads,
        jboolean arm64, jstring emulator, jstring screen, jstring shortcutArguments,
        jstring renderer, jstring primaryDns, jboolean boxLogs, jboolean printDebug,
        jboolean openWithAndroidBrowser, jboolean shareAndroidClipboard, jboolean systemVulkanFallback,
        jstring ssbs, jstring ssbsPreload, jobject pipelineCache) {
    try {
        Entries entries;
        entries.put("BOX64_NOBANNER", boxLogs && printDebug ? "0" : "1");
        entries.put("BOX64_DYNAREC", "1");
        if (boxLogs) {
            entries.put("BOX64_LOG", "1");
            entries.put("BOX64_DYNAREC_MISSING", "1");
        }
        entries.overlay(readEntries(env, boxPreset));
        entries.put("BOX64_X11GLX", "1");
        entries.put("BOX64_NORCFILES", "1");
        entries.overlay(readEntries(env, fexPreset));
        if (UtfChars(env, renderer).view().find("Mali") != std::string_view::npos) {
            entries.put("BOX64_MMAP32", "0");
        }
        if (!arm64 && entries.get("BOX64_MMAP32") == "1") entries.put("WRAPPER_DISABLE_PLACED", "1");

        const UtfChars rootPath(env, root);
        const auto wrapperCache = rootPath.view() == "/" ? "/usr/var/cache"
                : std::string(rootPath.view()) + "/usr/var/cache";
        const auto dns = primaryDns ? std::string(UtfChars(env, primaryDns).view()) : "8.8.4.4";
        addGuestDefaults(entries, rootPath.view(), UtfChars(env, home).view(), UtfChars(env, user).view(),
                UtfChars(env, wineBin).view(), UtfChars(env, sharedMemorySocket).view(),
                UtfChars(env, inputDirectory).view(), dns, wrapperCache);

        auto overrides = readEntries(env, configured);
        if (openWithAndroidBrowser) overrides.put("WINE_OPEN_WITH_ANDROID_BROWSER", "1");
        if (shareAndroidClipboard) {
            overrides.put("WINE_FROM_ANDROID_CLIPBOARD", "1");
            overrides.put("WINE_TO_ANDROID_CLIPBOARD", "1");
        }
        entries.overlay(overrides);
        entries.erase("MANGOHUD");
        entries.erase("MANGOHUD_CONFIG");
        std::vector<std::string> preloadLibraries;
        for (jsize i = 0, count = env->GetArrayLength(preloads); i < count; ++i) {
            preloadLibraries.push_back(arrayValue(env, preloads, i));
        }
        std::optional<std::string> ssbsText;
        if (ssbs) ssbsText.emplace(UtfChars(env, ssbs).view());
        std::optional<std::string> ssbsPreloadText;
        if (ssbsPreload) ssbsPreloadText.emplace(UtfChars(env, ssbsPreload).view());
        configurePreloads(entries, preloadLibraries, ssbsText ? &*ssbsText : nullptr,
                ssbsPreloadText ? &*ssbsPreloadText : nullptr);
        if (videoOverrideDisabled(entries.get(videoOverride))) entries.erase(videoOverride);
        if (systemVulkanFallback) clearDriverEnvironment(entries);
        configurePipelineCache(env, entries, wrapperCache, pipelineCache);
        removeDisplayX(entries);
        std::string command(entries.get("GUEST_PROGRAM_LAUNCHER_COMMAND"));
        if (!command.empty()) {
            std::ranges::replace(command, ';', ' ');
            command = std::string(trim(command));
        } else {
            command = arm64 ? std::string(UtfChars(env, wineBin).view()) + "/"
                            : std::string(UtfChars(env, box64Path).view()) + " ";
            command += "wine explorer /desktop=shell,";
            command += UtfChars(env, screen).view();
            command += " winhandler.exe ";
            if (shortcutArguments) command += UtfChars(env, shortcutArguments).view();
            else command += "\"wfm.exe\"";

            if (arm64) {
                auto fex = UtfChars(env, emulator).view() == "FEXCore";
                entries.put("HODLL", fex ? "libwow64fex.dll" : "wowbox64.dll");
            }
        }
        return toJava(env, entries, &command);
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_LaunchEnvironment_nativeTranslatorPreset(
        JNIEnv* env, jclass, jstring box64Prefix, jstring id) {
    try {
        UtfChars presetId(env, id);
        auto entries = box64Prefix
                ? winlite::launch::box64Preset(UtfChars(env, box64Prefix).view(), presetId.view())
                : winlite::launch::fexPreset(presetId.view());
        return stringsToJava(env, entries);
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_LaunchEnvironment_nativeClearDriverEnvironment(
        JNIEnv* env, jclass, jobjectArray values) {
    try {
        auto entries = readEntries(env, values);
        clearDriverEnvironment(entries);
        return toJava(env, entries);
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_LaunchEnvironment_splitCommand(JNIEnv* env, jclass, jstring command) {
    try {
        return stringsToJava(env, splitCommand(UtfChars(env, command).view()));
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_winlator_cmod_core_LaunchEnvironment_isVideoOverrideDisabled(JNIEnv* env, jclass, jstring value) {
    try {
        return videoOverrideDisabled(UtfChars(env, value).view());
    } catch (const JniReadError&) {
        return false;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_LaunchEnvironment_ssbs(
        JNIEnv* env, jclass, jboolean supported, jboolean containerEnabled, jstring shortcut) {
    if (!supported) return nullptr;
    try {
        const UtfChars override(env, shortcut);
        const auto value = winlite::launch::ssbsValue(true, containerEnabled, override.view());
        return env->NewStringUTF(value ? value->c_str() : "");
    } catch (const JniReadError&) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_core_LaunchEnvironment_nativeCpuMask(JNIEnv* env, jclass, jstring cpus) {
    if (!cpus) return 0;
    try {
        const auto size = env->GetStringLength(cpus);
        if (size == 0) return 0;
        std::u16string units(static_cast<std::size_t>(size), u'\0');
        env->GetStringRegion(cpus, 0, size, reinterpret_cast<jchar*>(units.data()));
        if (env->ExceptionCheck()) return 0;
        const auto mask = winlite::launch::cpuMask(units);
        if (!mask) {
            if (auto type = env->FindClass("java/lang/NumberFormatException")) {
                env->ThrowNew(type, "Invalid CPU index in affinity list");
            }
            return 0;
        }
        return *mask;
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
    }
    return 0;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_LaunchEnvironment_nativeCpuTopology(
        JNIEnv* env, jclass, jstring cpus, jboolean sync) {
    if (!cpus) return env->NewStringUTF("");
    try {
        UtfChars input(env, cpus);
        return env->NewStringUTF(winlite::launch::cpuTopology(input.view(), sync).c_str());
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_winlator_cmod_core_RuntimeSelection_nativeTranslators(
        JNIEnv* env, jclass, jboolean arm64, jobjectArray container, jobjectArray shortcut) {
    try {
        std::array<std::string, 6> containerValues;
        std::array<std::optional<std::string>, 6> shortcutValues;
        for (int index = 0; index < 6; ++index) {
            containerValues[index] = arrayValue(env, container, index);
            if (shortcut) {
                auto element = static_cast<jstring>(env->GetObjectArrayElement(shortcut, index));
                if (env->ExceptionCheck()) throw JniReadError{};
                if (element) {
                    shortcutValues[index].emplace(UtfChars(env, element).view());
                    env->DeleteLocalRef(element);
                }
            }
        }
        const auto resolved = winlite::runtime::resolveTranslators(arm64, containerValues, shortcutValues);
        return stringsToJava(env, std::vector<std::string>(resolved.begin(), resolved.end()));
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_winlator_cmod_core_RuntimeSelection_nativeInstalledTranslator(
        JNIEnv* env, jclass, jstring entry, jstring version, jobjectArray entries,
        jobjectArray versions, jintArray revisions) {
    try {
        UtfChars requestedEntry(env, entry);
        UtfChars requestedVersion(env, version);
        const auto count = env->GetArrayLength(revisions);
        std::vector<int> codes(count);
        env->GetIntArrayRegion(revisions, 0, count, codes.data());
        if (env->ExceptionCheck()) return -1;
        std::vector<std::string> entryValues(count);
        std::vector<std::string> versionValues(count);
        for (jsize i = 0; i < count; ++i) {
            entryValues[i] = arrayValue(env, entries, i);
            versionValues[i] = arrayValue(env, versions, i);
        }
        return winlite::runtime::installedTranslatorIndex(
                requestedEntry.view(), requestedVersion.view(), entryValues, versionValues, codes);
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
    }
    return -1;
}
