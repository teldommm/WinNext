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

Base: WinNext `459c576`. Items 1–4 are in this revision. The current overlay implements item 5. Android device verification remains open.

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
- [ ] Next: item 6, audit the remaining Java classes by responsibility and identify confirmed dead or duplicated code.

Extract the archive into the WinNext repository root. This stage has no source files to remove.
