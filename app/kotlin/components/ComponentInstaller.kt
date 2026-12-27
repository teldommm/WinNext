package components

import app.resources.R
import ui.uiStr
import android.content.Context
import android.util.Log
import components.offline.RegValue
import container.Container
import runtime.guest.GuestProcesses
import java.io.File
import java.nio.file.Files

/**
 * Installs and removes the local Windows components in a container's prefix. Installation copies
 * the component's files into drive_c/windows/{system32,syswow64}, records DLL overrides in
 * user.reg, and journals everything so removal restores the prefix exactly.
 */
object ComponentInstaller {
    private const val TAG = "ComponentInstaller"
    private const val DLL_OVERRIDES = "Software\\Wine\\DllOverrides"
    private const val TYPE_NATIVE = "native,builtin"

    fun installedIds(container: Container): Result<Set<String>> = runCatching {
        val root = container.rootDir ?: error(uiStr(R.string.ui_container_is_not_saved))
        ComponentUndo.installedNames(root).toSet()
    }

    /**
     * Installs [component] into [container]'s prefix. [onProgress] gets 0..1, [onStage] a line for
     * what is happening. Returns null on success, else why it failed.
     */
    fun install(
        context: Context, container: Container, component: LocalComponent,
        onProgress: (Float) -> Unit = {}, onStage: (String) -> Unit = {},
    ): String? {
        val root = container.rootDir ?: return "noprefix"
        val wine = File(root, ".wine")
        if (!wine.isDirectory) return "noprefix"
        if (!GuestProcesses.acquireContainerEdit(container.id)) return "session"
        var staging: File? = null
        try {
            ComponentUndo.installedNames(root) // Refuse to mutate a prefix with damaged rollback data.
            if (!LocalComponents.ensureReady(context)) return "bundle"
            val entry = LocalComponents.list(context).firstOrNull { it.id == component.id }
                ?: return "missing:${component.id}"
            if (entry.legacyAsset != null) {
                staging = Files.createTempDirectory(context.cacheDir.toPath(), "wincomponents-").toFile()
            }

            onStage("files")
            val files = LocalComponents.files(context, entry, staging)
            val reinstalling = ComponentUndo.journalsFor(root, component.id).isNotEmpty()
            val journal = ComponentUndo.open(root, component.id)
            try {
                val windows = File(wine, "drive_c/windows")
                var done = 0
                for ((rel, file) in files) {
                    journal.placeSingle(file, windows, rel)
                    done++
                    onProgress(0.7f * done / files.size)
                }

                // Inside the journal, so removing the component restores the overrides too.
                onStage("registry")
                journal.commitRegistry(entry.overrides.map {
                    RegValue("HKCU", DLL_OVERRIDES, it, "sz", TYPE_NATIVE)
                })
            } catch (e: Exception) {
                runCatching { journal.close() }.onFailure { e.addSuppressed(it) }
                if (!reinstalling) {
                    runCatching { ComponentUndo.revert(root, component.id) }
                        .onFailure { e.addSuppressed(it) }
                }
                throw e
            }
            onProgress(1f)
            Log.i(TAG, "${component.id}: installed")
            return null
        } catch (e: Exception) {
            Log.e(TAG, "install ${component.id}", e)
            return e.message ?: e.javaClass.simpleName
        } finally {
            try {
                staging?.deleteRecursively()
            } finally {
                GuestProcesses.releaseContainerEdit(container.id)
            }
        }
    }

    /**
     * Removes [componentId] from [container]'s prefix, restoring the files and registry the
     * journal recorded. Returns null on success, else why it failed.
     */
    fun remove(
        container: Container, componentId: String,
        onProgress: (Float) -> Unit = {},
    ): String? {
        val root = container.rootDir ?: return "noprefix"
        val wine = File(root, ".wine")
        if (!wine.isDirectory) return "noprefix"
        if (!GuestProcesses.acquireContainerEdit(container.id)) return "session"
        try {
            ComponentUndo.installedNames(root)
            if (ComponentUndo.journalsFor(root, componentId).isEmpty()) return "nojournal"
            ComponentUndo.revert(root, componentId, onProgress)
            Log.i(TAG, "$componentId: removed")
            return null
        } catch (e: Exception) {
            Log.e(TAG, "remove $componentId", e)
            return e.message ?: e.javaClass.simpleName
        } finally {
            GuestProcesses.releaseContainerEdit(container.id)
        }
    }
}
