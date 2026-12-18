package runtime.wine

import app.resources.BuildConfig
import android.os.Parcel
import app.resources.BuildConfig
import android.os.Parcelable

class WineInfo(
    @JvmField val type: String,
    @JvmField val version: String,
    val arch: String,
    @JvmField val path: String?,
) : Parcelable {
    @JvmField var subversion: String? = null

    constructor(type: String, version: String, arch: String) : this(type, version, arch, null)

    constructor(type: String, version: String, subversion: String?, arch: String, path: String?) :
        this(type, version, arch, path) {
        this.subversion = subversion?.takeIf(String::isNotEmpty)
    }

    val isWin64: Boolean get() = arch == "x86_64" || isArm64EC
    val isArm64EC: Boolean get() = arch == "arm64ec"

    fun identifier(): String = "${if (type == "proton") "proton" else "wine"}-${fullVersion()}-$arch"

    fun fullVersion(): String = version + (subversion?.let { "-$it" } ?: "")

    override fun toString(): String =
        "${if (type == "proton") "Proton" else "Wine"} ${fullVersion()}" +
            if (this === MAIN_WINE_VERSION) " (Custom)" else ""

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeString(type)
        dest.writeString(version)
        dest.writeString(subversion)
        dest.writeString(arch)
        dest.writeString(path)
    }

    companion object {
        @JvmField val MAIN_WINE_VERSION = WineInfo(BuildConfig.BUNDLED_PROTON_TYPE, BuildConfig.BUNDLED_PROTON_VERSION, BuildConfig.BUNDLED_PROTON_ARCH)

        @JvmField
        val CREATOR: Parcelable.Creator<WineInfo> = object : Parcelable.Creator<WineInfo> {
            override fun createFromParcel(source: Parcel): WineInfo {
                val type = requireNotNull(source.readString())
                val version = requireNotNull(source.readString())
                val subversion = source.readString()
                val arch = requireNotNull(source.readString())
                val path = source.readString()
                return WineInfo(type, version, arch, path).apply { this.subversion = subversion }
            }
            override fun newArray(size: Int): Array<WineInfo?> = arrayOfNulls(size)
        }

        @JvmStatic
        fun isMainWineVersion(wineVersion: String?): Boolean =
            wineVersion == null || wineVersion == MAIN_WINE_VERSION.identifier()
    }
}
