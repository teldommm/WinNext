package runtime

import android.content.Context
import app.resources.R

private const val COMPATIBILITY_ID = "COMPATIBILITY"
private const val INTERMEDIATE_ID = "INTERMEDIATE"

/** Built-in preset definitions and saved presets for each translator. */
enum class TranslatorPresets(
    val prefix: String,
    val titleRes: Int,
    private val builtIns: List<Pair<String, Int>>,
) {
    BOX64("box64", R.string.box64_preset, listOf(
        "STABILITY" to R.string.stability,
        COMPATIBILITY_ID to R.string.compatibility,
        INTERMEDIATE_ID to R.string.intermediate,
        "PERFORMANCE" to R.string.performance,
        "UNITY" to R.string.unity,
        "UNITY_MONO_BLEEDING_EDGE" to R.string.unity_mono_bleeding_edge,
        "DENUVO" to R.string.denuvo,
    )),
    CROSS86("cross86", R.string.cross86_preset, listOf(
        "default" to R.string.cross86_default,
        "performance" to R.string.performance,
        "compat" to R.string.compatibility,
        "strict" to R.string.cross86_strict,
    )),
    FEXCORE("fexcore", R.string.fexcore_preset, listOf(
        "STABILITY" to R.string.stability,
        COMPATIBILITY_ID to R.string.compatibility,
        INTERMEDIATE_ID to R.string.intermediate,
        "PERFORMANCE" to R.string.performance,
        "PERFORMANCE_TSO" to R.string.performance_tso,
        "EXTREME" to R.string.extreme,
        "DENUVO" to R.string.denuvo,
    ));

    class Preset(val id: String, val name: String)

    fun list(context: Context): List<Preset> =
        builtIns.map { (id, name) -> Preset(id, context.getString(name)) } +
            store(context).entries().mapNotNull { row ->
                row.getOrNull(1)?.let { name -> Preset(row[0], name) }
            }

    fun environment(context: Context, id: String): EnvVars {
        if (!isCustom(id)) return when (this) {
            BOX64 -> LaunchEnvironment.box64Preset("BOX64", id)
            CROSS86 -> EnvVars().apply {
                put("CROSS86_PRESET", builtIns.firstOrNull { it.first == id }?.first ?: "default")
            }
            FEXCORE -> LaunchEnvironment.fexPreset(id)
        }

        val encoded = store(context).entries().firstOrNull { it[0] == id }?.getOrNull(2)
        return EnvVars().apply {
            if (encoded != null) putAll(encoded)
            else if (this@TranslatorPresets == CROSS86) put("CROSS86_PRESET", "default")
        }
    }

    internal fun store(context: Context): TranslatorPresetStore = TranslatorPresetStore(context, prefix)

    internal fun duplicate(context: Context, id: String) {
        val preset = list(context).firstOrNull { it.id == id } ?: return
        val builtInNames = builtIns.map { (_, resource) -> context.getString(resource) }
        store(context).duplicate(preset.name, environment(context, id), builtInNames)
    }

    companion object {
        const val COMPATIBILITY = COMPATIBILITY_ID
        const val INTERMEDIATE = INTERMEDIATE_ID

        fun isCustom(id: String): Boolean = id.startsWith("CUSTOM")
    }
}
