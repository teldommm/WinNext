package com.winlite.runtime.guest

internal object GuestProcesses {
    init {
        System.loadLibrary("winlite_core")
    }

    @JvmStatic external fun daemon(pid: Int, executable: ByteArray, stop: Boolean): Boolean
    @JvmStatic external fun killLauncher(pid: Int)
    @JvmStatic external fun pids(): IntArray
    @JvmStatic external fun running(): Boolean

    const val SHARED_RUNTIME = 0

    private val editDepth = ThreadLocal<MutableMap<Int, Int>>()

    fun acquireContainerEdit(containerId: Int): Boolean {
        val owned = editDepth.get() ?: mutableMapOf()
        val depth = owned[containerId] ?: 0
        if (depth == 0 && !nativeAcquireContainerEdit(containerId)) return false
        owned[containerId] = depth + 1
        editDepth.set(owned)
        return true
    }

    fun releaseContainerEdit(containerId: Int) {
        val owned = checkNotNull(editDepth.get())
        val depth = owned.getValue(containerId)
        if (depth > 1) {
            owned[containerId] = depth - 1
        } else {
            owned.remove(containerId)
            nativeReleaseContainerEdit(containerId)
            if (owned.isEmpty()) editDepth.remove()
        }
    }

    fun <T> withContainerEdits(vararg ids: Int, operation: () -> T): T? {
        val acquired = ArrayList<Int>(ids.size)
        return try {
            for (id in ids.distinct().sorted()) {
                if (!acquireContainerEdit(id)) return null
                acquired.add(id)
            }
            operation()
        } finally {
            for (id in acquired.asReversed()) releaseContainerEdit(id)
        }
    }

    @JvmStatic private external fun nativeAcquireContainerEdit(containerId: Int): Boolean
    @JvmStatic private external fun nativeReleaseContainerEdit(containerId: Int)
}
