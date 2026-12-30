package ui.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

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
}
