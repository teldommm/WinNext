package steam.artwork

import storage.NativeFiles
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

/** Serializes only publication/removal of artwork, never network or decoding work. */
internal object ArtworkPublication {
    @Synchronized
    fun <T> locked(action: () -> T): T = action()

    /** The optional fallback must never displace a banner already published by the library. */
    fun publishFallback(temporary: Path, destination: File, allowed: () -> Boolean): Boolean = locked {
        if (!allowed() || !Files.notExists(destination.toPath(), NOFOLLOW_LINKS)) return@locked false
        try {
            NativeFiles.renameNoReplace(NativeFiles.path(temporary.toFile()), NativeFiles.path(destination))
        } catch (_: IOException) {
            // Some Android shared-storage FUSE implementations reject RENAME_NOREPLACE.
            // App banner writers share this lock; recheck while holding it. The fallback
            // is atomic but external writers not participating in this lock may still race.
            if (!allowed() || !Files.notExists(destination.toPath(), NOFOLLOW_LINKS)) return@locked false
            Files.move(temporary, destination.toPath(), ATOMIC_MOVE)
        }
        true
    }
}
