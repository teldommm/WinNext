package runtime.cpu

import org.junit.Assert.assertEquals
import org.junit.Test

class CpuAffinityTest {
    @Test fun syncedShortcutShowsHostLabelsAndUsesGuestBits() {
        val cpu = CpuAffinity(0xf0, 0xf0, "4:4,5,6,7", 8)
        assertEquals(listOf(4, 5, 6, 7), cpu.hostCpus)
        assertEquals(0x0f, cpu.nativeMask)
        assertEquals(0x0f, cpu.wow64Mask)
        val withoutCpu5 = cpu.nativeMask xor (1 shl cpu.hostCpus.indexOf(5))
        assertEquals(0x0d, withoutCpu5)
    }

    @Test fun unsyncedSessionUsesAndroidBitPositions() {
        val cpu = CpuAffinity(0xf0, 0xc0, "", 8)
        assertEquals((0..7).toList(), cpu.hostCpus)
        assertEquals(0xf0, cpu.nativeMask)
        assertEquals(0xc0, cpu.wow64Mask)
    }

    @Test fun wow64UsesOnlyVisibleCpusInWineOrder() {
        val cpu = CpuAffinity(0x92, 0x86, "3:7,4,1", 8)
        assertEquals(listOf(7, 4, 1), cpu.hostCpus)
        assertEquals(7, cpu.nativeMask)
        assertEquals(5, cpu.wow64Mask)
    }

    @Test fun disjointWow64DoesNotSuppressNativeSelection() {
        val cpu = CpuAffinity(0x80, 0x03, "1:7", 8)
        assertEquals(1, cpu.nativeMask)
        assertEquals(0, cpu.wow64Mask)
    }

    @Test fun highBitsAreNotSignExtendedOrTruncated() {
        val cpu = CpuAffinity(0x18000, Int.MIN_VALUE, "", 32)
        assertEquals(0x18000, cpu.nativeMask)
        assertEquals(Int.MIN_VALUE, cpu.wow64Mask)
    }

    @Test fun emptySelectionLeavesAffinityAlone() {
        val cpu = CpuAffinity(0, 0, "", 8)
        assertEquals(0, cpu.nativeMask)
        assertEquals(0, cpu.wow64Mask)
    }
}
