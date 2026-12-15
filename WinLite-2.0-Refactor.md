# WinLite 2.0 — план рефакторинга


## Границы ответственности

- **WinLite Core · C++20** управляет состоянием игровой сессии, доступом к префиксу Wine, выбором компонентов, окружением, гостевыми процессами и освобождением ресурсов.
- **Kotlin** отвечает за Compose, Android lifecycle, сервисы, чтение и запись настроек. Через JNI передаёт команды и получает состояние Core.
- **Rust** остаётся в Steam и XInput. Существующие реализации X11, Vulkan, LSFG, звука, MIDI, файлового движка и реестра Wine сохраняются.

Новый код размещать по назначению в `app/kotlin/wl/` и `app/native/` после подключения путей в Gradle и CMake. Сохранять идентификатор приложения и внешние точки входа.

## Текущий статус

По исходному плану на базе `560ab2fd` этапы 1–3 выполнены частично. Доступ к префиксу и правила окружения перенесены в C++20, JNI-обёртка гостевых процессов и инициализация OpenGL — в Kotlin. Сверить с рабочей веткой и продолжить с незавершённых пунктов.

Сохранить поведение ярлыков. Явно пустой список переменных отличается от отсутствующего. Новый ярлык хранит копию списка. Для старого ярлыка без копии перед изменением контейнера фиксируется прежний список. Обновление Steam, клонирование и перемещение сохраняют копию.

## Порядок работ

1. Завершить перенос запуска, паузы, продолжения и остановки в Core. Оставить один JNI API управления сессией.
2. Объединить правила выбора контейнера, Wine/Proton и FEXCore/Box64 для редакторов и запуска.
3. Завершить общий путь подготовки EXE, аргументов, окружения и драйверов для контейнера и ярлыка.
4. Упорядочить обработку ввода и освобождение ресурсов. Удерживать префикс до завершения записи сохранений.
5. Оставить в XServerDisplayActivity экран игры, события Android и передачу команд ядру.
6. Разобрать оставшиеся Java-классы по ответственности. Удалять только подтверждённые дубли и неиспользуемый код.
7. Перенести оставшуюся вычислительную логику ядра в C++20.
8. Перевести Activity, сервисы, View и JNI-обёртки на Kotlin с сохранением JNI-контрактов.
9. Перевести фоновые задачи Android на Coroutines с учётом времени жизни экрана и сессии.
10. Удалить заменённые реализации. Довести число собственных Java-файлов до нуля, исключая зависимости и сгенерированный код.
11. Провести итоговый аудит зависимостей, JNI, дублирования и границ ответственности Core.

## Implementation status

Base for the Kotlin migration: WinNext `c066b2a`, which includes item 6. Android device verification remains open.

