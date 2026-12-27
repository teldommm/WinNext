/*
 * WinNext guest WinHandler, optimized x86-64 build based on the reconstructed guest.
 * SHA256 223da52e723670984a02247d2b32f2c2e325376c98e6dea40ef9eaca241438fc
 * RVAs identify the corresponding original routines. Build as ANSI Win64.
 * x86_64-w64-mingw32-gcc -std=c11 -O2 -mwindows winhandler.c -o winhandler.exe -lws2_32 -lshell32 -luser32
 */
#define WIN32_LEAN_AND_MEAN
#define _WIN32_WINNT 0x0601
#define PSAPI_VERSION 2
#include <winsock2.h>
#include <windows.h>
#include <shellapi.h>
#include <tlhelp32.h>
#include <psapi.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

enum { PACKET = 64, SERVER_PORT = 7946, CLIENT_PORT = 7947 };
enum Command {
    RC_EXIT = 0, RC_INIT = 1, RC_EXEC = 2, RC_KILL_PROCESS = 3,
    RC_LIST_PROCESSES = 4, RC_GET_PROCESS = 5, RC_SET_PROCESS_AFFINITY = 6,
    RC_MOUSE_EVENT = 7, RC_KEYBOARD_EVENT = 11, RC_BRING_TO_FRONT = 12,
    RC_CURSOR_POS_FEEDBACK = 13
};

typedef unsigned char Byte;
typedef struct { Byte data[PACKET]; } ProcessPacket;
/* Owned by the single UDP worker. Reuse storage between task manager refreshes. */
static ProcessPacket *replies;
static size_t replyCapacity;
_Static_assert(sizeof(void *) == 8 && sizeof(DWORD) == 4, "Requires Win64");
static SOCKET serverSocket = INVALID_SOCKET;

/* Unaligned little-endian fields on Windows x64. */
static uint32_t read32(const Byte *p) {
    uint32_t value;
    memcpy(&value, p, sizeof value);
    return value;
}
static int16_t read16(const Byte *p) {
    int16_t value;
    memcpy(&value, p, sizeof value);
    return value;
}
static void put16(Byte *p, uint16_t value) { memcpy(p, &value, 2); }
static void put32(Byte *p, uint32_t value) { memcpy(p, &value, 4); }

DWORD getProcessIdByName(const char *name) { /* 1360 */
    HANDLE snap = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (snap == INVALID_HANDLE_VALUE) return 0;
    PROCESSENTRY32 entry = { .dwSize = sizeof entry };
    DWORD pid = 0;
    if (Process32First(snap, &entry)) {
        do {
            if (!_stricmp(entry.szExeFile, name)) {
                pid = entry.th32ProcessID;
                break;
            }
        } while (Process32Next(snap, &entry));
    }
    CloseHandle(snap);
    return pid;
}

void killProcess(const char *name) { /* 1400 */
    HANDLE snap = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (snap == INVALID_HANDLE_VALUE) return;
    PROCESSENTRY32 entry = { .dwSize = sizeof entry };
    if (Process32First(snap, &entry)) {
        do {
            /* The termination path uses a case-sensitive comparison. */
            if (strcmp(entry.szExeFile, name)) continue;
            HANDLE process = OpenProcess(PROCESS_TERMINATE, FALSE, entry.th32ProcessID);
            if (process) {
                TerminateProcess(process, 1);
                CloseHandle(process);
                break;
            }
        } while (Process32Next(snap, &entry));
    }
    CloseHandle(snap);
}

int isApplicationWindow(HWND window) { /* 14d0 */
    char title[256];
    return GetWindowTextA(window, title, sizeof title) &&
           IsWindowVisible(window) && !GetParent(window) &&
           !GetWindow(window, GW_OWNER) &&
           !(GetWindowLongW(window, GWL_EXSTYLE) & WS_EX_TOOLWINDOW);
}

