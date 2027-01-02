#include <jni.h>
#include <android/native_window_jni.h>
#include "core/display_runtime.h"
#include "core/key_state.h"
#include "core/pointer_input.h"
#include "core/window_node.h"
#include "core/offscreen_image.h"
#include <cctype>
#include "core/window_tree.h"
#include "core/atom_catalog.h"
#include "native_screen.h"
#include "cpu/thread_worker.h"
#include "platform/native_handles.h"
#include <set>
#include "x11/window_index.h"

namespace {
platform::NativeHandles<x11::DisplayRuntime, platform::Resource::Display> sessions;
auto session(jlong handle) { return sessions.get(handle); }
void fail(JNIEnv* env, const char* message) {
    if (env->ExceptionCheck()) return;
    if (auto cls = env->FindClass("java/lang/IllegalStateException")) env->ThrowNew(cls, message);
}
struct JavaString {
    JNIEnv* env; jstring value; const char* text;
    JavaString(JNIEnv* e, jstring s) : env(e), value(s), text(s && !e->ExceptionCheck() ? e->GetStringUTFChars(s, nullptr) : nullptr) {}
    ~JavaString() { if (text) env->ReleaseStringUTFChars(value, text); }
};
bool attach(JavaVM* vm, JNIEnv** env) {
#ifdef __ANDROID__
    return vm->AttachCurrentThread(env, nullptr) == JNI_OK;
#else
    return vm->AttachCurrentThread(reinterpret_cast<void**>(env), nullptr) == JNI_OK;
#endif
}
struct WindowListener {
    JavaVM* vm{};
    jobject view{};
    jmethodID mapped{};
    ~WindowListener() {
        if (!view) return;
        JNIEnv* env{};
        bool attached = vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK;
        if (attached && !attach(vm, &env)) return;
        env->DeleteGlobalRef(view);
        if (attached) vm->DetachCurrentThread();
    }
    void notify(x11::WindowNode* window, const x11::AtomCatalog& atoms) {
        auto property = [&](const char* name) {
            auto atom = atoms.Find(name);
            return atom >= 0 ? window->GetProperty(atom) : nullptr;
        };
        std::uint32_t pid{};
        if (auto* p = property("_NET_WM_PID"); p && p->GetData().size() >= sizeof(pid))
            memcpy(&pid, p->GetData().data(), sizeof(pid));
        auto* wow = property("_NET_WM_WOW64");
        bool isWow = wow && !wow->GetData().empty() && wow->GetData()[0] == 1;
        std::vector<jchar> name;
        if (auto* p = property("WM_CLASS"))
            for (std::uint8_t c : p->GetData()) { if (!c) break; name.push_back(c); }
        if (!pid && name.empty()) return;
        JNIEnv* env{};
        bool attached = vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK;
        if (attached && !attach(vm, &env)) return;
        auto text = env->NewString(name.data(), jsize(name.size()));
        if (text) {
            env->CallVoidMethod(view, mapped, jint(pid), text, jboolean(isWow));
            env->DeleteLocalRef(text);
        }
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (attached) vm->DetachCurrentThread();
    }
};
}
#define JNI_NAME(name) Java_runtime_x11_NativeX11View_##name
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeWindowListener)(JNIEnv* env, jclass, jlong handle, jobject view) {
    auto server = session(handle); if (!server) return;
    try {
        auto listener = std::make_shared<WindowListener>();
        if (!view || env->GetJavaVM(&listener->vm) != JNI_OK)
            return fail(env, "Cannot register X11 listener");
        auto cls = env->GetObjectClass(view);
        if (!cls) return fail(env, "Missing X11 view class");
        listener->mapped = env->GetMethodID(cls, "onNativeWindowMapped", "(ILjava/lang/String;Z)V");
        env->DeleteLocalRef(cls);
        if (!listener->mapped) return fail(env, "Missing X11 callback");
        listener->view = env->NewGlobalRef(view);
        if (!listener->view) return fail(env, "Cannot retain X11 listener");
        auto lock = server->Lock();
        server->Windows().onWindowMapped = [listener, &atoms = server->Atoms()](x11::WindowNode* window) {
            listener->notify(window, atoms);
        };
    } catch (const std::exception& e) { fail(env, e.what()); }
}
extern "C" JNIEXPORT jlong JNICALL JNI_NAME(nativeCreate)(JNIEnv* env, jclass, jint width, jint height, jboolean validation,
        jstring driverPath, jstring libraryName, jstring nativeLibDir, jint presentMode, jboolean swapRB, jstring cacheDirectory) {
    try {
        if (width < 1 || height < 1 || width > 16384 || height > 16384)
            throw std::runtime_error("Invalid native X11 resolution");
        JavaString path(env, driverPath), library(env, libraryName), nativeLib(env, nativeLibDir);
        if (!path.text || !library.text || !nativeLib.text) return 0;
        x11::NativeRendererConfig config;
        JavaString cache(env, cacheDirectory);
        if (cache.text) config.cacheDirectory = cache.text;
        config.driverPath = path.text; config.libraryName = library.text; config.nativeLibDir = nativeLib.text;
        config.swapRB = swapRB == JNI_TRUE; config.presentMode = presentMode >= 0 && presentMode <= 3 ? presentMode : 2;
        auto server = std::make_shared<x11::DisplayRuntime>(x11::DisplayDimensions(width, height),
                validation == JNI_TRUE, std::move(config));
        return sessions.add(std::move(server));
    } catch (const std::exception& e) { fail(env, e.what()); return 0; }
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeStart)(JNIEnv* env, jclass, jlong handle, jstring path, jstring shm) {
    auto server = session(handle); if (!server) return;
    JavaString socketPath(env, path), shmPath(env, shm);
    if (!socketPath.text || !shmPath.text) return;
    try { auto lock = server->Lock(); server->Start(socketPath.text, shmPath.text); }
    catch (const std::exception& e) { fail(env, e.what()); }
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeDestroy)(JNIEnv*, jclass, jlong handle) {
    sessions.take(handle); // Worker joins run outside the table lock.
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeSurface)(JNIEnv* env, jclass, jlong handle, jobject surface) {
    auto server = session(handle); if (!server) return;
    auto* window = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
    server->UpdateSurface(window);
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeInput)(JNIEnv* env, jclass, jlong handle, jint kind, jint a, jint b) {
    auto server = session(handle); if (!server) return;
    try {
        auto lock = server->Lock();
        if (!server->LocalInputEnabled() && kind != 5) return;
        if (kind == 0) server->PointerDevice().MoveTo(a, b);
        else if (kind == 3) server->PointerDevice().MoveBy(a, b);
        else if (kind == 4) server->PointerDevice().AnchorTo(a, b);
        else if (kind == 6) server->PointerDevice().PositionSilently(a, b);
        else if (kind == 5) server->PointerDevice().SetRawInputEnabled(a != 0);
        else if (kind == 1) server->PointerDevice().SetButton(a, b != 0);
        else if (kind == 2) server->Keys().SetKeyState(static_cast<uint32_t>(a), b != 0);
    } catch (const std::exception& e) { fail(env, e.what()); }
}
extern "C" JNIEXPORT jint JNICALL JNI_NAME(nativePointerState)(JNIEnv*, jclass, jlong handle, jint field) {
    auto server = session(handle);
    if (!server) return 0;
    auto lock = server->Lock();
    const auto& pointer = server->PointerDevice();
    if (field == 0) return pointer.X();
    if (field == 1) return pointer.Y();
    return pointer.ButtonState();
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeKey)(JNIEnv* env, jclass, jlong handle,
        jint code, jint keysym, jboolean down) {
    auto server = session(handle);
    if (!server) return;
    try {
        auto lock = server->Lock();
        if (server->LocalInputEnabled()) server->Keys().SetKeyState(code, down, keysym);
    } catch (const std::exception& e) { fail(env, e.what()); }
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeSetLocalInputEnabled)(
        JNIEnv* env, jclass, jlong handle, jboolean enabled) {
    auto server = session(handle); if (!server) return;
    try { server->SetLocalInputEnabled(enabled == JNI_TRUE); }
    catch (const std::exception& e) { fail(env, e.what()); }
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeOptions)(JNIEnv*, jclass, jlong handle, jboolean fullscreen,
                                                          jboolean cursor, jint fps, jfloat refresh) {
    auto server = session(handle); if (!server) return;
    server->GetScreen().SetOptions(fullscreen, cursor, fps, refresh);
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeThreadHintsDxvkLimit)(JNIEnv*, jclass, jlong handle, jint limit) {
    if (auto server = session(handle)) server->GetScreen().SetHintsDxvkLimit(limit);
}
extern "C" JNIEXPORT jboolean JNICALL JNI_NAME(nativeEnableVulkanPacer)(JNIEnv* env, jclass, jlong handle,
        jstring path, jint requestedLimit, jint dxvkLimit) {
    auto server = session(handle);
    if (!server) return JNI_FALSE;
    JavaString value(env, path);
    return value.text && server->GetScreen().EnableVulkanPacer(value.text, requestedLimit, dxvkLimit)
            ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeMagnifierZoom)(JNIEnv*, jclass, jlong handle, jfloat zoom) {
    auto server = session(handle); if (!server) return;
    server->GetScreen().SetMagnifierZoom(zoom);
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeKeyboardOffset)(JNIEnv*, jclass, jlong handle, jboolean enabled) {
    auto server = session(handle); if (!server) return;
    server->GetScreen().SetKeyboardOffset(enabled == JNI_TRUE);
}
extern "C" JNIEXPORT jboolean JNICALL JNI_NAME(nativeMapAbsolute)(JNIEnv* e, jclass, jlong handle,
        jfloat x, jfloat y, jfloat viewW, jfloat viewH, jfloatArray output) {
    auto server = session(handle);
    if (!server || !output || e->GetArrayLength(output) < 2) return JNI_FALSE;
    float point[2];
    if (!server->GetScreen().ViewTransform().Map(x, y, viewW, viewH, point)) return JNI_FALSE;
    e->SetFloatArrayRegion(output, 0, 2, point);
    return JNI_TRUE;
}
extern "C" JNIEXPORT jint JNICALL JNI_NAME(nativeDesktopSize)(JNIEnv*, jclass, jlong handle) {
    auto server = session(handle); if (!server) return 0;
    const auto [width, height] = server->GetScreen().EffectiveDesktopSize();
    return jint((std::uint32_t(width) << 16) | height);
}
extern "C" JNIEXPORT jstring JNICALL JNI_NAME(nativeError)(JNIEnv* env, jclass, jlong handle) {
    auto server = session(handle); if (!server) return env->NewStringUTF("");
    auto message = server->GetScreen().LastError();
    return env->NewStringUTF(message.c_str());
}
extern "C" JNIEXPORT jlong JNICALL JNI_NAME(nativeVisualOptions)(JNIEnv* env, jclass, jlong handle,
        jint filter, jint postFX, jint stretch, jfloat sharpness, jfloat effectStrength, jboolean perfHint, jboolean frameGen,
        jstring cachePath,
        jint multiplier, jint targetRate, jint flowScale, jfloat refresh) {
    auto server = session(handle); if (!server) return 0;
    x11::NativeVisualOptions options;
    options.perfHint = perfHint == JNI_TRUE;
    options.filter = filter; options.postFX = postFX; options.stretch = stretch; options.sharpness = sharpness;
    options.effectStrength = effectStrength;
    if (frameGen == JNI_TRUE && cachePath) {
        JavaString path(env, cachePath);
        if (!path.text) return 0;
        options.frameGenCachePath = path.text;
        options.frameGen = !options.frameGenCachePath.empty();
    }
    options.multiplier = multiplier; options.targetRate = targetRate;
    options.flowScale = flowScale; options.refresh = refresh;
    return server->GetScreen().SetVisualOptions(std::move(options));
}
extern "C" JNIEXPORT jlongArray JNICALL JNI_NAME(nativeVisualState)(JNIEnv* env, jclass, jlong handle) {
    auto server = session(handle); if (!server) return nullptr;
    const auto state = server->GetScreen().VisualState();
    const jlong values[] = {jlong(state[0]), jlong(state[1]), jlong(state[2])};
    auto result = env->NewLongArray(3);
    if (result) env->SetLongArrayRegion(result, 0, 3, values);
    return result;
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeDiagnostics)(JNIEnv*, jclass, jlong handle, jboolean enabled, jboolean commandCacheEnabled) {
    auto server = session(handle); if (!server) return;
    auto& screen = server->GetScreen();
    screen.SetCommandCacheEnabled(commandCacheEnabled);
    screen.SetDiagnostics(enabled);
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeUnviewableWMClasses)(JNIEnv* env, jclass, jlong handle, jobjectArray values) {
    auto server = session(handle); if (!server) return;
    std::vector<std::string> classes;
    const jsize count = values ? env->GetArrayLength(values) : 0;
    for (jsize i = 0; i < count; ++i) {
        auto value = static_cast<jstring>(env->GetObjectArrayElement(values, i));
        if (env->ExceptionCheck()) return;
        if (!value) continue;
        {
            JavaString text(env, value);
            if (text.text) classes.emplace_back(text.text);
        }
        env->DeleteLocalRef(value);
        if (env->ExceptionCheck()) return;
    }
    auto lock = server->Lock();
    server->GetScreen().SetUnviewableWMClasses(std::move(classes));
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeRefreshRates)(JNIEnv* env, jclass, jlong handle, jintArray values, jint active) {
    auto server = session(handle); if (!server || !values) return;
    const jsize count = env->GetArrayLength(values);
    if (count < 1 || count > 1024) return;
    std::vector<jint> input(count);
    env->GetIntArrayRegion(values, 0, count, input.data());
    if (env->ExceptionCheck()) return;
    std::vector<std::uint16_t> rates;
    for (jint hz : input) if (hz > 0 && hz <= 1000) rates.push_back(hz);
    auto lock = server->Lock();
    server->GetScreen().SetRandrRates(std::move(rates), std::clamp(active, 0, 1000));
}