- [x] In `main`: Wine prefix access and the shared `GameSession` JNI lifecycle for starting, pausing, resuming, and stopping. The prefix stays reserved through save handling.
- [x] In `main`: native launch-environment rules and independent shortcut environment snapshots, including explicit empty lists and preservation when moving or updating a shortcut.
- [x] Item 2: resolve the container ID from the launch request and shortcut metadata. Share the Wine/Proton lookup across editors, container setup, and launch. The Android layer supplies installed package metadata; Core resolves translator choices, preset overrides, and exact or latest matching installed translator packages.
- [x] Item 3: build the desktop or shortcut command, arguments, Wine environment defaults, and driver environment in the shared launch path. Preserve the custom guest command and apply the same DXVK/VKD3D architecture guard in launch, shortcut editing, and relocation.
- [x] Host verification: native compilation, Kotlin/JNI bridge compilation, and focused checks for runtime resolution, translator versions, command formation, driver and environment precedence, and session lifecycle.
- [ ] Android module compilation and device verification. The Gradle wrapper could not download its distribution. No new repository tests or APK were added.
- [x] Item 4: pause, focus loss, and exit share the Android input gate. Native X11 releases held keys and buttons and resets relative motion. Gamepad slots write neutral state and rumble stops.
- [x] Item 4: cancelling a touch clears its gesture state and pending click or hold callbacks. A cancelled gesture does not toggle a control or synthesize a tap.
- [x] Item 4: session shutdown stops input once and waits for input workers before closing gamepad mappings and the renderer. Core still holds the Wine prefix through resource cleanup and save handling.
- [x] Item 4 host verification: syntax-checked the native input files and verified key and button release, loopback mouse packets, input worker stop, and cancellation of range-control callbacks.
- [x] Item 5: `WinePrefixPreparation` owns prefix patches, wrapper and component files, and startup registry settings. `GuestGraphicsPreparation` owns graphics archives and the driver environment.
- [x] Item 5: `GameLaunchPreparation` prepares X11, audio, Wine and input components and hands them to the screen. The activity sends session commands, handles Android callbacks, and displays launch errors. Save finalization remains a session callback while Core owns the prefix.
- [x] Item 5 host verification: compiled the extracted Kotlin code with host shims and checked prefix installation order, component assembly, slot handoff, and cleanup when translator setup fails.
- [x] Item 6: reviewed 171 Java source files and recorded their responsibilities below. Checked Java and Kotlin callers, including Kotlin property syntax, Android manifests and XML, and native JNI bindings before removing dead code.
- [x] Item 6: `TranslatorPresetStore` owns the shared preferences and `.wbp` import/export used by Box64 and FEXCore. The managers provide their own built-in presets and environment values. Existing preference keys, preset IDs and export format are preserved.
- [x] Item 6: removed 19 unused Java methods and the fields only those methods used. No Java files need to be removed.
- [x] Item 6 host verification: parsed all 171 Java sources, compiled the Kotlin store and both Java managers against Android API stubs, and compared preset operations against the base revision. Tested 80 concurrent imports and checked that every record received a distinct ID.
- [ ] Item 6 Android compilation and device verification. The wrapper could not download Gradle 8.10.2 in the execution environment.

### Remaining Java responsibilities

| Responsibility | Packages | Java files |
|---|---|---:|
| Android entry points and lifecycle, screen controllers, settings and dialogs | Root package, `services`, `ui`, `contentdialog` | 19 |
| Container and shortcut data, save profiles, managed components and offline installation | `container`, `components`, `contents` | 25 |
| Shared utilities, platform and native adapters | `core` | 62 |
| Box64 and FEXCore preset definitions and editors | `box64`, `fexcore` | 6 |
| Guest filesystem, runtime and IPC, including MIDI | `xenvironment`, `xconnector`, `winhandler`, `midi` | 20 |
| Input, X11, rendering, frame generation and game views | `inputcontrols`, `xserver`, `renderer`, `lsfg`, `widget`, `math` | 34 |
| SteamGridDB artwork client | `steamgrid` | 5 |

Within `core`, Android services and settings adapters include `AppUtils`, `AudioOutputSettings` and `WinlatorFilesProvider`. File and component I/O include `FileUtils`, `Downloader` and `TarCompressorUtils`. Wine and process integration includes `WineInfo`, `WineRegistryEditor` and `ProcessSupervisor`. JNI adapters include `NativeFiles`, `NativeFileIndex`, `NativeWindows` and `NativeMetrics`. The remaining Java code supplies these entry points for the Android app and native libraries.

- [ ] Item 7: move the remaining Core computation to C++20.
- [ ] Item 8, in progress: migrated the main, onboarding, control editor and external controller binding activities, the foreground notification service, both X server renderer views, and the touchpad.
- [x] Item 8 JNI source migration: moved the remaining Java JNI owners to Kotlin, including registry and save profiles, downloads, process supervision, Direct XInput, the task manager, and the guest input handler.
- [x] Item 8 activity migration. The final item 10 update moved `XServerDisplayActivity` to Kotlin.
- [x] Item 8 host verification: compiled the Android Java and Kotlin sources against API 35 in a temporary build with native targets and asset downloads disabled. Compared the descriptors and flags of 161 JNI methods, checked native-to-Kotlin callbacks, and preserved all 29 JVM entry points and constants of `TouchpadView`. Exercised downloader verification, cancellation, and rollback and Wine registry commit and rollback through host JNI. Tested the archive on a clean checkout and on one with the first update applied.
- [ ] Item 8 device verification: exercise notification actions, game launch, X11 surface transitions, input and native callbacks on Android.

