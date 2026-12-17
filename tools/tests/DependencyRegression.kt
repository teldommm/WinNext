import com.winlite.core.DriverRepo
import com.winlite.core.GraphicsDriverConfig
import com.winlite.core.readLimited
import com.winlite.ui.formatBinarySize
import com.winlite.winhandler.ProcessInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

fun main() {
    for (limit in listOf(0, 1, 8191, 8192, 8193, 32768)) {
        val data = ByteArray(limit) { it.toByte() }
        check(data.inputStream().readLimited(limit)!!.contentEquals(data))
        val oversized = ByteArray(limit + 8).inputStream()
        check(oversized.readLimited(limit) == null)
        check(oversized.available() == 7)
    }
    check(formatBinarySize(1023) == "1023 B")
    check(formatBinarySize(1024) == "1.0 KB")
    check(formatBinarySize(1536, Locale.GERMANY) == "1,5 KB")
    check(formatBinarySize(1L shl 40) == "1.0 TB")
    check(formatBinarySize(Long.MAX_VALUE) == "8.0 EB")

    val repo = DriverRepo("Example", "https://example.org")
    val restored = DriverRepo.fromJson(repo.toJson())
    check(restored.name == repo.name && restored.apiUrl == repo.apiUrl)
    val config = linkedMapOf("driver" to "System", "option" to "")
    check(GraphicsDriverConfig.parseGraphicsDriverConfig(GraphicsDriverConfig.toGraphicsDriverConfig(config)) == config)

    val buffer = ByteBuffer.allocate(ProcessInfo.SIZE * 2).order(ByteOrder.LITTLE_ENDIAN)
    val offset = ProcessInfo.SIZE
    buffer.putLong(offset + 13, 4096L)
    buffer.putInt(offset + 21, 3)
    buffer.put(offset + 25, 1)
    buffer.position(offset + 26)
    buffer.put("game.exe".toByteArray())
    val record = ProcessInfo.read(buffer, offset, 42, null, null)
    check(record.pid == 42 && record.memory == 4096L && record.affinity == 3)
    check(record.wow64 && record.name == "game.exe")
    check(ProcessInfo.read(buffer, offset, 42, null, record) === record)
    buffer.putInt(offset + 21, 4)
    check(ProcessInfo.read(buffer, offset, 42, null, record).affinity == 4)
    println("Dependency regression tests passed")
}