static size_t getProcesses(void) { /* 1550 */
    HANDLE snap = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (snap == INVALID_HANDLE_VALUE) return 0;
    PROCESSENTRY32 entry = { .dwSize = sizeof entry };
    size_t count = 0;
    if (Process32First(snap, &entry)) {
        do {
            HANDLE process = OpenProcess(PROCESS_QUERY_INFORMATION | PROCESS_VM_READ,
                                         FALSE, entry.th32ProcessID);
            if (!process) continue;
            if (count == replyCapacity) {
                size_t capacity = replyCapacity ? replyCapacity * 2 : 32;
                ProcessPacket *next = realloc(replies, capacity * sizeof *next);
                if (!next) {
                    CloseHandle(process);
                    break;
                }
                replies = next;
                replyCapacity = capacity;
            }
            PROCESS_MEMORY_COUNTERS memory = {0};
            DWORD_PTR mask = 0, systemMask = 0;
            BOOL wow64 = FALSE;
            K32GetProcessMemoryInfo(process, &memory, sizeof memory);
            GetProcessAffinityMask(process, &mask, &systemMask);
            IsWow64Process(process, &wow64);
            CloseHandle(process);

            /* Compose the final packet once. Total count is patched before send. */
            Byte *packet = replies[count].data;
            packet[0] = RC_GET_PROCESS;
            put32(packet + 1, PACKET);
            put16(packet + 7, (uint16_t)count);
            put32(packet + 9, entry.th32ProcessID);
            memcpy(packet + 13, &memory.WorkingSetSize, 8);
            put32(packet + 21, (DWORD)mask);
            packet[25] = !!wow64;
            memset(packet + 26, 0, PACKET - 26);
            size_t n = 0;
            while (n < 32 && entry.szExeFile[n]) ++n;
            memcpy(packet + 26, entry.szExeFile, n);
            ++count;
        } while (count < UINT16_MAX && Process32Next(snap, &entry));
    }
    CloseHandle(snap);
    return count;
}

void bringToFront(const char *name, int64_t handle) { /* 16e0 */
    HWND window = (HWND)(intptr_t)handle;
    if (handle <= 0) {
        DWORD pid = getProcessIdByName(name);
        if (!pid) return;
        window = NULL;
        for (;;) {
            window = FindWindowExA(NULL, window, NULL, NULL);
            if (!window) return;
            DWORD owner = 0;
            if (GetWindowThreadProcessId(window, &owner) && owner == pid &&
                isApplicationWindow(window)) break;
        }
    }
    ShowWindow(window, SW_RESTORE);
    SwitchToThisWindow(window, TRUE);
}

static void applyAffinity(DWORD pid, DWORD_PTR mask) {
    HANDLE process = OpenProcess(PROCESS_QUERY_INFORMATION | PROCESS_SET_INFORMATION,
                                 FALSE, pid);
    if (process) {
        SetProcessAffinityMask(process, mask);
        CloseHandle(process);
    }
}

