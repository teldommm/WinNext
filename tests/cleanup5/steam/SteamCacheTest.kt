package steam

import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

private class Gateway(var json: String, private val answer: Boolean = true) : SteamLibrarySync.Gateway {
    var requests = 0
    override fun snapshot() = json
    override fun packages(ids: List<Int>, tokens: List<Long>): Boolean { requests++; return answer }
    override fun apps(ids: List<Int>, tokens: List<Long>): Boolean { requests++; return answer }
    override fun tokens(ids: List<Int>) = emptyMap<Int, Long>()
}

fun main() {
    val directory = Files.createTempDirectory("steam-cache-test")
    try {
        val file = directory.resolve("cache.json").toFile()
        val now = 100000L
        val empty = """{"packages":[],"owned_apps":[]}"""
        val incomplete = """{"packages":[{"id":7,"flags":1,"pics_fetched":true,"depot_ids":[]}],"owned_apps":[{"id":9,"pics_fetched":false}]}"""
        val full = incomplete.replace("\"pics_fetched\":false", "\"pics_fetched\":true")
        val key = SteamLibrarySync.licenseFingerprint(JSONObject(full))
        check(key == "7:1")
        check(SteamLibrarySync.complete(JSONObject(empty), ""))
        check(!SteamLibrarySync.complete(JSONObject("{}"), ""))
        check(!SteamLibrarySync.complete(JSONObject(incomplete), key))
        check(!SteamLibrarySync.complete(JSONObject(full), "7:2"))

        check(SteamLibraryCache.publish(file, 42, key, full, now))
        val old = file.readText()
        val record = checkNotNull(SteamLibraryCache.read(file, 42))
        check(record.matches(42, key, now + 1))
        check(!record.matches(42, key, now + 6 * 60 * 60 * 1000))
        check(!record.matches(42, "7:2", now))
        check(SteamLibraryCache.read(file, 43) == null)
        check(!SteamLibraryCache.publish(file, 42, key, incomplete, now + 1))
        check(file.readText() == old)

        // Actual native write error, not merely a fabricated false return.
        Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("r-x------"))
        try {
            check(!SteamLibraryCache.publish(file, 42, "", empty, now + 2))
            check(file.readText() == old)
        } finally {
            Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"))
        }

        check(SteamLibraryCache.publish(file, 42, "", empty, now + 3))
        check(SteamLibraryCache.read(file, 42)?.matches(42, "", now + 3) == true)
        val sync = SteamLibrarySync()
        val gateway = Gateway(empty)
        sync.step(gateway, false, 0)
        check(sync.loading)
        sync.step(gateway, true, 1)
        check(!sync.loading && sync.error.isEmpty() && sync.progress == 100)
        check(gateway.requests == 0)
        sync.reset()
        sync.cacheUsable = { it == "" }
        sync.step(gateway, true, 2)
        check(sync.fromCache && !sync.loading)
        sync.reset()
        sync.cacheUsable = null
        gateway.json = incomplete
        repeat(3) { sync.step(gateway, true, 3L + it) }
        check(!sync.loading && sync.error.isNotEmpty())
        sync.reset()
        gateway.json = full
        repeat(3) { sync.step(gateway, true, 10L + it) }
        check(!sync.loading && sync.error.isEmpty())
        file.writeText("{broken")
        check(SteamLibraryCache.read(file, 42) == null)
        println("Steam cache: complete, incomplete, empty, changed fingerprint/account, TTL, invalid JSON, native write failure, PICS and cache reuse passed")
    } finally { directory.toFile().deleteRecursively() }
}
