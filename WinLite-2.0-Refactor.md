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

Base: WinNext `68cb50a`. The current overlay implements items 2 and 3. Android device verification remains open.

- [x] In `main`: Wine prefix access and the shared `GameSession` JNI lifecycle for starting, pausing, resuming, and stopping. The prefix stays reserved through save handling.
- [x] In `main`: native launch-environment rules and independent shortcut environment snapshots, including explicit empty lists and preservation when moving or updating a shortcut.
- [x] Item 2: resolve the container ID from the launch request and shortcut metadata. Share the Wine/Proton lookup across editors, container setup, and launch. The Android layer supplies installed package metadata; Core resolves translator choices, preset overrides, and exact or latest matching installed translator packages.
- [x] Item 3: build the desktop or shortcut command, arguments, Wine environment defaults, and driver environment in the shared launch path. Preserve the custom guest command and apply the same DXVK/VKD3D architecture guard in launch, shortcut editing, and relocation.
- [x] Host verification: native compilation, Kotlin/JNI bridge compilation, and focused checks for runtime resolution, translator versions, command formation, driver and environment precedence, and session lifecycle.
- [ ] Android module compilation and device verification. The Gradle wrapper could not download its distribution. No new repository tests or APK were added.
- [ ] Next: item 4, input handling and resource ownership.

Extract the archive into the WinNext repository root and run `sh delete.txt` to remove the two superseded launch-environment source paths.