- [x] Item 9 uses coroutines for background screen work, notification exit, shared file operations, Steam tasks, metrics sampling and session audio. Screen and service jobs cancel with their owners. Committed installations and shared cache writes can finish after their initiating screen closes.
- [x] Item 9 keeps game preparation, Steam Cloud shutdown, guest drain, and save finalization in the session queue. The Wine prefix stays reserved until the save callback finishes. Dedicated workers handle the long-running native input, MIDI, Wine request and process event pumps.
- [x] Item 9 host checks covered session ordering, prefix reservation, cleanup after a failed pre-drain step, screen cancellation, and interruption of in-flight audio work. The debug Java and Kotlin sources compiled against Android API 35 in a temporary build with native targets and asset downloads disabled.
- [ ] Item 9 device verification includes exiting a Steam game during Cloud sync, saving after unexpected screen destruction, and leaving a screen during file transfer or catalog refresh.

- [ ] Item 10, in progress: on base `cc3166b`, replaced 20 Java sources with Kotlin and removed the originals. The X11 input adapter, renderer geometry, input math, and Windows handler packages now use Kotlin for all owned JVM sources. That update left 111 owned Java files.
- [ ] Item 10 continuation on `39a85d5`: removed 25 more Java files. Migrated the component catalog, sources and screen controller and the graphics settings and debug log adapters. Box64 and FEXCore now share the Kotlin preset model and Compose editor. Removed redundant wrappers and kept the existing preference keys and preset format. 86 owned Java files remain.
- [x] Item 10 continuation verification: compiled the debug Java and Kotlin sources against Android API 35 with native targets and asset downloads disabled. Host checks covered catalog matching and installation progress, graphics settings, existing presets, imports, and concurrent preset duplication.
- [ ] Item 10 continuation on `dab1925`: the base already includes the Kotlin HUD and input updates, leaving 79 owned Java files. Migrated nine more files covering defaults, audio settings, version ordering, text and stream utilities, callbacks, and X11 socket configuration. 70 owned Java files remain.
- [x] Item 10 host verification for this batch: compiled the replacements against Android API 35 and ran the same Java callers against the old and new implementations. Compared version ordering, audio overrides, text formatting, stream failures, callback behavior, and socket cleanup. Android device verification remains open.

- [ ] Item 10 continuation on `fabfdb5`: migrated 13 core classes to Kotlin and removed `EnvironmentManager`. Process launch now merges overrides into a local environment for each child. The migrated code covers environment values, process callbacks, the Wine registry, shortcuts, component lookup, log files, and graphics setup. 56 owned Java files remain.
- [x] Item 10 host verification for this batch: compiled the migrated Kotlin sources and Java callers, and built the relevant JNI libraries on Linux. Checked environment round trips, process isolation and exit callbacks, Wine registry persistence, Windows shortcuts, and video overrides. The Gradle wrapper could not download its distribution. Android compilation and device verification remain open.

- [ ] Item 10 continuation on `faf63c8`. The base includes the previous environment migration and has 46 owned Java files. Migrated eight files covering input bindings, control appearance and editor callbacks, button gradients, and the SteamGridDB API and response parsing. This leaves 38 owned Java files.
- [x] Item 10 host verification for this batch. Compiled the replacements against Android API 35 and checked them with the same Java caller used for the previous implementations. Compared key mappings and labels, appearance JSON, rendered mask pixels with host graphics fixtures, SteamGridDB response parsing and Retrofit request URLs. The Gradle wrapper could not download Gradle 8.10.2. Android build and device checks remain open.

- [ ] Item 10 continuation on `290dea8`. Replaced six Java classes with Kotlin covering file transfers, image decoding and saving, the download progress overlay, graphics settings, the Vulkan pacing layer, and Wine themes. This leaves 32 owned Java files.
- [x] Item 10 host verification for this batch. Compiled the replacements against Android API 35 and ran the same Java callers against both revisions. Checked native file transfers including cancellation and replacement, bitmap sampling and stream cleanup, settings serialization, Vulkan pacing and failed initialization, plus Wine registry values and wallpaper BMP output. The Gradle wrapper could not download Gradle 8.10.2. Android build and device checks remain open.