extern "C" JNIEXPORT jboolean JNICALL JNI_NAME(nativeHasContent)(JNIEnv*, jclass, jlong handle) {
    auto server = session(handle); if (!server) return false;
    return server->GetScreen().presentedCount.load() != 0;
}

extern "C" JNIEXPORT jboolean JNICALL JNI_NAME(nativeStartupContent)(JNIEnv*, jclass, jlong handle) {
    auto server = session(handle); if (!server) return JNI_FALSE;
    return server->GetScreen().HasStartupContent() ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeHudEnabled)(JNIEnv*, jclass, jlong handle, jboolean enabled) {
    auto server = session(handle); if (!server) return;
    auto lock = server->Lock();
    server->GetScreen().SetHudEnabled(enabled);
}
static x11::WindowNode* mappedHudWindow(x11::DisplayRuntime& server) {
    auto& screen = server.GetScreen();
    auto* r = server.GetResource(screen.HudWindow());
    auto* window = r && r->GetType() == x11::ObjectKind::WindowNode ? r->As<x11::WindowNode>() : nullptr;
    for (auto* w = window; w; w = w->GetParent()) if (!w->IsMapped()) { window = nullptr; break; }
    return window;
}

// Frequent reads skip the process and window property lookup used for ranking.
std::optional<guest::FrameCycle> guest::readCycle(int64_t display) {
    auto server = session(display);
    if (!server) return std::nullopt;
    auto lock = server->Lock();
    return server->GetScreen().HudCycle();
}

