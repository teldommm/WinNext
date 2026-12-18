#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <winsock2.h>
#include <windows.h>
#include <cstring>
#include <string_view>
#include "slot_view.h"

#if defined(__aarch64__) || defined(__arm64ec__)
 // The ARM64X views share a TLS directory. Keep the CRT's native TLS callbacks out.
extern "C" const PIMAGE_TLS_CALLBACK __dyn_tls_init_callback = nullptr;
#endif

namespace {
using namespace xinput;
using namespace layout;

struct State { uint32_t packet; Pad pad; };
struct Capabilities { uint8_t type, subtype; uint16_t flags; Pad pad; Motors motors; };
struct CapabilitiesEx { Capabilities caps; uint16_t vendor, product, version, reserved; uint32_t extra; };
struct Battery { uint8_t type, level; };
static_assert(sizeof(State) == 16 && sizeof(Motors) == 4 && sizeof(Capabilities) == 20 &&
              sizeof(CapabilitiesEx) == 32 && sizeof(Battery) == 2 && sizeof(GUID) == 16);
constexpr Capabilities PadCaps{1, 1, 0, {0xf3ff, 255, 255, -64, -64, -64, -64}, {65535, 65535}};
constexpr DWORD AnyUser = 0xff;

template<class T>
void store(T* target, const T& value) {
    std::memcpy(target, &value, sizeof(value));
}

template<class T>
struct HeapBuffer {
    T* data;
    explicit HeapBuffer(T* ptr = nullptr) : data(ptr) {}
    ~HeapBuffer() { if (data) HeapFree(GetProcessHeap(), 0, data); }
    HeapBuffer(const HeapBuffer&) = delete;
    HeapBuffer& operator=(const HeapBuffer&) = delete;
    T* release() { auto* ptr = data; data = nullptr; return ptr; }
};

template<class T>
T* allocate(size_t count) {
    return static_cast<T*>(HeapAlloc(GetProcessHeap(), 0, count * sizeof(T)));
}

wchar_t* environment(const wchar_t* name) {
    const auto length = GetEnvironmentVariableW(name, nullptr, 0);
    if (!length) return nullptr;
    HeapBuffer<wchar_t> text(allocate<wchar_t>(length));
    if (!text.data) return nullptr;
    const auto got = GetEnvironmentVariableW(name, text.data, length);
    return got && got < length ? text.release() : nullptr;
}

using WineLog = int (__cdecl*)(const char*);
enum class LogSink { Off, Wine, Stderr, Debugger };
LogSink logSink{};
WineLog wineLog{};
void logLine(const char* line) {
    switch (logSink) {
    case LogSink::Off: break;
    case LogSink::Wine: wineLog(line); break;
    case LogSink::Debugger: OutputDebugStringA(line); break;
    case LogSink::Stderr: {
        const auto err = GetStdHandle(STD_ERROR_HANDLE);
        if (!err || err == INVALID_HANDLE_VALUE) OutputDebugStringA(line);
        else {
            DWORD written;
            WriteFile(err, line, DWORD(std::strlen(line)), &written, nullptr);
        }
        break;
    }
    }
}

enum class PathMode { Auto, Wine, Unix, Z };
using WineDos = wchar_t* (__cdecl*)(const char*);
PathMode pathMode{};
WineDos wineDos{};
char* paths[Slots]{};
uint16_t port = RumblePort;
INIT_ONCE configOnce = INIT_ONCE_STATIC_INIT;
INIT_ONCE netOnce = INIT_ONCE_STATIC_INIT;
SOCKET udp = INVALID_SOCKET;
sockaddr_in destination{};
std::atomic<bool> enabled{true};

std::wstring_view trim(std::wstring_view text) {
    constexpr std::wstring_view spaces = L" \t\r\n";
    const auto first = text.find_first_not_of(spaces);
    return first == text.npos ? std::wstring_view{} :
            std::wstring_view(text.data() + first, text.find_last_not_of(spaces) - first + 1);
}

void configurePath(std::wstring_view entry) {
    const auto equals = entry.find(L'=');
    if (equals == entry.npos) return;
    const auto key = trim({entry.data(), equals});
    const auto path = trim({entry.data() + equals + 1, entry.size() - equals - 1});
    if (key.size() != 1 || key.front() < L'0' || key.front() > L'3' || path.empty()) return;
    auto& target = paths[key.front() - L'0'];
    if (target) return;
    const auto length = int(path.size());
    const auto bytes = WideCharToMultiByte(CP_UTF8, 0, path.data(), length, nullptr, 0, nullptr, nullptr);
    if (bytes <= 0) return;
    HeapBuffer<char> utf8(allocate<char>(size_t(bytes) + 1));
    if (!utf8.data || WideCharToMultiByte(CP_UTF8, 0, path.data(), length,
                                         utf8.data, bytes, nullptr, nullptr) != bytes) return;
    utf8.data[bytes] = '\0';
    target = utf8.release();
}

BOOL CALLBACK configure(PINIT_ONCE, PVOID, PVOID*) {
    HeapBuffer<wchar_t> mode(environment(L"XINPUT_BRIDGE_PATHMODE"));
    if (mode.data) {
        if (!lstrcmpiW(mode.data, L"wine")) pathMode = PathMode::Wine;
        else if (!lstrcmpiW(mode.data, L"unix")) pathMode = PathMode::Unix;
        else if (!lstrcmpiW(mode.data, L"z")) pathMode = PathMode::Z;
    }
    HeapBuffer<wchar_t> portText(environment(L"XINPUT_BRIDGE_RUMBLE_PORT"));
    if (portText.data) port = parsePort(portText.data);
    if (const auto kernel = GetModuleHandleW(L"kernel32.dll"))
        wineDos = std::bit_cast<WineDos>(GetProcAddress(kernel, "wine_get_dos_file_name"));

    HeapBuffer<wchar_t> slotText(environment(L"XINPUT_BRIDGE_SLOTS"));
    if (slotText.data) {
        std::wstring_view entries(slotText.data);
        while (!entries.empty()) {
            const auto delimiter = entries.find(L';');
            configurePath({entries.data(), std::min(delimiter, entries.size())});
            if (delimiter == entries.npos) break;
            entries.remove_prefix(delimiter + 1);
        }
    }
    return TRUE;
}

BOOL CALLBACK configureNetwork(PINIT_ONCE, PVOID, PVOID*) {
    WSADATA data{};
    if (WSAStartup(MAKEWORD(2, 2), &data)) return TRUE;
    udp = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
    if (udp != INVALID_SOCKET) {
        u_long nonBlocking = 1;
        if (ioctlsocket(udp, FIONBIO, &nonBlocking) == SOCKET_ERROR) {
            closesocket(udp);
            udp = INVALID_SOCKET;
            return TRUE;
        }
        destination.sin_family = AF_INET;
        destination.sin_port = htons(port);
        destination.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    }
    return TRUE;
}

wchar_t* dosPath(const char* path, PathMode mode) {
    if (mode == PathMode::Wine) return wineDos ? wineDos(path) : nullptr;
    const std::wstring_view prefix = mode == PathMode::Unix ? L"\\\\?\\unix" : L"Z:";
    const auto length = MultiByteToWideChar(CP_UTF8, 0, path, -1, nullptr, 0);
    if (length <= 0) return nullptr;
    HeapBuffer<wchar_t> result(allocate<wchar_t>(prefix.size() + length));
    if (!result.data) return nullptr;
    std::memcpy(result.data, prefix.data(), prefix.size() * sizeof(wchar_t));
    auto* tail = result.data + prefix.size();
    if (!MultiByteToWideChar(CP_UTF8, 0, path, -1, tail, length)) return nullptr;
    for (; *tail; ++tail) if (*tail == L'/') *tail = L'\\';
    return result.release();
}

enum class MapResult { Missing, Invalid, Live };

MapResult mapFile(const wchar_t* path, unsigned index, SlotView& result) {
    const auto file = CreateFileW(path, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE,
                                  nullptr, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr);
    if (file == INVALID_HANDLE_VALUE) return MapResult::Missing;
    LARGE_INTEGER size{};
    if (!GetFileSizeEx(file, &size) || size.QuadPart < FileBytes) {
        CloseHandle(file);
        return MapResult::Invalid;
    }
    const auto section = CreateFileMappingW(file, nullptr, PAGE_READONLY, 0, FileBytes, nullptr);
    CloseHandle(file);
    if (!section) return MapResult::Missing;
    const SlotView view{static_cast<const uint32_t*>(MapViewOfFile(section, FILE_MAP_READ, 0, 0, FileBytes))};
    CloseHandle(section);
    if (!view.words) return MapResult::Missing;
    if (!view.valid(index) || view.retired()) {
        UnmapViewOfFile(view.words);
        return MapResult::Invalid;
    }
    result = view;
    return MapResult::Live;
}

struct Slot {
    SRWLOCK lock = SRWLOCK_INIT;
    SlotView view{};
    uint64_t nextOpen{};
    Snapshot last{};
    Counts seen{};
    uint32_t packet{}, publication{};
    uint16_t taps{};
    bool haveLast{}, haveSeen{}, havePacket{}, missingLogged{};
    std::atomic<uint32_t> guideCancel{};
    KeyReader keys{};
    Rumble rumble{};

