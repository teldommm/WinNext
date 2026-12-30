package ui.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test
import ui.filemanager.GameShortcuts

class GameSearchTest {
    private val storage = File("/storage/test")

    private fun groups(vararg paths: String) =
        groupGames(storage, paths.map { File(storage, it) }).associate { group ->
            group.directory.relativeTo(storage).path to
                group.executables.map { it.relativeTo(group.directory).path }.toSet()
        }

    @Test fun nestedBuildsAndSiblingToolsShareOneRoot() {
        val expected = setOf("SB/Binaries/Win64/SB.exe", "_original/SB.exe", "_crack/SB.exe")
        val paths = expected.map { "Download/Games/Stellar/$it" }
        for (order in listOf(paths, paths.reversed())) {
            assertEquals(mapOf("Download/Games/Stellar" to expected), groups(*order.toTypedArray()))
        }
    }

    @Test fun adjacentGamesAndLooseExecutablesRemainSeparate() {
        assertEquals(
            mapOf(
                "Download" to setOf("setup.exe"),
                "Download/Games/A" to setOf("bin/x64/play.exe", "bin/dx12/play.exe"),
                "Download/Games/B" to setOf("play.exe", "Other/setup.exe")
            ),
            groups("Download/setup.exe", "Download/Games/A/bin/x64/play.exe",
                "Download/Games/A/bin/dx12/play.exe", "Download/Games/B/play.exe",
                "Download/Games/B/Other/setup.exe")
        )
    }

    @Test fun nestedExecutablesWithoutLauncherStayTogether() {
        assertEquals(
            mapOf("Games/A" to setOf("Client/start.exe", "Editor/start.exe")),
            groups("Games/A/Client/start.exe", "Games/A/Editor/start.exe")
        )
    }

    @Test fun groupingDoesNotDependOnDisplayNames() {
        assertEquals(
            setOf("Download/Games/Игра", "Games/Игра"),
            groups("Download/Games/Игра/game.exe", "Games/Игра/game.exe").keys
        )
    }

    @Test fun launcherAtGameRootPrecedesSameNamedBackup() {
        val main = File(storage, "Games/Title/Title.exe")
        val backup = File(storage, "Games/Title/_original/Title.EXE")
        val group = groupGames(storage, listOf(backup, main)).single()
        assertEquals(listOf(main, backup), group.executables)
    }

    @Test fun automaticScanListsRemovableDownloadsThenPrimaryOnce() {
        val usb = File("/storage/usb")
        val downloads = File(storage, "Download")
        assertEquals(listOf(usb, downloads, storage), scanLocations(null, storage, downloads, listOf(usb, usb)))
        assertEquals(listOf(storage), scanLocations(null, storage, null, emptyList()))
        assertEquals(listOf(downloads), scanLocations(downloads, storage, downloads, listOf(usb)))
    }

    @Test fun extraFolderKeepsOldOrderAndDistinctBuildsWithoutDuplicatePaths() {
        val game = File(storage, "Games/A/game.exe")
        val other = File(storage, "Games/A/_original/game.exe")
        val original = GameResults(listOf(game), partial = true)
        val more = GameResults(listOf(other, game), partial = false)
        val merged = mergeGameResults(original, more)
        assertEquals(GameResults(listOf(game, other), true), merged)
        assertEquals(merged, mergeGameResults(merged, more))
    }

    @Test fun partialImportOnlyRemovesSuccessfullyAddedFiles() {
        val added = File(storage, "Games/A/game.exe")
        val failed = File(storage, "Games/B/game.exe")
        val skipped = File(storage, "Games/C/game.exe")
        val result = GameResults(listOf(added, failed, skipped), false)
        assertEquals(listOf(failed, skipped), result.without(setOf(added)).files)
    }

    @Test fun scanKeepsLaunchOptionsAndSeparatesHelpers() {
        val dir = File(storage, "Download/Games/Red Dead Redemption 2")
        val launcher = File(dir, "Launcher.exe")
        val main = File(dir, "RDR2.exe")
        val tools = listOf("UnityCrashHandler64.EXE", "crashpad/release/crashpad_handler.exe",
            "crs-handler.exe", "unins000.exe", "Voice Editor/Miside Voice Editor.exe").map { File(dir, it) }
        val result = gameBatch(storage, tools + listOf(launcher, main, main), false)
        assertEquals(listOf(GameFolder(dir, listOf(main))), result.visibleGroups(false, emptySet()))
        val all = result.visibleGroups(true, emptySet()).single()
        assertEquals(dir, all.directory)
        assertEquals(listOf(main, launcher), all.executables.take(2))
        assertEquals(tools.toSet(), all.executables.drop(2).toSet())
        assertEquals(7, result.files.size)
        assertEquals(listOf(launcher), result.without(setOf(main)).visibleGroups(false, emptySet()).single().executables)
    }

