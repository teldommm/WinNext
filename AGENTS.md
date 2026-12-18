все исправления в формате ЗИП архива для распаковки поверх исходника
НИКАКИХ ПЕРЕНОСОВ/КОСТЫЛЕЙ ДЛЯ СТАРОЙ ЛОГИКИ удаленной/устаревшей 
в оформлении все реализовывать строго на английском языке 
строго следовать основному оформлению винлайт при добавлении пунктов в уи

WinNext is a new project. Code that exists solely to migrate or preserve compatibility between app versions is dead code. Remove it when found and do not add it. This includes Android component aliases, legacy identifier fallbacks, data converters, and forwarding wrappers. Checkout cleanup for source ZIP overlays is a repository tool.

## Source layout

Keep closely related implementation files together. Create a subdirectory for a distinct responsibility, such as a separate library or shader set. Avoid speculative backend hierarchies and forwarding headers.
Keep the Vulkan renderer, driver loader, presentation helpers and vk_dispatch directly in app/native/renderer. Keep shader sources in renderer/shaders. Use renderer/hint for render-thread performance hints, renderer/pacer for the separate guest Vulkan layer, and renderer/lsfg for frame generation and its own pacing. Keep guest graphics configuration and GPU queries in app/native/graphics. X11 owns the adapter between its scene and the renderer.
When moving files, update CMake sources, includes, Kotlin packages and JNI bindings together. Preserve existing library boundaries.

## Source names

Kotlin packages follow the directories below app/kotlin, such as storage and runtime.x11. Import project symbols and use short names in code. Use app.resources.R for generated resources. Keep source namespaces independent of applicationId, provider authorities and persisted keys.
Use subsystem namespaces in C++ (for example renderer, x11, core and platform). Keep C entry points and JNI exports ABI-compatible. Update the manifest, generated Kotlin, R8 rules and Rust JNI class descriptors when renaming types.
