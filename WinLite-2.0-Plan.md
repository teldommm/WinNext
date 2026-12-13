# WinLite 2.0 — план перехода на C++20, Kotlin и Rust

Цель — постепенно заменить собственный Java-код WinLite. Ядро на C++20 управляет игровой сессией. Kotlin отвечает за Compose, жизненный цикл Android, системные сервисы и вызовы JNI. Steam-клиент остаётся на Rust.

Работать в отдельной ветке. Сохранить X11, Vulkan, LSFG, файловый движок и реестр Wine.

| Этапы | Работа | Ожидаемый результат |
|---|---|---|
| 1 | Создать WinLite Core, единый JNI API и менеджер сессий. | Запуск, пауза, продолжение и остановка проходят через один API. |
| 2 | Объединить управление конфигурацией, контейнерами и выбором Wine, Proton, FEX и Box64. | Существующие контейнеры и настройки открываются без миграции. |
| 3 | Перенести подготовку запуска, переменных окружения и графических драйверов в ядро. | Работает запуск из контейнера и по ярлыку. |
| 4 | Объединить обработку ввода, управление ресурсами и передачу событий. | Отмена жеста и остановка сессии освобождают кнопки, потоки и дескрипторы. |
| 5 | Упростить XServerDisplayActivity и удалить заменённые реализации после проверки совместимости. | Activity передаёт команды ядру и отображает состояние сессии. |
| 7 | Провести аудит оставшихся Java-классов, включая. | Для каждого класса выбрано действие — перенос на Kotlin или C++, либо удаление. |
| 7 | Перенести вычислительную логику ядра на C++20. |
| 8 | Перевести Activity, сервисы, View и JNI-обёртки на Kotlin. | Сохранены поведение интерфейса и сигнатуры JNI. |
| 9 | Перевести фоновые задачи Android на Kotlin Coroutines. | Задачи отменяются при завершении соответствующего экрана или сессии. |
| 10 | Удалить заменённые Java-реализации.|
| 11 | Проверить зависимости, JNI| Проверены запуск игр, ввод, сохранения и завершение сессии.|

Сторонние Java-библиотеки и сгенерированный код в подсчёт не входят. Android-часть на Kotlin продолжает работать через ART.

После каждого этапа компилировать изменённые файлы и запускать профильные тесты без сборки APK. Финальную проверку на Android провести отдельно в конечных этапах.

## Implementation status

Base revision: `560ab2fd`. This archive includes both the session-access and launch-environment changes.

- [x] Stage 1 (partial): moved exclusive container access for Wine sessions and prefix edits to C++20. Replaced the Java guest-process JNI class with Kotlin and kept the container reserved through normal shutdown and save handling.
- [x] Stages 2–3 (launch environment): centralized selection of stored variables, driver defaults, CPU topology, Wine sync defaults, and launch-time overrides in C++20. The launch path and editors use the same stored environment rules.
- [x] Shortcut creation: save a copy of the complete environment variable list from the container in each new library shortcut, including an explicit empty list. Steam updates keep the saved copy, and cloning or moving preserves it.
- [x] Older shortcuts: when a container's environment changes, capture the previous effective list for existing desktop shortcuts without a saved list. Values from before this feature cannot be reconstructed if they were never stored.
- [x] Java cleanup: removed the old session gate and guest-process facade. Moved active OpenGL driver initialization into Kotlin and removed the separate legacy environment resolver and the shortcut's live reset to container variables.
- [ ] Remaining: runtime and translator selection, full session lifecycle migration, and Android device validation.

The edited C++ and Kotlin integration was checked on the host. Android compilation stopped while downloading Gradle. No APK or new repository tests were added.

## Files to delete

After extracting the archive in the repository root, run `sh delete.txt`. The file contains one `rm` command with the three replaced Java paths.
