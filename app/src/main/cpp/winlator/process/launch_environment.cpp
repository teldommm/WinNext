#include <jni.h>
#include <algorithm>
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

jobjectArray toJava(JNIEnv* env, const Entries& entries) {
    const auto& items = entries.items();
    auto type = env->FindClass("java/lang/String");
    if (!type) return nullptr;
    auto result = env->NewObjectArray(static_cast<jsize>(items.size()), type, nullptr);
    env->DeleteLocalRef(type);
    if (!result) return nullptr;
    jsize i = 0;
    for (const auto& [name, value] : items) {
        auto entry = env->NewStringUTF((name + '=' + value).c_str());
        if (!entry) return nullptr;
        env->SetObjectArrayElement(result, i++, entry);
        env->DeleteLocalRef(entry);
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
        jboolean automaticMesa, jobjectArray overrides, jstring driverDirectory,
        jstring fallbackLibraryPath, jboolean freedreno, jstring cpuTopology) {
    try {
        auto entries = readEntries(env, base);
        entries.overlay(configured(env, container, shortcut, automaticMesa));
        applyDriver(entries, UtfChars(env, driverDirectory).view(),
                    UtfChars(env, fallbackLibraryPath).view(), freedreno);
        UtfChars topology(env, cpuTopology);
        if (!topology.view().empty()) entries.put("WINE_CPU_TOPOLOGY", topology.view());
        entries.setDefault("WINEESYNC", "1");
        entries.setDefault("WINE_FAST_YIELD", "1");
        entries.overlay(readEntries(env, overrides));
        return toJava(env, entries);
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
        // JNI has already raised the exception.
    }
    return nullptr;
}