/* 17b0. Size is passed separately here to validate short datagrams. */
void handleConnection(struct sockaddr_in peer, int peerSize, Byte *p, size_t size) {
    if (!size || size > PACKET) return;
    char name[PACKET];
    switch (p[0]) {
    case RC_EXIT:
        ExitProcess(0);
        break;
    case RC_EXEC: {
        if (size < 13) return;
        uint32_t n = read32(p + 5), m = read32(p + 9);
        if (n > size - 13 || m > size - 13 - n) return;
        char args[PACKET];
        memcpy(name, p + 13, n);
        memcpy(args, p + 13 + n, m);
        name[n] = args[m] = 0;
        ShellExecuteA(NULL, "open", name, args, NULL, SW_SHOWNORMAL);
        break;
    }
    case RC_KILL_PROCESS:
    case RC_BRING_TO_FRONT: {
        size_t minimum = p[0] == RC_KILL_PROCESS ? 5 : 13;
        if (size < minimum) return;
        uint32_t n = read32(p + 1);
        if (n > size - minimum) return;
        memcpy(name, p + 5, n);
        name[n] = 0;
        if (p[0] == RC_KILL_PROCESS) killProcess(name);
        else {
            int64_t window;
            memcpy(&window, p + 5 + n, 8);
            bringToFront(name, window);
        }
        break;
    }
    case RC_LIST_PROCESSES: {
        size_t count = getProcesses();
        for (size_t i = 0; i < count; ++i) {
            Byte *reply = replies[i].data;
            put16(reply + 5, (uint16_t)count);
            if (sendto(serverSocket, (char *)reply, PACKET, 0,
                       (struct sockaddr *)&peer, peerSize) == SOCKET_ERROR) break;
        }
        break;
    }
    case RC_SET_PROCESS_AFFINITY: {
        if (size < 14) return;
        DWORD pid = read32(p + 5);
        DWORD mask = read32(p + 9);
        if (!pid && p[13]) {
            if (p[13] > size - 14) return;
            memcpy(name, p + 14, p[13]);
            name[p[13]] = 0;
            pid = getProcessIdByName(name);
        }
        applyAffinity(pid, mask);
        break;
    }
    case RC_MOUSE_EVENT: {
        if (size < 16) return;
        mouse_event(read32(p + 5), read16(p + 9), read16(p + 11), read16(p + 13), 0);
        POINT point;
        if (p[15] == 1 && GetCursorPos(&point)) {
            if (size < PACKET) memset(p + size, 0, PACKET - size);
            p[0] = RC_CURSOR_POS_FEEDBACK;
            put16(p + 1, (uint16_t)point.x);
            put16(p + 3, (uint16_t)point.y);
            sendto(serverSocket, (char *)p, PACKET, 0, (struct sockaddr *)&peer, peerSize);
        }
        break;
    }
    case RC_KEYBOARD_EVENT:
        if (size >= 6) keybd_event(p[1], 0, read32(p + 2), 0);
        break;
    default:
        break;
    }
}

static void closeServer(void) {
    if (serverSocket != INVALID_SOCKET) {
        closesocket(serverSocket);
        serverSocket = INVALID_SOCKET;
    }
}

void startServer(void) { /* 1ba0 */
    WSADATA data;
    if (WSAStartup(MAKEWORD(2, 2), &data)) return;
    struct sockaddr_in local = {0}, peer = {0};
    local.sin_family = AF_INET;
    local.sin_port = htons(SERVER_PORT);
    local.sin_addr.s_addr = inet_addr("127.0.0.1");
    peer.sin_family = AF_INET;
    peer.sin_port = htons(CLIENT_PORT);
    peer.sin_addr.s_addr = inet_addr("127.0.0.1");
    int reuse = 1, peerSize = sizeof peer;
    Byte packet[PACKET] = { RC_INIT };
    closeServer();
    serverSocket = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
    if (serverSocket == INVALID_SOCKET) goto cleanup;
    if (setsockopt(serverSocket, SOL_SOCKET, SO_REUSEADDR,
                   (const char *)&reuse, sizeof reuse) == SOCKET_ERROR) goto cleanup;
    if (bind(serverSocket, (struct sockaddr *)&local, sizeof local) == SOCKET_ERROR)
        goto cleanup;

    if (sendto(serverSocket, (char *)packet, PACKET, 0,
               (struct sockaddr *)&peer, peerSize) == SOCKET_ERROR) goto cleanup;
    for (;;) {
        int n = recvfrom(serverSocket, (char *)packet, PACKET, 0,
                         (struct sockaddr *)&peer, &peerSize);
        if (n == SOCKET_ERROR) break;
        handleConnection(peer, peerSize, packet, (size_t)n);
    }
cleanup:
    closeServer();
    WSACleanup();
}

DWORD WINAPI serverTask(void *unused) { /* 1dd0 */
    (void)unused;
    for (;;) {
        startServer();
        Sleep(100);
    }
    return 0;
}

/* PIDs above our own are nonzero. Keep the table at most half full. */
typedef struct {
    DWORD *slots;
    size_t count, capacity;
} PidSet;

