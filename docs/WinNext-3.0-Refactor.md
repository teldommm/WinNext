WinNext 3.0 — Architecture & Repository Refactoring

Цель: сформировать компактную архитектуру проекта, устранить историческую структуру Winlator/CMOD, избыточную вложенность директорий, дублирование и мёртвый код.

Сохранить единый Gradle-модуль app и самостоятельную нативную библиотеку libwinlite_core.so. Все исходники приложения размещать внутри app/.

Целевая структура

WinNext/
├── .github/
├── app/
│   ├── kotlin/
│   │   ├── ui/
│   │   ├── bridge/
│   │   ├── runtime/
│   │   ├── container/
│   │   ├── components/
│   │   ├── graphics/
│   │   ├── audio/
│   │   ├── input/
│   │   ├── steam/
│   │   ├── storage/
│   │   └── platform/
│   ├── native/
│   │   ├── core/
│   │   │   ├── session/
│   │   │   ├── launch/
│   │   │   ├── wine/
│   │   │   ├── graphics/
│   │   │   ├── container/
│   │   │   ├── process/
│   │   │   ├── cpu/
│   │   │   └── save/
│   │   ├── jni/
│   │   ├── x11/
│   │   ├── renderer/
│   │   │   ├── vulkan/
│   │   │   └── lsfg/
│   │   ├── graphics/
│   │   ├── audio/
│   │   ├── midi/
│   │   ├── input/
│   │   ├── ipc/
│   │   ├── metrics/
│   │   ├── filesystem/
│   │   ├── steam/
│   │   ├── third_party/
│   │   └── CMakeLists.txt
│   ├── assets/
│   ├── res/
│   ├── libs/
│   ├── AndroidManifest.xml
│   ├── proguard-rules.pro
│   └── build.gradle
├── docs/
├── tools/
├── gradle/
├── AGENTS.md
├── LICENSE
├── README.md
├── build.gradle
├── settings.gradle
├── gradle.properties
├── gradlew
└── gradlew.bat

Именование

Текущее	Целевое

com.winlator.cmod	com.winlite
WinlatorApp	WinLiteApp
WinlatorFilesProvider	WinLiteFilesProvider
libwinlator.so	libwinlite_platform.so
libludashix11.so	libwinlite_x11.so
libwinlitesteam.so	libwinlite_steam.so
libwinlite_core.so	Сохранить
libwinlite_files.so	Сохранить
rootProject.name = "Winlator"	WinNext
applicationId = "com.winlite.bionic"	Сохранить


Физическое расположение Kotlin-файлов не должно повторять полный namespace. Например, com.winlite.ui.settings размещается в app/kotlin/ui/settings/.

## Progress

**Step 1 — Repository Cleanup: complete.** Moved the refactoring plan, README artwork, and Android SysVSHM build notes into `docs/`. Removed the applied Direct XInput patch, Kotlin migration file list, module-local Gradle configuration, duplicate Gradle Wrapper, and stale submodule metadata. Added Linux and Windows cleanup scripts for cumulative ZIP overlays.

**Step 2 — Dead Code Cleanup: complete** (confirmed before this refactor).

**Step 3 — Project Layout: complete.** The app sources, resources, assets, and manifest use the flattened layout under `app/`. Gradle and CI use the new paths.

**Step 4 — Core Integration: complete.** The engine is in `app/native/core/`. Its JNI and Kotlin bridges are in `app/native/jni/` and `app/kotlin/bridge/`. The `winlite_core` target still builds independently of X11.

**Step 5 — Kotlin Structure: complete.** The app uses one Kotlin source tree under `app/kotlin/`, with files grouped by responsibility. The Kotlin package migration is Step 8.

**Step 6 — Native Structure: complete.** CPU control, graphics, Vulkan, LSFG, input, IPC, metrics, and JNI have dedicated source paths. X11 lives under `app/native/x11/`. Native library renames are scheduled for Step 9.

**Step 7 — Third Party: complete.** Vendored native inputs are grouped under `app/native/third_party/`: Adrenotools and linkernsbypass, libarchive/xz/Zstandard, DXBC and SPIRV-Headers, X.Org protocol headers and cursor font, fmt, TinySoundFont, and the pinned llvm-mingw setup. References in CMake, Gradle, and host tools use the new paths. License files, APK notices, dependency versions, and guest asset paths are preserved.