- [ ] Item 10 continuation on `7ecdc20`. Migrated TAR archive operations, Proton package management, D7VK wrapper installation, and ImageFS installation to Kotlin. Kept the archive link policies, Wine archive fallback, and installation callbacks. This leaves 28 owned Java files.
- [x] Item 10 host verification for this batch. Compiled the replacements against Android API 35 and ran the same Java callers against both revisions. JNI checks covered XZ and Zstandard round trips, archive entry mapping and progress, Proton installation and failed archive cleanup, bundled and installed D7VK wrappers, and successful and failed ImageFS installations with the home directory preserved. The Gradle wrapper could not download Gradle 8.10.2. Android build and device checks remain open.

- [ ] Item 10 continuation on `7f9cff7`. Migrated remote source preferences, the driver release catalog, and the Adrenotools driver manager to Kotlin. Kept the preference keys and driver metadata format. Catalog cache writes pair each response with its own ETag. This leaves 25 owned Java files.
- [x] Item 10 host verification for this batch. Compiled the replacements against Android API 35 and ran the same Java callers against both revisions. Checked preference round trips, repository address normalization, catalog pagination and deduplication, ETag revalidation and fallback under rate limiting, ZIP installation and rejection, bundled driver restoration, driver ordering and removal, and SHA-256 verification during download. The Gradle wrapper could not download Gradle 8.10.2. Android build and device checks remain open.

- [ ] Item 10 continuation on `80dd672`. Migrated the Android app utilities, shortcut broadcast receiver, and logcat capture to Kotlin. Removed the shortcut broadcast fallback for Android versions below the supported minimum of API 28. This leaves 22 owned Java files.
- [x] Item 10 host verification for this batch. Compiled the three replacements against Android API 35, compared their callable JVM signatures, and ran the same Java logcat harness against both revisions. The harness checked duplicate starts, callback output, restart, and invalid output paths. The Gradle wrapper could not download Gradle 8.10.2. Android build and device checks remain open.

- [ ] Item 10 continuation on `c4fa5a6`. Migrated six sources for file operations, executable artwork, save backups, Wine configuration, the launch preloader, and component profiles. Applied the previous three Java deletions, leaving 16 owned Java files. Icon and cover publishing now uses unique temporary files and an atomic replacement. Each preloader view keeps its own state while fading out.
- [x] Item 10 host verification for this batch. Compiled the replacements and the Java component manager against Android API 35 with platform fixtures, and built the Linux JNI library. The same Java checks passed on both revisions for file copies and links, backup creation and restore, retention, Wine startup settings, and component profiles. Additional host fixtures checked repeated overlays, launch delay, and successful and failed cover publication. Full Android build and device checks remain open.

- [ ] Item 10 continuation on `261dd32`. Migrated the component installer and guest launcher to Kotlin, leaving 14 owned Java files. Each component installation uses a private staging directory and publishes the completed package in one move. Bundled FEXCore routes DLLs and Unix libraries to their respective destinations. A stopped launcher cannot terminate a newer launch.
- [x] Item 10 host verification for this batch. Compiled the replacements and component source against Android API 35 with platform fixtures. Linux JNI checks covered concurrent XZ and Zstandard installs, duplicate releases, progress, DLL replacement, and failed-install cleanup. Launcher checks covered FEXCore layout and missing-library recovery, Box64EC installation, the ARM64EC registry, and launch termination. The Gradle wrapper could not download Gradle 8.10.2. Android build and device checks remain open.


- [ ] Item 10 continuation on `215515d`. Migrated the input-controls profile manager and profile model to Kotlin, leaving 12 owned Java files. Kept the `.icp` format, controller mappings, and lazy loading of elements and controllers. Unreadable profile metadata no longer blocks profile enumeration.
- [x] Item 10 host verification for this batch. Compiled the Kotlin replacements with the Java control element and controller against Android API 35. Compared the old and new implementations using the same Java harness and native file library. Checked bundled and legacy profiles, template filtering, lazy saves, controller bindings, early virtual gamepad detection, and profile creation, duplication, import, and removal. Also checked that malformed profiles are skipped and their file IDs are preserved. The Gradle wrapper could not download Gradle 8.10.2. Android build and device checks remain open.


