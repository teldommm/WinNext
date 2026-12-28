package runtime.cpu

/** WinHandler uses Wine bit positions. The settings and chip labels use Android CPU IDs. */
internal class CpuAffinity(
    nativeHostMask: Int,
    wow64HostMask: Int,
    val topology: String,
    cpuCount: Int,
) {
    // WINE_CPU_TOPOLOGY is "count:host0,host1,...". Its order defines the guest IDs.
    val hostCpus: List<Int> = if (topology.isEmpty()) {
        (0 until cpuCount.coerceIn(1, Int.SIZE_BITS)).toList()
    } else {
        topology.substringAfter(':').split(',').map(String::toInt)
    }

    val nativeMask = guestMask(nativeHostMask)
    val wow64Mask = guestMask(wow64HostMask)

    private fun guestMask(hostMask: Int): Int {
        var mask = 0
        hostCpus.forEachIndexed { guest, host ->
            if (hostMask and (1 shl host) != 0) mask = mask or (1 shl guest)
        }
        return mask
    }
}
