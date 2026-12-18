package components

import android.content.Context
import app.resources.R
import runtime.wine.WineRuntimeGuard

/** The bundled Proton package and installed packages absent from the catalog. */
class ProtonSource : ComponentSource {
    override fun title(): String = "Proton packages"

    override fun refresh(context: Context) = Unit

    override fun entries(context: Context): List<ComponentEntry> =
        ProtonPackageManager.getInstalledUnlisted(context).map(::unlistedEntry)

    fun entryFor(context: Context, identifier: String): ComponentEntry? {
        if (ProtonPackageManager.isKnownPackage(identifier)) {
            return ProtonEntry(identifier, ProtonPackageManager.TITLE).apply {
                installed = ProtonPackageManager.isInstalled(context, identifier)
            }
        }
        return if (identifier in ProtonPackageManager.getInstalledUnlisted(context)) {
            unlistedEntry(identifier)
        } else null
    }

    private fun unlistedEntry(identifier: String): ProtonEntry =
        ProtonEntry(identifier, identifier).apply {
            installed = true
        }

    private class ProtonEntry(private val identifier: String, title: String) :
        ComponentEntry("release-proton:${identifier}", "Proton", title, 0) {

        override fun runtimeName(): String? = if (installed) identifier else null
        override fun runtimeId(): String = identifier

        override fun install(context: Context, sink: InstallSink) {
            if (!ProtonPackageManager.isKnownPackage(identifier)) {
                if (ProtonPackageManager.isInstalled(context, identifier)) return
                throw ComponentException("No installation package for $name")
            }
            if (!ImageFsInstaller.installWineFromAssets(context) { percent ->
                    sink.progress("Installing $name", percent)
                }) {
                throw ComponentException("Unable to restore $name from the bundled asset")
            }
        }

        override fun planRemoval(context: Context): RemovePlan {
            val using = WineRuntimeGuard.getContainerUsing(context, identifier)
            if (using != null) {
                return RemovePlan.blocked("Runtime is in use", "$name cannot be deleted because it is used by $using.")
            }
            return RemovePlan.confirm(
                "Delete component?",
                "The installed files will be removed from ${context.getString(R.string.app_name)}.",
            )
        }

        override fun remove(context: Context) {
            if (WineRuntimeGuard.getContainerUsing(context, identifier) != null) {
                throw ComponentException("$name is in use and cannot be deleted")
            }
            if (!ProtonPackageManager.deletePackage(context, identifier)) {
                throw ComponentException("Unable to remove $name")
            }
        }
    }
}