std::optional<guest::Frame> guest::readFrame(int64_t display) {
    auto server = session(display);
    if (!server) return std::nullopt;
    auto lock = server->Lock();
    auto& screen = server->GetScreen();
    auto* window = mappedHudWindow(*server);
    uint32_t pid{};
    const auto atom = server->Atoms().Find("_NET_WM_PID");
    for (auto* w = window; atom >= 0 && w && !pid; w = w->GetParent()) {
        auto* p = w->GetProperty(atom);
        if (p && p->format == 32 && p->GetData().size() >= sizeof(pid))
            memcpy(&pid, p->GetData().data(), sizeof(pid));
    }
    return Frame{screen.HudFrames(), window ? window->id : 0u, screen.RefreshRate(),
                 screen.HintsFpsLimit(), pid};
}

// Caller owns both arrays for the lifetime of the view. No decimal round trip,
// per-poll object array or per-poll Java strings.
extern "C" JNIEXPORT jint JNICALL JNI_NAME(nativeHudSnapshot)(
        JNIEnv* env, jclass, jlong handle, jlongArray frames, jbyteArray labels) {
    auto server = session(handle);
    if (!server || !frames || !labels || env->GetArrayLength(frames) < 4 ||
        env->GetArrayLength(labels) < 514) return -1;
    jlong values[4]{};
    std::array<jbyte,514> names{}, previous{};
    {
        auto lock = server->Lock();
        auto& screen = server->GetScreen();
        auto* window = mappedHudWindow(*server);
        const auto visual = screen.VisualState();
        values[0] = window ? window->id : 0;
        values[1] = screen.HudFrames();
        values[2] = (visual[1] & 4) != 0;
        values[3] = values[2] ? visual[2] : 0;
        const char* atoms[] = {"_MESA_DRV_ENGINE_NAME", "_MESA_DRV_GPU_NAME"};
        for (int i = 0; window && i < 2; ++i) {
            auto atom = server->Atoms().Find(atoms[i]);
            auto* property = atom >= 0 ? window->GetProperty(atom) : nullptr;
            if (!property) continue;
            int n = 0;
            for (std::uint8_t c : property->GetData()) {
                if (!c || n == 256) break;
                names[i*257+n++] = c >= 32 && c < 127 ? c : '?';
            }
        }
    }
    env->SetLongArrayRegion(frames,0,4,values);
    if (env->ExceptionCheck()) return -1;
    env->GetByteArrayRegion(labels,0,514,previous.data());
    if (env->ExceptionCheck()) return -1;
    if (names == previous) return 0;
    env->SetByteArrayRegion(labels,0,514,names.data());
    return 1;
}

