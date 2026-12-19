package container

import java.io.IOException

object NativeShortcut {
    init {
        System.loadLibrary("file_operations")
    }

    // Command, icon, WM class, name, container ID, then alternating Extra Data keys and values.
    @JvmStatic external fun parse(text: String?): Array<String>

    @JvmStatic
    @Throws(IOException::class)
    external fun save(text: String?, pairs: Array<String>): String

    @JvmStatic external fun relocate(text: String?, id: Int): String
    @JvmStatic external fun replaceTarget(text: String?, executable: String?): String?

    @JvmStatic
    external fun create(
        name: String?,
        prefix: String?,
        target: String?,
        args: String?,
        icon: String?,
        containerId: Int,
        notify: Boolean,
    ): String

    @JvmStatic external fun target(command: String?): String
    @JvmStatic external fun filename(command: String?): String
    @JvmStatic external fun launch(command: String?, extraArgs: String?): String
}