- [ ] Item 10 continuation on `94c0ff7`. Migrated physical controller handling and container management to Kotlin, leaving 10 owned Java files. Kept controller preferences, binding serialization, trigger and D-pad behavior, container data, and the Wine template fallback. Container readers now get an independent list, failed creation cleans its directory, and activation replaces a dangling xuser link.
- [x] Item 10 host verification for this batch. Compiled the Kotlin replacements with the Java control element and container against Android API 35. Compared the old and new implementations with the same Java harness and host fixtures. Checked device filtering and blocking, trigger and D-pad events, bindings and reconnects, container creation and duplication, shortcut conversion, Wine DLL routing and fallback, and failure cleanup. The Gradle wrapper could not download Gradle 8.10.2. Android build and device checks remain open.

- [ ] Item 10 continuation on `2b3d037`. Migrated the desktop shortcut model and Android documents provider to Kotlin, leaving eight owned Java files. Preserved desktop launcher metadata, environment snapshots, pipeline caches, and the documents provider authority. Fixed the parent check for moving documents through the provider.
- [x] Item 10 host verification for this batch. Compiled both Kotlin replacements against Android API 35 with platform fixtures and compared their callable JVM signatures with the Java originals. Ran both versions against the same Java harness and Linux JNI shortcut and file-index libraries. Checked executable replacement, existing and captured environments, shortcut relocation and cache cleanup, document queries and search, filename collisions, document mutation, the provider toggle, and the move regression. The Gradle wrapper could not download Gradle 8.10.2. Android build and device checks remain open.

- [ ] Item 10 continuation on `1fbdd27`. Migrated the container settings model to Kotlin and removed the Compose extensions for Java properties. Preserved the container JSON format, runtime settings, and Java-callable signatures. Drive mappings can now be iterated repeatedly and each entry keeps its values after the iterator advances. Seven owned Java files remain.
- [x] Item 10 host verification for this batch. Compiled the model and container manager against Android API 35 with platform fixtures, compared the public JVM signatures and serialized settings with the Java version, and exercised legacy configuration loading, cache cleanup, creation, duplication, removal, and runtime fallback. The migrated shortcut also passed the Linux JNI checks for executable updates, environment snapshots, relocation, and pipeline cache cleanup. The Gradle wrapper could not download Gradle 8.10.2. Android build and device checks remain open.

- [ ] Item 10 continuation on `777f5b8`. Migrated the file manager controller to Kotlin, leaving six owned Java files. Preserved directory and drive navigation, Wine drive mappings, file operations, and game shortcuts. The paste conflict dialog now keeps the destination and clipboard action selected when the dialog opened. A completed move preserves newer clipboard entries.
- [x] Item 10 host verification for this batch. Compiled the replacement against Android API 35 and ran the same Java harness against both revisions with the Linux file and shortcut JNI library. Checked entry ordering, drive selection, requested directories, copy and move conflicts, cancellation, rename, delete, game launch shortcuts, and artwork cleanup. Also checked clipboard and destination changes while a conflict dialog is open, clipboard changes during a move, and paste after screen reactivation. Android build and device checks remain open.

- [ ] Item 10 continuation on `72b7ed1`. Migrated the game artwork repository to Kotlin, leaving five owned Java files. Preserved artwork filenames, preferences, shortcut sources, and the SteamGridDB search and ranking behavior. Each image save uses a private temporary file and an atomic replacement.
- [x] Item 10 host verification for this batch. Compiled the replacement against Android API 35. Compared the Java and Kotlin implementations using the same Java harness, local HTTP fixtures, Linux path JNI, and JVM image fixtures. Checked query matching, Steam and SteamGridDB routes, ranking and fallback, endpoint changes, cache and cooldowns, clone cleanup, image resizing, and preservation of existing files on a failed download. Also verified concurrent saves to the same destination and temporary file cleanup. Android build and device checks remain open.

- [ ] Item 10 continuation on `fd2542c`. Migrated the game library controller to Kotlin, leaving four owned Java files. Preserved view preferences, artwork actions, and shortcut actions. Artwork refreshes use the active shortcut list and runtime labels. A queued refresh cannot overwrite the result of a newer full reload.
- [x] Item 10 host verification for this batch. Compiled the replacement against Android API 35 and ran both revisions with the same Java harness, Android fixtures, and Linux path JNI. Checked drive resolution, preference migration, filtering callbacks, game launch, favorites, artwork request deduplication, user art, cloning, pin requests, export, and removal. Reproduced the stale list in the Java controller and confirmed the Kotlin controller keeps the newer list. Full Android compilation remains blocked by resolution of AGP 8.8.0. Device checks remain open.