namespace input {
void cursor(int64_t display, int x, int y) {
    if (auto server = session(display)) {
        auto lock = server->Lock();
        server->PointerDevice().PositionSilently(x, y);
    }
}
}


namespace {
std::vector<tasks::Window> captureTaskWindows(x11::DisplayRuntime& server) {
    using namespace x11;
    using tasks::Plane;
    std::vector<tasks::Window> result;
    auto guard = server.Lock();
    const auto cls = server.Atoms().Find("WM_CLASS"), hints = server.Atoms().Find("WM_HINTS");
    const auto net = server.Atoms().Find("_NET_WM_ICON"), pidAtom = server.Atoms().Find("_NET_WM_PID");
    if (hints < 0 && net < 0) return result;
    size_t pixelBudget = 8*1024*1024;
    std::vector<const WindowNode*> stack{server.Windows().GetRootWindow()};
    size_t remaining = 1024*1024;
    while (!stack.empty()) {
        auto* w = stack.back();
        stack.pop_back();
        stack.insert(stack.end(), w->GetChildren().begin(), w->GetChildren().end());
        uint32_t pid{};
        if (auto* p = pidAtom>=0 ? w->GetProperty(pidAtom) : nullptr;
            p && p->format==32 && p->GetData().size()==4)
            memcpy(&pid,p->GetData().data(),4);
        std::span<const uint8_t> data;
        if (auto* names = cls>=0 ? w->GetProperty(cls) : nullptr; names)
            data = names->GetData();
        if (data.size()>4096 || data.size()>remaining) data = {};
        if (data.empty() && !pid) continue;
        tasks::Icon icon;
        if (auto* p = net>=0 ? w->GetProperty(net) : nullptr; p && p->format==32)
            icon = tasks::netIcon(p->GetData(), w->id, pixelBudget);
        auto* prop = hints>=0 ? w->GetProperty(hints) : nullptr;
        auto plane = [&](size_t index) -> Plane {
            if (!prop || prop->format!=32) return {};
            auto words = prop->GetData();
            if (words.size() < (index+1)*4) return {};
            uint32_t id;
            memcpy(&id, words.data()+index*4, 4);
            auto* obj = server.GetResource(id);
            if (!obj || obj->GetType()!=ObjectKind::OffscreenImage) return {};
            auto image = obj->As<OffscreenImage>()->Image();
            if (!image) return {};
            return {int64_t(image->ID()),int64_t(image->Revision()),size_t(image->GetWidth()),
                    size_t(image->GetHeight()),size_t(image->GetStride()),image->Pixels()};
        };
        if (!icon.color.valid()) {
            auto color = plane(3);
            if (!color.valid()) continue;
            auto mask = plane(7);
            if (!mask.valid() || mask.width!=color.width || mask.height!=color.height) mask = {};
            icon = {color,mask};
        }
        remaining -= data.size();
        std::string classes;
        if (!data.empty()) classes.assign(data.begin(),data.end());
        result.push_back({uint32_t(w->id),std::move(classes),std::move(icon),pid});
        if (result.size() >= tasks::MaxProcesses) break;
    }
    return result;
}
}

