# WinLite Core 1.1 verification

Base revision `358f391b37dfda0a6a12ad4e019c1a245f09a2f3` on WinNext `main`.

| Plan item | Implementation |
| --- | --- |
| 1. JNI cleanup | Reviewed all 119 Core entry points across the 16 bridge files. The resulting Core exports 70 methods. Removed elementary settings comparisons, path and asset name formatting, editor input filtering, and redundant query methods. |
| 2. Container fixes | Creation, duplication, deletion, and edits report actual results. Existing containers are protected by a native session lease. A failed drain prevents edits to the affected container while guest processes are still present. |
| 3. Container architecture | Kotlin uses the same JSON configuration for saving and copying settings. Clones receive a new identity and copy their settings and shortcut metadata. A staged copy is published only after configuration and shortcut writes succeed. |
| 4. Wine prefix | A single native preparation plan selects wrapper, archive, component, and DLL restoration operations. Kotlin performs Android asset access and applies the plan. |
| 5. Wine registry | Core generates registry changes for system tweaks, component overrides, services, and joystick settings. Kotlin applies each set through the indexed registry editor and manages Wine drive links. |
| 6. Graphics runtime | The native graphics pass applies DXVK, VKD3D, GPU spoofing, and Vulkan fallback using the Android driver's probe result. A failed custom driver probe removes its environment before system Vulkan is selected. |
| 7. Guest launcher | Core decides translator installation from the configured versions and actual files. Kotlin prepares Box64 and FEXCore before launch and verifies the ARM64EC registry choice. |
| 8. Error handling | Extraction, required copies, and installation marker writes propagate failures. Interrupted Wine prefix and translator preparation is retried at the next launch. CNC-DDraw gets its configuration path on every applicable launch. |
| 9. Bridge consolidation | Prefix and graphics preparation use batched calls. X11-specific detection and registry choices live with the app's display preparation. Core keeps session ordering and process ownership and has no link dependency on the X11 renderer. |
| 10. Audit | Build and validation cover ARM64 Android packaging, JVM and ELF JNI bindings, and host regression tests. |

## JNI inventory

| Bridge | Baseline | Updated |
| --- | ---: | ---: |
| Audio settings | 3 | 3 |
| Companion | 1 | 1 |
| Component lifecycle | 1 | 1 |
| Container rules | 11 | 7 |
| Game session | 5 | 5 |
| Gamepad mode | 2 | 2 |
| Graphics | 14 | 9 |
| Guest launcher | 4 | 2 |
| Launch environment | 12 | 11 |
| Launch policy | 7 | 3 |
| Process | 4 | 4 |
| Process supervisor | 3 | 3 |
| Runtime selection | 10 | 9 |
| Save manager | 6 | 6 |
| Save rules | 2 | 2 |
| Wine prefix | 34 | 2 |
| **Total** | **119** | **70** |

## Validation

- Built the `arm64-v8a` debug APK with Android SDK 35 and NDK 29.0.14206865.
- Verified the APK signature and confirmed its Core library, Wine/ImageFs assets, and XInput DLLs are packaged.
- Matched all 70 exported Core JNI symbols to the compiled JVM declarations and compared the descriptors for the four preparation entry points.
- Ran native regression tests for repeated CNC-DDraw launches, DLL and registry rules, Vulkan fallback, translator reinstall decisions, and mutual exclusion between a session and container edits.
- Applied the source overlay to a fresh checkout of the base revision and compared the changed files byte for byte.

Device validation remains open for Android UI behavior, actual Wine launches, custom GPU drivers, Steam, and controllers.

### Run the host regression test

From the repository root on Linux, with a C++20 compiler:

```sh
c++ -std=c++20 -Wall -Wextra -Werror -fsanitize=undefined -pthread \
  -Icore/engine -Iapp/src/main/cpp -Iapp/src/main/cpp/ludashix11 \
  core/tests/preparation_test.cpp core/engine/wine/wine_prefix.cpp \
  core/engine/graphics/graphics_config.cpp core/engine/launch/launch_engine.cpp \
  core/engine/launch/guest_launcher.cpp core/engine/container/container_rules.cpp \
  core/engine/session/game_session.cpp core/engine/process/process_runtime.cpp \
  app/src/main/cpp/ludashix11/base/owned_descriptor.cpp -ldl -o /tmp/winlite-firstcore-test
/tmp/winlite-firstcore-test
```