- [ ] Item 10 continuation on `14da5fd`. Migrated the controls editor controller to Kotlin, leaving three owned Java files. Preserved the full-screen and in-game editor, profile switching, undo grouping, and binding and appearance changes. Icon imports replace files only after successful encoding, and stale picker results are ignored after a profile switch or release.
- [x] Item 10 host verification for this batch. Compiled the replacement against Android API 35 and ran the same Java harness against both revisions with host fixtures. Checked text debounce, slider previews and commits, settings and bindings, appearance edits, profile switching, icon selection and overrides, and editor exit. The Kotlin version also passed checks for invalid override images, narrow image scaling, and stale picker results. Full Android compilation remains blocked by resolution of AGP 8.8.0. Device checks remain open.

- [ ] Item 10 continuation on `7c5457e`. Migrated the on-screen control element to Kotlin, leaving two owned Java files. Preserved the .icp fields, appearance layers, rendering geometry, and input dispatch for buttons, D-pads, range controls, sticks, and trackpads. Converting a three-column range to a directional control now allocates all four binding slots.
- [x] Item 10 host verification for this batch. Compiled against Android API 35 and compared the Java-callable signatures, serialized settings, drawing operations and gradient masks, and input event traces using Android fixtures and the Linux build of the production input JNI. Checked legacy profile settings and reproduced the three-column conversion failure before verifying the fix. Full Android compilation remains blocked by resolution of AGP 8.8.0. Device checks remain open.

- [ ] Item 10 continuation on `367a65c`. Migrated `InputControlsView` to Kotlin. Kept the shared editor canvas, touchscreen and controller dispatch, and JNI touch layout caching. Removed the unused stick-only view mode. The editor grid uses a minimum spacing of one pixel at narrow widths. `XServerDisplayActivity.java` is the last owned Java source.

- [x] Item 10 host verification for this batch. Compiled the replacement, its control models, and the editor controller against Android API 35 with platform fixtures. The existing Java callers retain their callable signatures. Compared the old and new implementations with the same Java input harness. Checked keyboard and pointer events, wheel direction, virtual and physical gamepad state, touch routing through Linux JNI, and rendering the grid at 64 pixels wide. Full Android compilation remains blocked by resolution of AGP 8.8.0. Device checks remain open.

- [ ] Item 10 continuation on `405c0e1`. Moved renderer settings, the graphics sidebar callbacks, the FPS limiter, and LSFG settings from `XServerDisplayActivity` into `SessionGraphicsSettings` in Kotlin. The graphics panel keeps its existing renderer calls and storage keys. `XServerDisplayActivity.java` remains the only owned Java source.
- [x] Session graphics host verification. Compiled the Kotlin class against Android API 35 and ran 2,004 comparisons with the original Java methods and host fixtures. The comparisons covered shortcut and container precedence, stored FPS presets, graphics previews and commits, LSFG cache handling and rejection, renderer calls, and saved settings.
- [ ] Item 10 continuation on `405c0e1`. Moved captured mouse dispatch and playtime tracking into Kotlin. Kept the shared wheel path, fractional motion, button mappings, and playtime preference keys. Time accrues while the activity is resumed and play is active. The timer uses Android's monotonic clock and stops on pause or exit.
- [x] Captured mouse and playtime host verification. Compiled the Kotlin classes against Android API 35. Compared 2,500 captured mouse events with the original Java method using the Linux build of the input JNI. Checked launch counts, periodic saves, repeated start and stop calls, and excluded paused time with a controllable clock. Verified the Java activity retains its public and protected methods and all fields still in use.
- [x] Updated Kotlin callers to use the current container, shortcut, controls editor, component catalog, and GPU probe APIs. These call sites still used the signatures or nullability of the prior Java implementations.
- [x] Android module compilation. Both debug Java and Kotlin compilation passed against Android API 35 in a temporary build with native targets and asset downloads disabled. Device verification remains open.
- [x] Item 10 source migration complete on `405c0e1`. Replaced `XServerDisplayActivity.java` with Kotlin, retaining the manifest entry, Activity methods, notification exit, and renderer callbacks. The repository has zero owned Java sources.
- [x] Final item 10 verification. Compiled the debug Android sources against API 35 with native targets and asset downloads disabled. Compared the Activity's callable JVM signatures and checked the graphics, captured mouse, and playtime changes on the host. Android device verification remains open.