**Step 8 — Namespace Migration: complete.** Kotlin, generated sources, Android components, provider authorities, broadcast actions, JNI exports and descriptors, and host bridge tests use `com.winlite`. The app ID is `com.winlite.bionic`. Removed the special case for the predecessor's private Wine drive path.

**Step 9 — Native Naming: complete.** The app builds and loads `libwinlite_platform.so`, `libwinlite_x11.so`, and `libwinlite_steam.so` by their new names. The Rust output, explicit Steam SONAME, and optional packaging target use the same Steam library name. The Core and file engine keep their existing library names.

**Step 10 — Naming Cleanup: complete.** The Gradle root project is WinNext. App and provider classes, UI resources, editor symbols, and internal X11 names use current terminology. The existing provider authority, saved settings, storage paths, guest environment variables, and X11 protocol identifiers retain their values. Removed the unused Compose environment-editor overload and cleanup for an obsolete graphics marker.

Repository filenames and folder names use descriptive names without the WinLite prefix. The bundled Vulkan wrapper is packaged as `graphics_driver/wrapper.tzst`.

**Step 11 — UI Architecture: complete.** The in-game sidebar lives under `app/kotlin/ui/session/sidebar/`. Session HUD controls and the in-game controls editor manage their views separately from `XServerDisplayActivity`. The container and shortcut editors share category navigation, HUD and startup choices, and soundfont discovery. Their video and compatibility pages are separated from editor navigation and save flows. Settings and management screens delegate preset selection, Wine debug channels, artwork sources, container properties, and controller listings to feature-specific components.

**Step 12 — Dependency Cleanup: implemented.** Wine preparation selects D7VK using the current runtime and catalog. Archive extraction no longer calls back into component installation. Session input, X11, shortcut relocation, notifications, preset export and system installation expose data or callbacks to their callers. Process rows, graphics choices, dialogs and messages belong to the UI. The app wires notification navigation and shutdown. The graphics codecs and repository model no longer depend on settings dialogs. Shared bounded reads and size formatting replace duplicate implementations. Removed unused direct dependencies and the unused Glide compiler.

Run `bash tools/test-dependencies.sh` to check layer imports and JNI exports. With Kotlin on PATH, pass the Android API jar and JVM org.json jar as arguments for the host regressions. Android build and device verification remain part of the final audit.

**Step 13 — Build System: implemented.** The Gradle catalog defines the Android plugin, Kotlin, toolchain and JVM dependency versions. ImageFS and Proton are checked and staged in the build directory. CMake keeps X11 sources and Vulkan shader generation in their respective directories. Rust shares the Android linker, API level and archiver selected by CMake and writes its outputs to the native build directory. GitHub Actions provisions the SDK packages, runs host checks and verifies the release APK before uploading it.

**Step 14 — Final Audit: implemented.** Corrected stale Adrenotools header paths and removed unused Fragment forwarding methods, one-time UI migrations and 18 Steam and X11 JNI exports without app declarations. The release audit verifies the APK signature and application ID, the packaged AArch64 libraries and runtime assets, and the JNI exports used by the compiled Kotlin classes. Core is checked for dependencies on X11 and Steam.

### Applying a cumulative update

For a patch archive, apply the cumulative Git patch from the base commit listed with the ZIP. Check it with `git apply --check` first.

For a source overlay, extract the ZIP into the repository root, then run `bash tools/remove-obsolete-files.sh` on Linux or `powershell -File tools/remove-obsolete-files.ps1` on Windows. The cleanup removes relocated originals that match the shipped versions and reports any locally edited copies for review.

Порядок работ

