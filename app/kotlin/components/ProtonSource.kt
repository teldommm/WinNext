package components

import ui.uiStr
import android.content.Context
import app.resources.R
import runtime.wine.WineRuntimeGuard

/** The bundled Proton package and installed packages absent from the catalog. */
class ProtonSource : ComponentSource {
    override fun title(): String = uiStr(R.string.ui_proton_packages)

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
                throw ComponentException(uiStr(R.string.ui_no_installation_package_for, name))
            }
            if (!ImageFsInstaller.installWineFromAssets(context) { percent ->
                    sink.progress(uiStr(R.string.ui_installing_named_component, name), percent)
                }) {
                throw ComponentException(uiStr(R.string.ui_unable_to_restore_from_the_bundled_asset, name))
            }
        }

        override fun planRemoval(context: Context): RemovePlan {
            val using = WineRuntimeGuard.getContainerUsing(context, identifier)
            if (using != null) {
                return RemovePlan.blocked(uiStr(R.string.ui_runtime_is_in_use), uiStr(R.string.ui_cannot_be_deleted_because_it_is_used, name, using))
            }
            return RemovePlan.confirm(
                uiStr(R.string.ui_delete_component),
                uiStr(R.string.ui_the_installed_files_will_be_removed_from, context.getString(R.string.app_name)),
            )
        }

        override fun remove(context: Context) {
            if (WineRuntimeGuard.getContainerUsing(context, identifier) != null) {
                throw ComponentException(uiStr(R.string.ui_is_in_use_and_cannot_be_deleted, name))
            }
            if (!ProtonPackageManager.deletePackage(context, identifier)) {
                throw ComponentException(uiStr(R.string.ui_unable_to_remove, name))
            }
        }
    }
}
