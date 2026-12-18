package com.winlite.components.content

import java.util.Locale

class ContentProfile {
    enum class ContentType(private val typeName: String) {
        CONTENT_TYPE_WINE("Wine"),
        CONTENT_TYPE_PROTON("Proton"),
        CONTENT_TYPE_DXVK("DXVK"),
        CONTENT_TYPE_D7VK("D7VK"),
        CONTENT_TYPE_VKD3D("VKD3D"),
        CONTENT_TYPE_BOX64("Box64"),
        CONTENT_TYPE_WOWBOX64("WOWBox64"),
        CONTENT_TYPE_FEXCORE("FEXCore");

        override fun toString(): String = typeName

        companion object {
            @JvmStatic
            fun getTypeByName(name: String): ContentType? {
                val normalized = name.lowercase(Locale.ROOT)
                return entries.firstOrNull { it.typeName.lowercase(Locale.ROOT) == normalized }
            }
        }
    }

    class ContentFile {
        @JvmField var source: String? = null
        @JvmField var target: String? = null
    }

    @JvmField var type: ContentType? = null
    @JvmField var verName: String? = null
    @JvmField var verCode: Int = 0
    @JvmField var desc: String? = null
    @JvmField var fileList: List<ContentFile?>? = null
    @JvmField var wineLibPath: String? = null
    @JvmField var wineBinPath: String? = null
    @JvmField var winePrefixPack: String? = null
    @JvmField var remoteUrl: String? = null

    /** Optional SHA-256 of the remote archive, verified after download. */
    @JvmField var remoteSha256: String? = null

    /** The remote catalog marks this release as recommended. */
    @JvmField var remoteRecommended: Boolean = false

    companion object {
        const val MARK_TYPE = "type"
        const val MARK_VERSION_NAME = "versionName"
        const val MARK_VERSION_CODE = "versionCode"
        const val MARK_DESC = "description"
        const val MARK_FILE_LIST = "files"
        const val MARK_FILE_SOURCE = "source"
        const val MARK_FILE_TARGET = "target"
        const val MARK_WINE = "wine"
        const val MARK_WINE_BINPATH = "binPath"
        const val MARK_WINE_LIBPATH = "libPath"
        const val MARK_WINE_PREFIX_PACK = "prefixPack"
    }
}
