package com.winlator.cmod.container

import com.winlator.cmod.core.NativeFileIndex
import com.winlator.cmod.core.FileUtils
import android.content.Context
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.core.RuntimeSelection
import com.winlator.cmod.core.WineInfo
import com.winlator.cmod.directaudio.DirectAudioDriver
import com.winlator.cmod.steam.SteamGames
import com.winlator.cmod.ui.library.HomeShortcuts
import java.io.File

/**
 * Shared logic for moving shortcuts between containers: the shortcut editor's container switch
 * (ShortcutEditorV2.changeContainer) and the container deletion flow (ContainersSettingsScreen),
 * which offers to salvage a dying container's games instead of deleting them with it.
 */
object ShortcutRelocation {

    /**
     * Architecture guard for a shortcut that now lives in [target]: DXVK/VKD3D builds with
     * "arm64ec" in the name only run on arm64 (WoW) Wine, and DirectAudio ships arm64ec-only
     * builds — a shortcut's own extras naming either would break (broken rendering / no audio)
     * on any other container. Rewrites the moved shortcut's own config to the target
     * container's choice; XServerDisplayActivity applies the same fallback at launch, so this
     * mostly keeps the stored settings honest.
     */
    fun sanitizeForContainer(shortcut: Shortcut, target: Container, wine: WineInfo): Boolean {
        val selected = shortcut.getExtra("dxwrapperConfig")
        val wrapper = RuntimeSelection.wrapperConfig(wine.isArm64EC, selected, target.dxWrapperConfig)
        var changed = wrapper != selected
        if (changed) shortcut.putExtra("dxwrapperConfig", wrapper)
        if (DirectAudioDriver.isSelected(shortcut.getExtra("audioDriver")) &&
                DirectAudioDriver.flavorOf(wine.identifier()) == null) {
            shortcut.putExtra("audioDriver", null)
            changed = true
        }
        return !changed || shortcut.saveData()
    }

    fun prepareMove(shortcut: Shortcut, target: Container, wine: WineInfo): Boolean {
        if (!sanitizeForContainer(shortcut, target, wine)) return false
        if (shortcut.getExtra("steamAppId").toIntOrNull() == null) return true
        shortcut.putExtra("steamConfigured", "0")
        return shortcut.saveData()
    }

    fun rebindSteam(shortcut: Shortcut, context: Context, target: Container) {
        shortcut.getExtra("steamAppId").toIntOrNull()?.let { steamId ->
            context.getSharedPreferences("steam-settings", 0)
                .edit().putInt("steam-container-$steamId", target.id).apply()
            SteamGames.changed()
        }
    }

    /**
     * Moves every shortcut of [from] into [target], called right before [from] is deleted.
     * Returns moved/skipped counts; a shortcut is skipped when the target already has a
     * .desktop with the same name (nothing to merge — the user is told how many were lost).
     */
    fun moveAll(from: Container, target: Container, context: Context): Pair<Int, Int> {
        var moved = 0
        var skipped = 0
        val contents = ContentsManager(context).apply { syncContents() }
        val wine = RuntimeSelection.wine(context, contents, target.wineVersion)
        val files = NativeFileIndex.entries(from.desktopDir) ?: return 0 to 0
        for (file in files) {
            if (!file.name.endsWith(".desktop")) continue
            val dst = File(target.desktopDir, file.name)
            if (dst.exists()) { skipped++; continue }
            val shortcut = Shortcut(from, file)
            if (!shortcut.cloneToContainer(target) || !dst.isFile()) {
                throw java.io.IOException("Could not copy ${file.name} to the target container")
            }
            val movedShortcut = Shortcut(target, dst)
            if (!prepareMove(movedShortcut, target, wine)) {
                if (!FileUtils.delete(dst)) throw java.io.IOException("Could not discard ${dst.name}")
                throw java.io.IOException("Could not prepare ${dst.name} in the target container")
            }
            rebindSteam(movedShortcut, context, target)
            HomeShortcuts.updatePinned(context, movedShortcut)
            moved++
        }
        return moved to skipped
    }
}
