package input.controls

import android.content.Context
import container.ContainerManager
import container.Shortcut
import input.InputDefaults
import runtime.guest.GuestProcesses
import storage.NativeLibraryIndex
import java.io.File

private const val KEY = InputDefaults.PROFILE

// Only explicit selections need rewriting. Games inheriting a selection follow their container.
internal data class ProfileUsage(val containers: Set<Int>, val games: Map<File, Int>) {
    companion object {
        fun read(manager: ContainerManager, id: Int): ProfileUsage {
            val owners = mutableSetOf<Int>()
            val games = linkedMapOf<File, Int>()
            for (container in manager.containers) {
                if (container.getExtra(KEY).toIntOrNull() == id) owners.add(container.id)
                NativeLibraryIndex.desktop(container.desktopDir) { file, text ->
                    if (text != null && Shortcut.storedExtras(text)[KEY]?.toIntOrNull() == id) {
                        games[file] = container.id
                    }
                }
            }
            return ProfileUsage(owners, games)
        }
    }

    fun replaceAndDelete(context: Context, id: Int, replacement: Int?): Boolean {
        val owners = (containers + games.values).toIntArray()
        return GuestProcesses.withContainerEdits(*owners) {
            val manager = ContainerManager(context)
            if (read(manager, id) != this) return@withContainerEdits false
            if (replacement != null && replacement > 0) {
                if (replacement == id || !ControlsProfile.getProfileFile(context, replacement).isFile) {
                    return@withContainerEdits false
                }
            }
            val edits = ProfileReplacement()
            for (owner in containers) {
                val container = manager.getContainerById(owner) ?: return@withContainerEdits false
                edits.add(container.getExtra(KEY)) { value ->
                    container.putExtra(KEY, value ?: "0")
                    container.saveSessionData()
                }
            }
            for ((file, owner) in games) {
                val game = Shortcut(manager.getContainerById(owner) ?: return@withContainerEdits false, file)
                val old = game.getExtra(KEY)
                if (old.toIntOrNull() != id) return@withContainerEdits false
                edits.add(old) { value -> game.saveLiveOptions(KEY to value) }
            }
            edits.commit(replacement, {
                android.util.Log.e("ProfileUsage", "Could not restore a profile assignment")
            }) { ControlsProfile.getProfileFile(context, id).delete() }
        } ?: false
    }
}