static size_t pidSlot(const DWORD *slots, size_t capacity, DWORD pid) {
    size_t i = ((pid >> 2) * 2654435761u) & (capacity - 1);
    while (slots[i] && slots[i] != pid) i = (i + 1) & (capacity - 1);
    return i;
}

static int rememberPid(PidSet *set, DWORD pid) {
    if (set->capacity && set->slots[pidSlot(set->slots, set->capacity, pid)]) return 0;
    if (set->count * 2 >= set->capacity) {
        size_t capacity = set->capacity ? set->capacity * 2 : 64;
        DWORD *slots = calloc(capacity, sizeof *slots);
        if (!slots) return 0;
        for (size_t i = 0; i < set->capacity; ++i) {
            DWORD old = set->slots[i];
            if (old) slots[pidSlot(slots, capacity, old)] = old;
        }
        free(set->slots);
        set->slots = slots;
        set->capacity = capacity;
    }
    set->slots[pidSlot(set->slots, set->capacity, pid)] = pid;
    ++set->count;
    return 1;
}

void handleChildProcesses(int affinity) { /* 1df0 */
    DWORD self = GetCurrentProcessId();
    PidSet seen = {0};
    int idle = 0;
    for (;;) {
        HANDLE snap = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
        PROCESSENTRY32 entry = { .dwSize = sizeof entry };
        if (snap == INVALID_HANDLE_VALUE || !Process32First(snap, &entry)) {
            if (snap != INVALID_HANDLE_VALUE) CloseHandle(snap);
            idle = 0;
            Sleep(1000);
            continue;
        }
        do {
            DWORD pid = entry.th32ProcessID;
            /* Preserve WinLite's PID heuristic for launchers and their children. */
            if (pid <= self) continue;
            idle = 0;
            if (affinity <= 0) break;
            if (rememberPid(&seen, pid)) applyAffinity(pid, (DWORD_PTR)affinity);
        } while (Process32Next(snap, &entry));
        CloseHandle(snap);
        if (idle++ > 1) break;
        Sleep(1000);
    }
    free(seen.slots);
}

int main(int argc, char **argv) { /* 2e90 */
    int affinity = 0, i = 1;
    const char *directory = NULL, *executable = "wfm.exe";
    while (i < argc) {
        const char *arg = argv[i++];
        if (!strcmp(arg, "/affinity")) {
            if (i >= argc) return 1;
            affinity = (int)strtol(argv[i++], NULL, 16);
        } else if (!strcmp(arg, "/dir")) {
            if (i >= argc) return 1;
            directory = argv[i++];
        } else {
            executable = arg;
            break;
        }
    }

    char *params = NULL;
    if (i < argc) {
        size_t bytes = 0;
        for (int j = i; j < argc; ++j) bytes += strlen(argv[j]) + 1;
        params = malloc(bytes);
        if (!params) return 1;
        char *out = params;
        for (int j = i; j < argc; ++j) {
            if (j != i) *out++ = ' ';
            size_t len = strlen(argv[j]);
            memcpy(out, argv[j], len);
            out += len;
        }
        *out = 0;
    }
    HANDLE thread = CreateThread(NULL, 0, serverTask, NULL, 0, NULL);
    SHELLEXECUTEINFOA info = {0};
    info.cbSize = sizeof info;
    info.fMask = SEE_MASK_NOCLOSEPROCESS;
    info.lpFile = executable;
    info.lpParameters = params;
    info.lpDirectory = directory;
    info.nShow = SW_SHOW;
    BOOL launched = ShellExecuteExA(&info);
    free(params);
    if (thread) CloseHandle(thread);
    /* The UDP thread still handles input, exit and task-manager requests.
       With no startup affinity there is no work to do until the target exits. */
    if (launched && info.hProcess && affinity <= 0)
        WaitForSingleObject(info.hProcess, INFINITE);
    if (info.hProcess) CloseHandle(info.hProcess);
    /* A launcher may have handed off to a game that outlives it. */
    handleChildProcesses(affinity);
    return 0;
}