    void closeView() {
        if (!view.words) return;
        UnmapViewOfFile(view.words);
        view = {};
        haveLast = haveSeen = havePacket = false;
        keys = {};
        rumble.wanted = {};
    }

    bool open(unsigned index) {
        constexpr PathMode order[]{PathMode::Wine, PathMode::Unix, PathMode::Z};
        for (auto mode : order) {
            if (pathMode != PathMode::Auto && mode != pathMode) continue;
            HeapBuffer<wchar_t> path(dosPath(paths[index], mode));
            if (!path.data) continue;
            const auto result = mapFile(path.data, index, view);
            if (result == MapResult::Invalid) break;
            if (result == MapResult::Live) {
                missingLogged = false;
                char message[] = "Direct-XInput-Bridge: slot 0 attached\n";
                message[21] = char('0' + index);
                logLine(message);
                return true;
            }
        }
        if (!missingLogged) {
            char message[] = "Direct-XInput-Bridge: slot 0 unavailable; retrying once a second\n";
            message[21] = char('0' + index);
            logLine(message);
            missingLogged = true;
        }
        return false;
    }

    bool read(unsigned index, Snapshot& snapshot) {
        if (!paths[index]) return false;
        if (view.words && view.retired()) closeView();
        if (!view.words) {
            const auto now = GetTickCount64();
            if (now < nextOpen) return false;
            nextOpen = now + 1000;
            if (!open(index)) return false;
        }
        if (view.snapshot(snapshot)) {
            if (haveLast && last[Unplugs] != snapshot[Unplugs]) {
                haveSeen = false;
                keys = {};
                rumble.wanted = {};
            }
            last = snapshot;
            haveLast = true;
        } else if (haveLast) {
            snapshot = last;
        } else {
            return false;
        }
        return (snapshot[Flags] & Connected) != 0;
    }