Extract the item 8 archive into the repository root. From a clean checkout at `c066b2a`, run `git apply remove-replaced-java.patch`. If the first item 8 archive was already applied, use `git apply remove-continuation-java.patch` to remove only the newly replaced Java sources.

Extract the item 10 continuation archive into the repository root at `dab1925`, then run `git apply remove-item-10-core-java.patch` to remove the nine replaced Java sources.

Extract this continuation archive into the repository root at `fabfdb5`, then run `git apply remove-item-10-runtime-java.patch` to remove the 14 obsolete Java sources.

Extract the input and SteamGridDB continuation archive into the repository root at `faf63c8`, then run `git apply remove-item-10-input-steamgrid-java.patch` to remove the eight replaced Java sources.

Extract the files and graphics continuation archive into the repository root at `290dea8`, then run `git apply remove-item-10-files-graphics-java.patch` to remove the six replaced Java sources.

Extract the runtime installation continuation archive into the repository root at `7ecdc20`, then run `git apply remove-item-10-runtime-install-java.patch` to remove the four replaced Java sources.

Extract the driver catalog continuation archive into the repository root at `7f9cff7`, then run `git apply remove-item-10-driver-catalog-java.patch` to remove the three replaced Java sources.

Extract the Android utilities continuation archive into the repository root at `80dd672`, then run `git apply remove-item-10-android-utilities-java.patch` to remove the three replaced Java sources.

Extract the files, saves, and launch continuation archive into the repository root at `c4fa5a6`. On a clean checkout, run `git apply remove-item-10-android-utilities-java.patch remove-item-10-files-saves-java.patch`. If the Android utilities deletion patch is already applied, apply only `remove-item-10-files-saves-java.patch`.

Extract the component and guest launcher continuation archive into the repository root at `261dd32`, then run `git apply remove-item-10-component-launcher-java.patch` to remove the two replaced Java sources.

Extract the input-controls profile continuation archive into the repository root at `215515d`, then run `git apply remove-item-10-input-profiles-java.patch` to remove the two replaced Java sources.

Extract the physical controller and container continuation archive into the repository root at `94c0ff7`, then run `git apply remove-item-10-controller-container-java.patch` to remove the two replaced Java sources.

Extract the shortcut and documents provider continuation archive into the repository root at `2b3d037`, then run `git apply remove-item-10-shortcut-provider-java.patch` to remove the two replaced Java sources.

Extract the container model continuation archive into the repository root at `1fbdd27`, then run `git apply remove-item-10-container-model-sources.patch` to remove the replaced Java model and the obsolete Compose property extensions.

Extract the file manager continuation archive into the repository root at `777f5b8`, then run `git apply remove-item-10-file-manager-java.patch` to remove the replaced Java controller.

Extract the artwork continuation archive into the repository root at `72b7ed1`, then run `git apply remove-item-10-artwork-java.patch` to remove the replaced Java repository.

Extract the game library continuation archive into the repository root at `fd2542c`, then run `git apply remove-item-10-library-controller-java.patch` to remove the replaced Java controller.

Extract the controls editor continuation archive into the repository root at `14da5fd`, then run `git apply remove-item-10-controls-editor-java.patch` to remove the replaced Java controller.

Extract the control element continuation archive into the repository root at `7c5457e`, then run `git apply remove-item-10-control-element-java.patch` to remove the replaced Java element.

Extract the input controls view continuation archive into the repository root at `367a65c`, then run `git apply remove-item-10-input-controls-view-java.patch` to remove the replaced Java view.

Extract the session input and playtime archive into the repository root at `405c0e1`. This archive includes the session graphics migration and restores the activity fields omitted from the earlier graphics archive.

### Cumulative item 10 archive

Extract `WinNext-item-10-405c0e1-final.zip` into the repository root at `405c0e1`. Run the matching command once from that root to remove the replaced Java activity.

| Starting files | Command |
|---|---|
| Clean checkout | `git apply remove-xserver-display-java.patch` |
| Graphics archive applied | `git apply migration/remove-xserver-display-java-after-graphics.patch` |
| Session input and playtime archive applied | `git apply migration/remove-xserver-display-java-after-session.patch` |
