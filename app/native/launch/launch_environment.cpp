#include <jni.h>
#include <algorithm>
#include <array>
#include <new>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

namespace {
class Entries {
    std::vector<std::pair<std::string, std::string>> values;

    auto find(std::string_view name) {
        return std::ranges::find_if(values, [name](const auto& entry) {
            return entry.first == name;
        });
    }

public:
    const auto& items() const { return values; }

    std::string_view get(std::string_view name) {
        auto entry = find(name);
        return entry == values.end() ? std::string_view{} : std::string_view(entry->second);
    }

    void put(std::string_view name, std::string_view value) {
        auto entry = find(name);
        if (entry == values.end()) values.emplace_back(name, value);
        else entry->second = value;
    }

    void setDefault(std::string_view name, std::string_view value) {
        if (find(name) == values.end()) values.emplace_back(name, value);
    }

    void erase(std::string_view name) {
        auto entry = find(name);
        if (entry != values.end()) values.erase(entry);
    }

    void overlay(const Entries& source) {
        for (const auto& [name, value] : source.values) put(name, value);
    }
};

// Java's modified UTF-8 round-trips the original UTF-16 code units, including NUL.
struct JniReadError {};

class UtfChars {
    JNIEnv* env;
    jstring value;
    const char* chars;

public:
    UtfChars(JNIEnv* env, jstring value)
        : env(env), value(value), chars(env->GetStringUTFChars(value, nullptr)) {
        if (!chars) throw JniReadError{};
    }
    UtfChars(const UtfChars&) = delete;
    UtfChars& operator=(const UtfChars&) = delete;
    ~UtfChars() { env->ReleaseStringUTFChars(value, chars); }
    std::string_view view() const { return chars; }
};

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

Entries configured(JNIEnv* env, jobjectArray container, jobjectArray shortcut, bool automaticMesa) {
    // A present shortcut list replaces the whole container list, including when it is empty.
    auto entries = readEntries(env, shortcut ? shortcut : container);
    if (automaticMesa && entries.get("MESA_GL_VERSION_OVERRIDE") == "3.3") {
        entries.erase("MESA_GL_VERSION_OVERRIDE");
    }
    return entries;
}

void applyDriver(Entries& entries, std::string_view driverDirectory,
                 std::string_view fallbackLibraryPath, bool freedreno) {
    auto libraryPath = entries.get("LD_LIBRARY_PATH");
    std::string fullPath(driverDirectory);
    fullPath += ':';
    fullPath += libraryPath.empty() ? fallbackLibraryPath : libraryPath;
    entries.put("LD_LIBRARY_PATH", fullPath);

    if (freedreno) entries.erase("GALLIUM_DRIVER");
    else entries.put("GALLIUM_DRIVER", "zink");
    entries.put("MESA_LOADER_DRIVER_OVERRIDE", freedreno ? "kgsl" : "zink");

    if (freedreno) {
        entries.erase("ZINK_DESCRIPTORS");
        entries.erase("ZINK_DEBUG");
        entries.erase("ZINK_INLINE_UNIFORMS");
        entries.setDefault("FD_MESA_DEBUG", "hiprio");
        entries.setDefault("vblank_mode", "0");
    } else {
        entries.setDefault("ZINK_DESCRIPTORS", "lazy");
        entries.setDefault("ZINK_DEBUG", "compact");
    }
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

std::string_view trim(std::string_view text) {
    while (!text.empty() && static_cast<unsigned char>(text.front()) <= ' ') text.remove_prefix(1);
    while (!text.empty() && static_cast<unsigned char>(text.back()) <= ' ') text.remove_suffix(1);
    return text;
}

std::string asciiLower(std::string_view text) {
    std::string result(text);
    for (char& ch : result) {
        if (ch >= 'A' && ch <= 'Z') ch += 'a' - 'A';
    }
    return result;
}

const char* emulator32(bool arm64, std::string_view selection) {
    if (!arm64) return "Box64";
    return asciiLower(trim(selection)) == "fexcore" ? "FEXCore" : "WOWBox64";
}

void removeDisplayX(Entries& entries) {
    auto layers = entries.get("VK_INSTANCE_LAYERS");
    std::string filtered;
    while (!layers.empty()) {
        auto separator = layers.find(':');
        auto layer = layers.substr(0, separator);
        if (!layer.empty() && layer != "VK_LAYER_DISPLAYX_display_x") {
            if (!filtered.empty()) filtered += ':';
            filtered += layer;
        }
        if (separator == layers.npos) break;
        layers.remove_prefix(separator + 1);
    }
    if (filtered.empty()) entries.erase("VK_INSTANCE_LAYERS");
    else entries.put("VK_INSTANCE_LAYERS", filtered);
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
        return toJava(env, configured(env, container, shortcut, automaticMesa));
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
        entries.overlay(configured(env, container, shortcut, automaticMesa));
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
        JNIEnv* env, jclass, jobjectArray base, jstring wineBin, jstring box64Path,
        jboolean arm64, jstring emulator, jstring screen, jstring shortcutArguments) {
    try {
        auto entries = readEntries(env, base);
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
Java_com_winlator_cmod_core_RuntimeSelection_nativeTranslators(
        JNIEnv* env, jclass, jboolean arm64, jobjectArray container, jobjectArray shortcut) {
    try {
        auto selected = [&](jsize index) {
            return arrayValue(env, shortcut, index, arrayValue(env, container, index));
        };
        auto saved64 = arrayValue(env, container, 1);
        auto override64 = arrayValue(env, shortcut, 1);
        if (!trim(override64).empty()) saved64 = trim(override64);
        std::array<std::string, 7> values{
            emulator32(arm64, selected(0)),
            asciiLower(trim(saved64)) == "box64ec" ? "Box64EC" : "FEXCore",
            saved64.empty() ? "0" : "1",
            selected(2), selected(3), selected(4), selected(5)
        };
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
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
    }
    return nullptr;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_RuntimeSelection_nativeEmulator32(
        JNIEnv* env, jclass, jboolean arm64, jstring selection) {
    try {
        return env->NewStringUTF(emulator32(arm64, UtfChars(env, selection).view()));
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
        std::vector<jint> codes(count);
        env->GetIntArrayRegion(revisions, 0, count, codes.data());
        if (env->ExceptionCheck()) return -1;

        jint best = -1;
        for (jsize i = 0; i < count; ++i) {
            if (arrayValue(env, entries, i) == requestedEntry.view()) return i;
            if (arrayValue(env, versions, i) == requestedVersion.view() &&
                    (best < 0 || codes[i] > codes[best])) best = i;
        }
        return best;
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
    }
    return -1;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_RuntimeSelection_compatibleWrapper(
        JNIEnv* env, jclass, jboolean arm64, jstring selected, jstring container, jstring fallback) {
    if (arm64) return selected;
    try {
        if (asciiLower(UtfChars(env, selected).view()).find("arm64ec") == std::string::npos) return selected;
        UtfChars configured(env, container);
        return configured.view().empty() || asciiLower(configured.view()).find("arm64ec") != std::string::npos
                ? fallback : container;
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
    }
    return nullptr;
}
