#include <jni.h>
#include <algorithm>
#include <array>
#include <limits>
#include <new>
#include <string>
#include <string_view>
#include <utility>
#include <vector>
#include "translator_presets.h"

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

    static const char* read(JNIEnv* env, jstring value) {
        if (value) return env->GetStringUTFChars(value, nullptr);
        if (auto type = env->FindClass("java/lang/NullPointerException")) {
            env->ThrowNew(type, "Missing launch string");
        }
        return nullptr;
    }

public:
    UtfChars(JNIEnv* env, jstring value)
        : env(env), value(value), chars(read(env, value)) {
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

constexpr std::string_view videoOverride = "WINE_DO_NOT_CREATE_DXGI_DEVICE_MANAGER";

bool videoOverrideDisabled(std::string_view value) {
    // Modified UTF-8 represents the UTF-16 NUL trimmed by String.trim() as two bytes.
    constexpr std::string_view encodedNul = "\xc0\x80";
    value = trim(value);
    while (value.starts_with(encodedNul)) value = trim(value.substr(encodedNul.size()));
    while (value.ends_with(encodedNul)) value = trim(value.substr(0, value.size() - encodedNul.size()));
    return value.empty() || value == "0";
}

void clearDriverEnvironment(Entries& entries) {
    for (auto key : {"ADRENOTOOLS_DRIVER_PATH", "ADRENOTOOLS_HOOKS_PATH", "ADRENOTOOLS_DRIVER_NAME",
                     "ADRENOTOOLS_REDIRECT_DIR", "ADRENOTOOLS_DRIVER_FILE_REDIRECT"}) {
        entries.erase(key);
    }
}

void addGuestDefaults(Entries& entries, std::string_view root, std::string_view home,
                      std::string_view user, std::string_view wineBin, std::string_view sharedMemorySocket,
                      std::string_view inputDirectory, std::string_view dns, std::string_view wrapperCache) {
    const auto usr = std::string(root) + "/usr";
    entries.put("HOME", home);
    entries.put("USER", user);
    entries.put("TMPDIR", usr + "/tmp");
    entries.put("XDG_DATA_DIRS", usr + "/share");
    entries.put("LD_LIBRARY_PATH", usr + "/lib:/system/lib64");
    entries.put("XDG_CONFIG_DIRS", usr + "/etc/xdg");
    entries.put("GST_PLUGIN_PATH", usr + "/lib/gstreamer-1.0");
    entries.put("FONTCONFIG_PATH", usr + "/etc/fonts");
    entries.put("VK_LAYER_PATH", usr + "/share/vulkan/implicit_layer.d:" + usr + "/share/vulkan/explicit_layer.d");
    entries.put("WRAPPER_LAYER_PATH", usr + "/lib");
    entries.put("WRAPPER_CACHE_PATH", wrapperCache);
    entries.put("WRAPPER_PIPELINE_CACHE_REQUEST", std::string(wrapperCache) + "/pipeline_cache.request");
    entries.put("WINE_NO_DUPLICATE_EXPLORER", "1");
    entries.put("PREFIX", usr);
    entries.put("DISPLAY", ":0");
    entries.put("WINE_DISABLE_FULLSCREEN_HACK", "1");
    entries.put("GST_PLUGIN_FEATURE_RANK", "ximagesink:3000");
    entries.put("ALSA_CONFIG_PATH", usr + "/share/alsa/alsa.conf:" + usr + "/etc/alsa/conf.d/android_alsa.conf");
    entries.put("ALSA_PLUGIN_DIR", usr + "/lib/alsa-lib");
    entries.put("OPENSSL_CONF", usr + "/etc/tls/openssl.cnf");
    entries.put("SSL_CERT_FILE", usr + "/etc/tls/cert.pem");
    entries.put("SSL_CERT_DIR", usr + "/etc/tls/certs");
    entries.put("WINE_X11FORCEGLX", "1");
    entries.put("WINE_GST_NO_GL", "1");
    entries.put("SteamGameId", "0");
    entries.put("PROTON_AUDIO_CONVERT", "0");
    entries.put("PROTON_VIDEO_CONVERT", "0");
    entries.put("PROTON_DEMUX", "0");
    entries.put("PATH", std::string(wineBin) + ':' + usr + "/bin");
    entries.put("ANDROID_SYSVSHM_SERVER", sharedMemorySocket);
    entries.put("ANDROID_RESOLV_DNS", dns);
    entries.put("WINE_NEW_NDIS", "1");
    entries.put("FAKE_EVDEV_DIR", inputDirectory);
    entries.put("FAKE_EVDEV_VIBRATION", "1");
}

std::string_view fileName(std::string_view path) {
    while (!path.empty() && path.back() == '/') path.remove_suffix(1);
    return path.substr(path.find_last_of('/') + 1);
}

void configurePreloads(JNIEnv* env, Entries& entries, jobjectArray libraries, jstring ssbs, jstring ssbsPreload) {
    std::vector<std::string> ordered;
    const auto append = [&](std::string_view library) {
        if (std::ranges::find(ordered, library) == ordered.end()) ordered.emplace_back(library);
    };
    const auto appendList = [&](std::string_view list) {
        constexpr std::string_view delimiters = ": \t\r\n\v\f";
        while (!list.empty()) {
            const auto end = list.find_first_of(delimiters);
            const auto library = list.substr(0, end);
            if (!library.empty() && (!ssbs || fileName(library) != "libssbs.so")) append(library);
            if (end == list.npos) break;
            list.remove_prefix(end + 1);
        }
    };

    for (jsize i = 0, count = env->GetArrayLength(libraries); i < count; ++i) {
        appendList(arrayValue(env, libraries, i));
    }
    appendList(entries.get("LD_PRELOAD"));
    if (ssbs) entries.put("WINE_FORCE_SSBS", UtfChars(env, ssbs).view());
    if (ssbsPreload) append(UtfChars(env, ssbsPreload).view());
    if (ordered.empty()) {
        entries.erase("LD_PRELOAD");
        return;
    }
    std::string joined;
    for (const auto& library : ordered) {
        if (!joined.empty()) joined += ':';
        joined += library;
    }
    entries.put("LD_PRELOAD", joined);
}

void configurePipelineCache(JNIEnv* env, Entries& entries, std::string_view wrapperCache, jobject cacheDirectory) {
    if (!entries.get("WRAPPER_PIPELINE_CACHE_PATH").empty() ||
            entries.get("WRAPPER_CACHE_PATH") != wrapperCache) return;

    auto supplier = env->FindClass("java/util/function/Supplier");
    if (!supplier) throw JniReadError{};
    auto get = env->GetMethodID(supplier, "get", "()Ljava/lang/Object;");
    env->DeleteLocalRef(supplier);
    if (!get) throw JniReadError{};

    auto result = static_cast<jstring>(env->CallObjectMethod(cacheDirectory, get));
    if (env->ExceptionCheck()) throw JniReadError{};
    if (!result) {
        entries.put("WRAPPER_PIPELINE_CACHE", "0");
        return;
    }
    entries.put("WRAPPER_PIPELINE_CACHE_PATH", UtfChars(env, result).view());
    env->DeleteLocalRef(result);
}

std::vector<std::string> splitCommand(std::string_view command) {
    std::vector<std::string> arguments;
    std::string argument;
    bool quoted = false;
    const auto emit = [&] {
        arguments.push_back(std::move(argument));
        argument.clear();
    };
    // The guest command format retains literal quotes and supports an escaped space outside quotes.
    for (size_t i = 0; i < command.size(); ++i) {
        const char ch = command[i];
        if (ch == '"') {
            argument += ch;
            if (quoted) emit();
            quoted = !quoted;
        } else if (quoted) {
            argument += ch;
        } else if (ch == ' ') {
            if (!argument.empty()) emit();
        } else if (ch == '\\' && i + 1 < command.size() && command[i + 1] == ' ') {
            argument += ' ';
            ++i;
        } else {
            argument += ch;
            if (i + 1 == command.size()) emit();
        }
    }
    return arguments;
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

int decimalDigit(JNIEnv* env, jchar unit) {
    if (unit <= 127) return unit >= '0' && unit <= '9' ? unit - '0' : -1;
    auto character = env->FindClass("java/lang/Character");
    if (!character) throw JniReadError{};
    auto digit = env->GetStaticMethodID(character, "digit", "(CI)I");
    if (!digit) throw JniReadError{};
    auto value = env->CallStaticIntMethod(character, digit, unit, static_cast<jint>(10));
    env->DeleteLocalRef(character);
    if (env->ExceptionCheck()) throw JniReadError{};
    return value;
}

bool addCpuToMask(JNIEnv* env, const jchar* begin, const jchar* end, jint& mask) {
    if (begin == end) return false;
    const bool negative = *begin == '-';
    if (negative || *begin == '+') ++begin;
    if (begin == end) return false;

    int number = 0;
    for (auto current = begin; current != end; ++current) {
        const auto digit = decimalDigit(env, *current);
        if (digit < 0) return false;
        number = number * 10 + digit;
        if (number > (negative ? 128 : 127)) return false;
    }
    // The existing CPU mask saturates values above bit 30 before narrowing to the client mask.
    if (!negative || number == 0) {
        mask |= number >= 31 ? std::numeric_limits<jint>::max() : 1 << number;
    }
    return true;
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
        configurePreloads(env, entries, preloads, ssbs, ssbsPreload);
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
        const bool enabled = override.view() == "1" || (override.view() != "0" && containerEnabled);
        return env->NewStringUTF(enabled ? "1" : "0");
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
        std::vector<jchar> units(size);
        env->GetStringRegion(cpus, 0, size, units.data());
        if (env->ExceptionCheck()) return 0;

        while (!units.empty() && units.back() == ',') units.pop_back();
        jint mask = 0;
        for (auto begin = units.data(), end = begin + units.size(); begin != end;) {
            auto comma = std::find(begin, end, ',');
            if (!addCpuToMask(env, begin, comma, mask)) {
                if (auto type = env->FindClass("java/lang/NumberFormatException")) {
                    env->ThrowNew(type, "Invalid CPU index in affinity list");
                }
                return 0;
            }
            begin = comma == end ? end : comma + 1;
        }
        return mask;
    } catch (const std::bad_alloc&) {
        outOfMemory(env);
    } catch (const JniReadError&) {
    }
    return 0;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_winlator_cmod_core_LaunchEnvironment_nativeCpuTopology(
        JNIEnv* env, jclass, jstring cpus, jboolean sync) {
    if (!sync || !cpus) return env->NewStringUTF("");
    try {
        UtfChars input(env, cpus);
        const auto list = input.view();
        if (list.empty()) return env->NewStringUTF("");
        const auto lastCpu = list.find_last_not_of(',');
        const auto count = lastCpu == list.npos ? 0 : 1 + std::ranges::count(list.substr(0, lastCpu + 1), ',');
        return env->NewStringUTF((std::to_string(count) + ':' + std::string(list)).c_str());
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