    void flushRumble(unsigned index) {
        const auto now = GetTickCount64();
        const auto next = rumble.due(enabled.load(std::memory_order_acquire), now);
        if (!next) return;
        InitOnceExecuteOnce(&netOnce, configureNetwork, nullptr, nullptr);
        if (udp == INVALID_SOCKET) return;
        const auto packet = rumblePacket(uint8_t(index), *next);
        if (sendto(udp, reinterpret_cast<const char*>(packet.data()), int(packet.size()), 0,
                   reinterpret_cast<const sockaddr*>(&destination), sizeof(destination)) == int(packet.size())) {
            rumble.sent = *next;
            rumble.sentAt = now;
            rumble.sentValid = true;
        }
    }
};

Slot slots[Slots]{};
class SlotLock {
    SRWLOCK& lock;
public:
    explicit SlotLock(Slot& slot) : lock(slot.lock) { AcquireSRWLockExclusive(&lock); }
    ~SlotLock() { ReleaseSRWLockExclusive(&lock); }
    SlotLock(const SlotLock&) = delete;
    SlotLock& operator=(const SlotLock&) = delete;
};

void initialize() { InitOnceExecuteOnce(&configOnce, configure, nullptr, nullptr); }

bool connected(unsigned index) {
    initialize();
    auto& slot = slots[index];
    SlotLock guard(slot);
    Snapshot snapshot;
    return slot.read(index, snapshot);
}

DWORD getState(unsigned index, State* out, bool guide) {
    if (index >= Slots || !out) return ERROR_BAD_ARGUMENTS;
    initialize();
    auto& slot = slots[index];
    SlotLock guard(slot);
    Snapshot snapshot;
    if (!slot.read(index, snapshot)) {
        slot.haveSeen = false;
        slot.rumble.wanted = {};
        slot.flushRumble(index);
        return ERROR_DEVICE_NOT_CONNECTED;
    }
    const auto taps = slot.haveSeen ? missedTaps(snapshot, slot.seen) : uint16_t(0);
    std::copy_n(snapshot.begin() + Buttons, slot.seen.size(), slot.seen.begin());
    slot.haveSeen = true;
    const auto pad = enabled.load(std::memory_order_acquire) ?
            mapPad(snapshot, pressed(snapshot) | taps, guide) : Pad{};
    if (!slot.havePacket || slot.publication != snapshot[Publication] || slot.taps != taps) {
        ++slot.packet;
        slot.publication = snapshot[Publication];
        slot.taps = taps;
        slot.havePacket = true;
    }
    store(out, State{slot.packet, pad});
    slot.flushRumble(index);
    return ERROR_SUCCESS;
}

DWORD getKey(unsigned index, Keystroke* out) {
    auto& slot = slots[index];
    SlotLock guard(slot);
    Snapshot snapshot;
    if (!slot.read(index, snapshot)) {
        slot.keys = {};
        return ERROR_DEVICE_NOT_CONNECTED;
    }
    const auto pad = enabled.load(std::memory_order_acquire) ? mapPad(snapshot, pressed(snapshot), false) : Pad{};
    if (const auto event = slot.keys.next(pad, uint8_t(index))) {
        store(out, *event);
        return ERROR_SUCCESS;
    }
    return ERROR_EMPTY;
}
}

