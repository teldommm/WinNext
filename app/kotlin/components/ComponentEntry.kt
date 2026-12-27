package components

import app.resources.R
import ui.uiStr
import android.content.Context

/** One row of the component manager, with a stable ID opaque to the UI. */
abstract class ComponentEntry protected constructor(
    @JvmField val id: String,
    @JvmField val type: String,
    @JvmField val name: String,
    @JvmField val versionCode: Int,
) {
    @JvmField var installed = false
    @JvmField var recommended = false
    @JvmField var pinnedRecommended = false

    open fun label(): String = name
    open fun removable(): Boolean = installed

    /** Installed runtime name for Wine or Proton rows. */
    open fun runtimeName(): String? = null

    /** Runtime identifier the container stores, including for entries awaiting installation. */
    open fun runtimeId(): String? = null

    open fun downloadUrl(): String? = null
    open fun sha256(): String? = null
    open fun isDriver(): Boolean = false
    open fun canInstall(): Boolean = !installed

    @Throws(ComponentException::class)
    abstract fun install(context: Context, sink: InstallSink)

    abstract fun planRemoval(context: Context): RemovePlan?

    @Throws(ComponentException::class)
    abstract fun remove(context: Context)

    open fun removedMessage(): String = uiStr(R.string.ui_component_removed)
}