extern "C" JNIEXPORT void JNICALL Java_runtime_process_ProcessIcons_nativeIcons(
        JNIEnv* env, jclass, jlong handle, jbyteArray records, jlongArray cached,
        jlongArray keys, jobjectArray icons) {
    using namespace tasks;
    auto server = session(handle);
    if (!server || !records || !cached || !keys || !icons) return;
    size_t n = env->GetArrayLength(icons), old = env->GetArrayLength(cached);
    if (!n || n>MaxProcesses || old%4 || old>MaxProcesses*4 ||
        size_t(env->GetArrayLength(records))!=n*RecordBytes ||
        size_t(env->GetArrayLength(keys))!=n*4) return;
    std::vector<jlong> previous(old), output(n*4);
    std::vector<jbyte> bytes(n*RecordBytes);
    if (old) env->GetLongArrayRegion(cached,0,old,previous.data());
    if (env->ExceptionCheck()) return;
    env->GetByteArrayRegion(records,0,bytes.size(),bytes.data());
    if (env->ExceptionCheck()) return;
    std::set<Key> known, included;
    for (size_t i=0; i<old; i+=4)
        known.insert(Key{previous[i],previous[i+1],previous[i+2],previous[i+3]});
    auto windows = captureTaskWindows(*server);
    WindowIndex index(windows);
    size_t budget = 8*1024*1024;
    for (size_t i=0; i<n; ++i) {
        const char* name = reinterpret_cast<const char*>(bytes.data()+i*RecordBytes+NameOffset);
        uint32_t pid{};
        memcpy(&pid,bytes.data()+i*RecordBytes+9,sizeof(pid));
        auto* w = index.find(std::string(name,strnlen(name,RecordBytes-NameOffset)),pid);
        if (!w) continue;
        auto key = w->icon.key();
        if (!included.contains(key)) {
            size_t cost = w->icon.color.width*w->icon.color.height*4;
            if (cost>budget) continue;
            budget -= cost;
            included.insert(key);
            if (!known.contains(key)) {
                auto rgba = w->icon.rgba();
                auto image = env->NewByteArray(rgba.size());
                if (!image) return;
                env->SetByteArrayRegion(image,0,rgba.size(),reinterpret_cast<const jbyte*>(rgba.data()));
                if (!env->ExceptionCheck()) env->SetObjectArrayElement(icons,i,image);
                env->DeleteLocalRef(image);
                if (env->ExceptionCheck()) return;
            }
        }
        std::copy(key.begin(),key.end(),output.begin()+4*i);
    }
    env->SetLongArrayRegion(keys,0,output.size(),output.data());
}