extern "C" {
DWORD WINAPI XInputGetState(DWORD index, State* state) { return getState(index, state, false); }
DWORD WINAPI XInputGetStateEx(DWORD index, State* state) { return getState(index, state, true); }

DWORD WINAPI XInputSetState(DWORD index, const Motors* vibration) {
    if (index >= Slots || !vibration) return ERROR_BAD_ARGUMENTS;
    initialize();
    auto& slot = slots[index];
    SlotLock guard(slot);
    Snapshot snapshot;
    const bool live = slot.read(index, snapshot);
    slot.rumble.wanted = {};
    if (live) std::memcpy(&slot.rumble.wanted, vibration, sizeof(Motors));
    slot.flushRumble(index);
    return live ? ERROR_SUCCESS : ERROR_DEVICE_NOT_CONNECTED;
}

void WINAPI XInputEnable(BOOL enable) {
    initialize();
    enabled.store(enable != FALSE, std::memory_order_release);
    for (unsigned index = 0; index < Slots; ++index) {
        auto& slot = slots[index];
        SlotLock guard(slot);
        slot.flushRumble(index);
    }
}

DWORD WINAPI XInputGetCapabilities(DWORD index, DWORD flags, Capabilities* out) {
    if (index >= Slots || (flags & ~1u) || !out) return ERROR_BAD_ARGUMENTS;
    if (!connected(index)) return ERROR_DEVICE_NOT_CONNECTED;
    store(out, PadCaps);
    return ERROR_SUCCESS;
}

DWORD WINAPI XInputGetCapabilitiesEx(DWORD reserved, DWORD index, DWORD flags, CapabilitiesEx* out) {
    if (reserved != 1 || index >= Slots || (flags & ~1u) || !out) return ERROR_BAD_ARGUMENTS;
    if (!connected(index)) return ERROR_DEVICE_NOT_CONNECTED;
    store(out, CapabilitiesEx{PadCaps, 0x045e, 0x028e, 0x0114, 0, 0});
    return ERROR_SUCCESS;
}

DWORD WINAPI XInputGetBatteryInformation(DWORD index, BYTE device, Battery* out) {
    if (index >= Slots || device > 1 || !out) return ERROR_BAD_ARGUMENTS;
    if (!connected(index)) return ERROR_DEVICE_NOT_CONNECTED;
    store(out, device == 0 ? Battery{1, 3} : Battery{0, 0});
    return ERROR_SUCCESS;
}

DWORD WINAPI XInputGetDSoundAudioDeviceGuids(DWORD index, GUID* render, GUID* capture) {
    if (index >= Slots || !render || !capture) return ERROR_BAD_ARGUMENTS;
    if (!connected(index)) return ERROR_DEVICE_NOT_CONNECTED;
    store(render, GUID{});
    store(capture, GUID{});
    return ERROR_SUCCESS;
}

DWORD WINAPI XInputGetAudioDeviceIds(DWORD index, wchar_t* render, UINT* renderCount,
                                   wchar_t* capture, UINT* captureCount) {
    if (index >= Slots) return ERROR_BAD_ARGUMENTS;
    if (!connected(index)) return ERROR_DEVICE_NOT_CONNECTED;
    const auto clear = [](wchar_t* id, UINT* count) {
        if (!count) return;
        UINT capacity;
        std::memcpy(&capacity, count, sizeof(capacity));
        if (capacity && id) store(id, wchar_t(0));
        store(count, UINT(0));
    };
    clear(render, renderCount);
    clear(capture, captureCount);
    return ERROR_SUCCESS;
}

DWORD WINAPI XInputGetKeystroke(DWORD index, DWORD, Keystroke* out) {
    if (!out || (index >= Slots && index != AnyUser)) return ERROR_BAD_ARGUMENTS;
    initialize();
    if (index != AnyUser) return getKey(index, out);
    DWORD result = ERROR_DEVICE_NOT_CONNECTED;
    for (unsigned slot = 0; slot < Slots; ++slot) {
        const auto status = getKey(slot, out);
        if (status == ERROR_SUCCESS) return status;
        if (status == ERROR_EMPTY) result = status;
    }
    return result;
}

DWORD WINAPI XInputWaitForGuideButton(DWORD index, DWORD flags, void*) {
    if (index >= Slots) return ERROR_BAD_ARGUMENTS;
    if (flags) return ERROR_NOT_SUPPORTED;
    initialize();
    auto& slot = slots[index];
    const auto generation = slot.guideCancel.load(std::memory_order_acquire);
    for (;;) {
        {
            SlotLock guard(slot);
            Snapshot snapshot;
            if (!slot.read(index, snapshot)) return ERROR_DEVICE_NOT_CONNECTED;
            if (pressed(snapshot) & (1u << GuideIndex)) return ERROR_SUCCESS;
        }
        if (generation != slot.guideCancel.load(std::memory_order_acquire)) return ERROR_SUCCESS;
        Sleep(8);
    }
}

DWORD WINAPI XInputCancelGuideButtonWait(DWORD index) {
    if (index >= Slots) return ERROR_BAD_ARGUMENTS;
    slots[index].guideCancel.fetch_add(1, std::memory_order_acq_rel);
    return ERROR_SUCCESS;
}

DWORD WINAPI XInputPowerOffController(DWORD index) {
    if (index >= Slots) return ERROR_BAD_ARGUMENTS;
    return connected(index) ? ERROR_SUCCESS : ERROR_DEVICE_NOT_CONNECTED;
}

BOOL WINAPI DllMain(HINSTANCE module, DWORD reason, LPVOID reserved) {
    if (reason == DLL_PROCESS_ATTACH) {
        DisableThreadLibraryCalls(module);
        HeapBuffer<wchar_t> setting(environment(L"XINPUT_BRIDGE_LOG"));
        if (setting.data && !lstrcmpiW(setting.data, L"0")) return TRUE;
        HeapBuffer<wchar_t> via(environment(L"XINPUT_BRIDGE_LOGVIA"));
        if (const auto ntdll = GetModuleHandleW(L"ntdll.dll"))
            wineLog = std::bit_cast<WineLog>(GetProcAddress(ntdll, "__wine_dbg_output"));
        if (via.data && !lstrcmpiW(via.data, L"ods")) logSink = LogSink::Debugger;
        else if (via.data && !lstrcmpiW(via.data, L"stderr")) logSink = LogSink::Stderr;
        else logSink = wineLog ? LogSink::Wine : LogSink::Stderr;
        logLine("Direct-XInput-Bridge: Direct XInput loaded\n");
    } else if (reason == DLL_PROCESS_DETACH && !reserved) {
        for (unsigned index = 0; index < Slots; ++index) {
            slots[index].closeView();
            if (paths[index]) HeapFree(GetProcessHeap(), 0, paths[index]);
        }
        // Winsock calls are unsafe under the loader lock. The process owns the lazy UDP endpoint.
    }
    return TRUE;
}
}