    @Test fun manualReviewNeverHidesExplicitSelections() {
        val chosen = listOf(File(storage, "setup.exe"), File(storage, "UnityCrashHandler.exe"))
        val result = GameResults(chosen, false)
        assertEquals(chosen, result.visibleGroups(false, emptySet()).flatMap { it.executables })
    }

    @Test fun copiesAndToolsStayInsideTheirOwnInstallation() {
        val dir = File(storage, "Download/games/Stellar.Blade.Complete.Edition-InsaneRamZes")
        val main = File(dir, "SB/Binaries/Win64/SB-Win64-Shipping.exe")
        val backup = File(dir, "_original/SB-Win64-Shipping.exe")
        val extra = File(dir, "_crack/SB-Win64-Shipping.exe")
        val uploader = File(dir, "SB/Binaries/Win64/crs-uploader.exe")
        val another = File(storage, "Download/1DMP/Torrents/Stellar.Blade.Complete.Edition-InsaneRamZes")
        val copy = File(another, "SB/Binaries/Win64/SB-Win64-Shipping.exe")
        val secondTool = File(another, "SB/Binaries/Win64/crs-handler.exe")
        val mixed = listOf(backup, uploader, copy, secondTool, extra, main)
        for (input in listOf(mixed, mixed.reversed())) {
            val result = gameBatch(storage, input, false)
            val shown = result.visibleGroups(false, emptySet())
            assertEquals(mapOf(dir to listOf(main), another to listOf(copy)),
                shown.associate { it.directory to it.executables })
            val all = result.visibleGroups(true, emptySet())
            assertEquals(2, all.size)
            assertEquals(mixed.toSet(), all.flatMap { it.executables }.toSet())
            assertEquals(setOf(copy, secondTool), all.single { it.directory == another }.executables.toSet())
            assertEquals(main, all.single { it.directory == dir }.executables.first())
        }
    }

    @Test fun directlyScanningInstallKeepsBackupBesideNestedBuild() {
        val dir = File(storage, "Games/Stellar")
        val backup = File(dir, "_original/SB-Win64-Shipping.exe")
        val main = File(dir, "SB/Binaries/Win64/SB-Win64-Shipping.exe")
        val result = gameBatch(dir, listOf(backup, main), false)
        assertEquals(listOf(main), result.visibleGroups(false, emptySet()).single().executables)
        assertEquals(listOf(main, backup), result.visibleGroups(true, emptySet()).single().executables)
    }

    @Test fun selectedExtraRemainsVisibleUntilDeselected() {
        val dir = File(storage, "Games/A")
        val main = File(dir, "A.exe")
        val helper = File(dir, "crs-uploader.exe")
        val result = gameBatch(dir, listOf(main, helper), false)
        assertEquals(listOf(main, helper), result.visibleGroups(false, setOf(helper)).single().executables)
        assertEquals(listOf(main), result.visibleGroups(false, emptySet()).single().executables)
        val toolsOnly = result.without(setOf(main))
        assertEquals(emptyList<GameFolder>(), toolsOnly.visibleGroups(false, emptySet()))
        assertEquals(listOf(helper), toolsOnly.visibleGroups(true, emptySet()).single().executables)
    }

    @Test fun looseGamesAndDifferentLaunchTargetsStayAvailable() {
        val download = File(storage, "Download")
        val loose = File(download, "One.exe")
        val launcher = File(download, "Launcher.exe")
        val game = File(download, "Games/Title")
        val a = File(game, "DX11.exe")
        val b = File(game, "DX12.exe")
        val result = gameBatch(download, listOf(launcher, loose, b, a), false)
        val shown = result.visibleGroups(false, emptySet())
        assertEquals(3, shown.size)
        assertEquals(setOf(loose, launcher, a, b), shown.flatMap { it.executables }.toSet())
    }

    @Test fun realTitlesWithCrashOrPatchAreKept() {
        val title = File(storage, "Games/Arcade/Crash Bandicoot.exe")
        assertEquals(false, isAuxiliary(title))
        assertEquals("Patchwork", GameShortcuts.displayName(File(storage, "game/Patchwork.exe")))
        assertEquals("RDR2", GameShortcuts.displayName(File(storage, "game/RDR2.exe")))
        assertEquals("My Title", GameShortcuts.displayName(File(storage, "Games/My.Title/game/bin/x64/Launcher.exe")))
    }

    @Test fun incrementalBatchesKeepPathsAndDoNotDuplicateFiles() {
        val a = File(storage, "Download/Games/A/play.exe")
        val b = File(storage, "Games/B/play.exe")
        val first = gameBatch(File(storage, "Download"), listOf(a), false)
        val second = gameBatch(storage, listOf(b), true)
        val result = mergeGameResults(first, second)
        assertEquals(listOf(a, b), result.files)
        assertEquals(listOf(a.parentFile, b.parentFile), result.visibleGroups(false, emptySet()).map { it.directory })
        assertEquals(true, result.partial)
        assertEquals(result, mergeGameResults(result, second))
    }
}
