package com.winlator.cmod.contents

import android.content.Context
import android.util.Log
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.contents.ContentProfile.ContentType.CONTENT_TYPE_D7VK
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.NativeWindows
import com.winlator.cmod.core.RuntimeSelection
import com.winlator.cmod.core.TarCompressorUtils
import java.io.File
import java.util.Locale

object D7VKManager {
    const val BUNDLED_VERSION = "2.2"
    const val BUNDLED_ASSET = "ddrawrapper/d7vk.tzst"
    private const val CUSTOM_PREFIX = "D7VK-"
    private const val BUNDLED_SELECTION = "d7vk"
    private const val X86_TARGET = "${'$'}{syswow64}/ddraw.dll"
    private const val NATIVE_TARGET = "${'$'}{system32}/ddraw.dll"

    @JvmStatic
    fun isD7VK(selection: String?): Boolean =
        selection != null && (selection.equals(BUNDLED_SELECTION, ignoreCase = true) ||
            selection.startsWith(CUSTOM_PREFIX, ignoreCase = true))

    @JvmStatic
    fun getWrapperEntries(context: Context): List<String> {
        val entries = arrayListOf("none", "wined3d", "cnc-ddraw", "dd7to9", BUNDLED_SELECTION)
        val manager = ContentsManager(context)
        manager.syncContents()
        for (profile in manager.getInstalledProfiles(CONTENT_TYPE_D7VK)) {
            entries.add(ContentsManager.getEntryName(profile))
        }
        return entries
    }

    @JvmStatic
    fun getWrapperLabel(entry: String?): String {
        if (entry == null) return ""
        if (entry.equals(BUNDLED_SELECTION, ignoreCase = true)) return "D7VK $BUNDLED_VERSION"
        if (!entry.startsWith(CUSTOM_PREFIX, ignoreCase = true)) return entry

        val label = entry.substring(CUSTOM_PREFIX.length)
        val lastDash = label.lastIndexOf('-')
        return "D7VK " + if (lastDash > 0) label.substring(0, lastDash) else label
    }

    @JvmStatic
    fun isD7VKAssetRequest(assetFile: String?): Boolean {
        if (assetFile == null) return false
        val normalized = NativeWindows.unix(assetFile)
        if (normalized.equals(BUNDLED_ASSET, ignoreCase = true)) return true
        val name = normalized.substringAfterLast('/')
        return name.startsWith(CUSTOM_PREFIX, ignoreCase = true) && name.lowercase(Locale.ENGLISH).endsWith(".tzst")
    }

    @JvmStatic
    fun selectionFromAssetRequest(assetFile: String?): String {
        if (assetFile == null) return ""
        val normalized = NativeWindows.unix(assetFile)
        if (normalized.equals(BUNDLED_ASSET, ignoreCase = true)) return BUNDLED_SELECTION
        val name = normalized.substringAfterLast('/')
        return if (name.lowercase(Locale.ENGLISH).endsWith(".tzst")) name.dropLast(5) else name
    }

    private data class DllCopy(val source: File, val builtin: File, val directory: File)

    @JvmStatic
    fun applyInstalled(context: Context, selection: String?, destination: File?): Boolean {
        if (selection == null || !isD7VK(selection) || destination == null) return false

        var bundledDir: File? = null
        try {
            val manager = ContentsManager(context)
            manager.syncContents()
            val container = (context as? XServerDisplayActivity)?.container
            val wineInfo = container?.let { RuntimeSelection.wine(context, manager, it.wineVersion) }
            val winePath = wineInfo?.path
            if (winePath.isNullOrEmpty()) {
                Log.e("D7VK", "Unable to resolve the selected Wine runtime")
                return false
            }
            val wineDir = File(winePath)
            val win64 = wineInfo.isWin64
            val arm64ec = wineInfo.isArm64EC

            val entries: List<ContentProfile.ContentFile?>
            val sourceDir: File
            if (selection.equals(BUNDLED_SELECTION, ignoreCase = true)) {
                bundledDir = File(context.cacheDir, "d7vk-bundled")
                if (!extractBundled(context, bundledDir)) return false
                entries = listOf(ContentProfile.ContentFile().apply {
                    source = "syswow64/ddraw.dll"
                    target = X86_TARGET
                })
                sourceDir = bundledDir
            } else {
                val profile = manager.getProfileByEntryName(selection) ?: return false
                if (profile.remoteUrl != null || profile.type != CONTENT_TYPE_D7VK) return false
                entries = profile.fileList ?: return false
                sourceDir = ContentsManager.getInstallDir(context, profile)
            }

            val sourceRoot = sourceDir.canonicalFile
            val copies = ArrayList<DllCopy>()
            for (entry in entries) {
                val sourcePath = entry?.source ?: return false
                val x86 = when (entry.target) {
                    X86_TARGET -> true
                    NATIVE_TARGET -> false
                    else -> return false
                }
                if (!x86 && !win64) continue

                val source = File(sourceRoot, sourcePath).canonicalFile
                if (!source.toPath().startsWith(sourceRoot.toPath()) || !source.isFile) return false

                val architecture = when {
                    x86 -> "i386-windows"
                    arm64ec -> "aarch64-windows"
                    else -> "x86_64-windows"
                }
                val builtin = File(wineDir, "lib/wine/$architecture/ddraw.dll").canonicalFile
                if (!builtin.isFile) return false

                val target = File(destination, if (x86 && win64) "syswow64" else "system32")
                if (!target.isDirectory) return false
                copies.add(DllCopy(source, builtin, target))
            }
            if (copies.isEmpty()) return false

            for ((source, builtin, directory) in copies) {
                val proxy = File(directory, "ddraw_.dll")
                val target = File(directory, "ddraw.dll")
                if ((proxy.exists() && !proxy.delete()) || (target.exists() && !target.delete())) return false
                if (!copyDll(builtin, proxy) || !copyDll(source, target)) return false
            }
            Log.d("D7VK", "Applied D7VK wrapper: ${getWrapperLabel(selection)}")
            return true
        } catch (e: Exception) {
            Log.e("D7VK", "Unable to apply $selection", e)
            return false
        } finally {
            bundledDir?.let(FileUtils::delete)
        }
    }

    private fun copyDll(source: File, target: File): Boolean =
        FileUtils.copy(source, target) && target.isFile && target.length() == source.length()

    private fun extractBundled(context: Context, destination: File): Boolean {
        FileUtils.delete(destination)
        if (!destination.mkdirs() && !destination.isDirectory) return false
        return TarCompressorUtils.extractRegularAsset(TarCompressorUtils.Type.ZSTD, context, BUNDLED_ASSET, destination) &&
            File(destination, "syswow64/ddraw.dll").isFile
    }
}