1. Repository Cleanup. Очистить корень репозитория от старых патчей, артефактов миграции, локальных конфигураций, дублирующих Gradle Wrapper и ненужных файлов. Перенести документацию в docs/.
2. Dead Code Cleanup. Удалить подтверждённые неиспользуемые классы, функции, ресурсы, assets, зависимости и заменённые реализации. Учитывать динамическую загрузку и JNI.
3. Project Layout. Устранить app/src/main/. Перенести Kotlin, нативные исходники, ресурсы, assets и Manifest непосредственно в app/. Обновить Gradle sourceSets, CMake и CI.
4. Core Integration. Перенести core/engine/ в app/native/core/, нативный Bridge в app/native/jni/, Kotlin Bridge в app/kotlin/bridge/. Удалить старые директории.
5. Kotlin Structure. Объединить деревья Kotlin. Ликвидировать java/com/winlator/cmod/ и kotlin/wl/. Распределить содержимое исторических пакетов core, widget, contentdialog, xenvironment по функциональному назначению.
6. Native Structure. Полностью ликвидировать cpp/winlator/. Распределить управление CPU, Vulkan, ввод, IPC, метрики, графику и JNI по соответствующим подсистемам. Устранить историческую директорию ludashix11/.
7. Third Party. Изолировать сторонние зависимости, библиотеки и поставляемые исходники. Упорядочить Adrenotools, LLVM-зависимости, архивные библиотеки и остальные внешние компоненты. Сохранить лицензии.
8. Namespace Migration. Заменить com.winlator.cmod на com.winlite. Обновить импорты, JNI-символы, Manifest, ProGuard, Gradle namespace, ссылки на ресурсы и строковые идентификаторы классов.
9. Native Naming. Переименовать собственные нативные библиотеки согласно целевой схеме. Обновить CMake, Cargo, SONAME, System.loadLibrary, dlopen и внутренние зависимости после проверки совместимости.
10. Naming Cleanup. Устранить устаревшие внутренние обозначения Winlator, CMOD, Ludashi, wl, V2 и Compat, где они потеряли смысл.
11. UI Architecture. Организовать Compose-интерфейс по функциональности. Разгрузить XServerDisplayActivity, редакторы контейнеров и ярлыков, экраны настроек и управления. Объединить повторяющиеся UI-компоненты.
12. Dependency Cleanup. Устранить циклические зависимости, дублирующие утилиты, неиспользуемые зависимости и смешение ответственности между UI, платформой и Core.
13. Build System. Упростить Gradle и CMake, централизовать версии зависимостей, убрать устаревшие пути и дублирующие конфигурации. Актуализировать GitHub Actions.
14. Final Audit. Проверить итоговую структуру, JNI-контракты, зависимости, ресурсы и отсутствие устаревших реализаций. Выполнить полную сборку APK и необходимые проверки.

Общие правила обоих этапов

- Сохранять компактную архитектуру и короткие пути для удобства работы в Termux.
- Не создавать дополнительные Gradle-модули без практической необходимости.
- Не создавать директории winlite/ вместо удалённых winlator/.
- Не создавать временные обёртки, заглушки и костыли совместимости для устаревшей логики.
- Не создавать универсальные директории-свалки без чёткой ответственности.
- Не переписывать рабочие подсистемы исключительно ради изменения структуры.
- Treat WinNext as a new project with application ID `com.winlite.bionic`. Preserve the current project's data and active external contracts.
- Code whose only purpose is migration or compatibility between app versions is dead code. Remove it when found. Do not add Android component aliases, legacy identifier fallbacks, data converters, or forwarding wrappers for this purpose.
- The source ZIP cleanup removes relocated repository files. It runs in the checkout, outside the app.
- Не переименовывать вслепую переменные окружения, пути Wine, ключи настроек и внешние библиотеки.
- Сохранить авторские уведомления и лицензии.
- Выполнять сборку после существенных изменений, тесты — по необходимости.
- Все изменения предоставлять накопительным ZIP-архивом с патчем git ИЛИ архивом поверх исходника + список файлов на удаление.
- После каждого этапа обновлять план, фиксировать выполненные изменения и оставшиеся задачи.


---

Очерёдность выполнения

Этап	Статус

WinLite 2.0 — Kotlin Migration	✅ Завершён
WinLite Core 1.0 — Native Engine	✅ Базовая реализация завершена
WinLite Core 1.1 — Finalization & JNI Cleanup	Следующий этап
WinNext 3.0 — Architecture & Repository Refactoring	Steps 1–14 implemented


Сначала доводим до ума логику и границы ответственности, затем окончательно упорядочиваем физическую структуру проекта.
