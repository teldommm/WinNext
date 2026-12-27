package ui.settings

import ui.uiStr
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import app.resources.R
import components.ComponentCatalog
import components.ComponentEntry
import components.ComponentException
import components.ContentsSource
import components.ImageFs
import components.ImageFsInstaller
import components.ProtonPackageManager
import components.content.AdrenotoolsManager
import components.content.ContentsManager
import platform.AppUtils
import platform.ScreenTasks
import runtime.wine.WineInfo
import runtime.wine.WineRuntimeGuard
import storage.network.VersionOrder
import ui.ThemedAlertHost
import ui.filemanager.FilePickerDialog
import ui.onboarding.OnboardingCallbacks
import ui.onboarding.OnboardingComponent
import ui.onboarding.OnboardingComposeController
import ui.toast.WinToast
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** Sequences catalog operations for onboarding and the Components settings screen. */
class ComponentCatalogController(private val host: Host) {
    interface Host {
        fun context(): Context
        fun hostActivity(): AppCompatActivity
        fun isAlive(): Boolean
        fun close()
    }

    interface ExtraCallbacks {
        fun onRuntimeSelected(runtimeIdentifier: String?) = Unit
        fun onRequestPermissions() = Unit
    }

    // Install, refresh and row preparation run on separate screen-scoped queues.
    private val io = ScreenTasks(host.hostActivity())
    private val loadIo = ScreenTasks(host.hostActivity())
    private val rowTasks = ScreenTasks(host.hostActivity())
    private val loadGeneration = AtomicInteger()
    private val syncSequence = AtomicInteger()
    private val catalog = ArrayList<ComponentEntry>()
    private var initialContentsRefreshFinished = false

    private lateinit var componentCatalog: ComponentCatalog
    private lateinit var adrenotoolsManager: AdrenotoolsManager
    private var composeController: OnboardingComposeController? = null
    private var coreInstalling = false
    private var installBusy = false
    private var pendingInstallType: String? = null
    private var pendingInstallVersion: String? = null
    private var pendingInstallVersionCode = Int.MIN_VALUE
    private var autoInstallDispatched = false

    lateinit var preferences: SharedPreferences
        private set
    lateinit var contentsManager: ContentsManager
        private set
    var isCoreReady = false
        private set
    var coreProgress = 0
        private set

    fun initialize(autoInstallType: String?, autoInstallVersion: String?, autoInstallVersionCode: Int) {
        pendingInstallType = autoInstallType
        pendingInstallVersion = autoInstallVersion
        pendingInstallVersionCode = autoInstallVersionCode

        preferences = PreferenceManager.getDefaultSharedPreferences(host.context())
        componentCatalog = ComponentCatalog(host.context())
        contentsManager = componentCatalog.contentsManager()
        adrenotoolsManager = componentCatalog.adrenotools()
        val imageFs = ImageFs.find(host.context())
        isCoreReady = imageFs.isValid && imageFs.version >= ImageFsInstaller.LATEST_VERSION
        coreProgress = if (isCoreReady) 100 else 0
    }

    fun attachComposeController(controller: OnboardingComposeController) {
        composeController = controller
    }

    fun start() {
        loadCatalog()
        if (!isCoreReady) startCoreInstallation()
    }

    fun shutdown() {
        loadGeneration.incrementAndGet()
        io.cancel()
        loadIo.cancel()
        rowTasks.cancel()
    }

    fun createCallbacks(extra: ExtraCallbacks = object : ExtraCallbacks {}): OnboardingCallbacks = object : OnboardingCallbacks {
        override fun onInstall(componentId: String) {
            findComponent(componentId)?.let(::installComponent)
        }

        override fun onRemove(componentId: String) = requestRemoveComponent(componentId)
        override fun onInstallBundledRuntime() = installBundledRuntime()
        override fun onRemoveBundledRuntime() = requestRemoveBundledRuntime()
        override fun onBrowseLocal() {
            FilePickerDialog.show(
                host.hostActivity(), uiStr(R.string.ui_select_component_package),
                listOf("wcp", "zip", "xz", "zst", "tzst", "tar"), null
            ) { file -> handleLocalPackagePicked(Uri.fromFile(file)) }
        }

        override fun onRuntimeSelected(runtimeIdentifier: String) = extra.onRuntimeSelected(runtimeIdentifier)
        override fun onRequestPermissions() = extra.onRequestPermissions()
        override fun onCloseComponents() = host.close()

        override fun onOpenServers() {
            ServicesDialog.show(host.hostActivity()) {
                if (host.isAlive()) loadCatalog()
            }
        }

        override fun onRetryCore() {
            if (!isCoreReady) startCoreInstallation()
        }
    }

    private fun startCoreInstallation() {
        if (installBusy || coreInstalling) return
        coreInstalling = true
        coreProgress = 0
        val activity = host.hostActivity()
        AppUtils.keepScreenOn(activity)
        ImageFsInstaller.install(activity, { stage, progress ->
            val percent = when (stage) {
                ImageFsInstaller.Stage.SYSTEM -> progress * 75 / 100
                ImageFsInstaller.Stage.WINE -> 75 + progress * 13 / 100
                ImageFsInstaller.Stage.DRIVERS -> 88 + progress * 8 / 100
            }
            io.post {
                if (percent > coreProgress) {
                    coreProgress = percent
                    composeController?.updateCore(isCoreReady, coreProgress)
                }
            }
        }) { success ->
            io.post {
                coreInstalling = false
                isCoreReady = success
                coreProgress = if (success) 100 else 0
                composeController?.updateCore(isCoreReady, coreProgress)
                syncComposeCatalog()
                if (!success && host.isAlive()) {
                    val context = host.context()
                    WinToast.show(
                        context,
                        uiStr(R.string.ui_core_installation_failed_tap_retry_to_try, context.getString(R.string.app_name)),
                        Toast.LENGTH_LONG,
                    )
                }
            }
        }
    }

    private fun bundledName(): String =
        ProtonPackageManager.TITLE

    private fun installBundledRuntime() {
        if (installBusy || !isCoreReady) return
        val name = bundledName()
        beginInstall(BUNDLED_ID, uiStr(R.string.ui_installing_named_component, name), -1)
        io.launch {
            val installed = try {
                ImageFsInstaller.installWineFromAssets(host.hostActivity())
            } catch (_: Exception) {
                false
            }
            io.post {
                finishInstall(if (installed) null else uiStr(R.string.ui_unable_to_install_dot, name))
                if (installed) toastDone(uiStr(R.string.ui_installed, name))
            }
        }
    }

    private fun requestRemoveBundledRuntime() {
        if (installBusy) return
        io.launch {
            val using = WineRuntimeGuard.getContainerUsing(host.context(), WineInfo.MAIN_WINE_VERSION.identifier())
            io.post {
                if (!host.isAlive()) return@post
                val name = bundledName()
                if (using != null) {
                    ThemedAlertHost.info(
                        host.hostActivity(), uiStr(R.string.ui_proton_is_in_use),
                        uiStr(R.string.ui_cannot_be_deleted_because_it_is_used, name, using),
                    )
                } else {
                    ThemedAlertHost.confirm(
                        host.hostActivity(), uiStr(R.string.ui_delete_named_item, name),
                        uiStr(R.string.ui_the_bundled_proton_files_will_be_removed),
                        uiStr(R.string.ui_delete), ::removeBundledRuntime, destructive = true,
                    )
                }
            }
        }
    }

    private fun removeBundledRuntime() {
        if (installBusy) return
        val name = bundledName()
        beginInstall(BUNDLED_ID)
        io.launch {
            val removed = WineRuntimeGuard.removeBundledMain(host.context())
            io.post {
                finishInstall(if (removed) null else uiStr(R.string.ui_could_not_be_deleted, name))
                if (removed) toastDone(uiStr(R.string.ui_components_removed, name))
            }
        }
    }

    private fun loadCatalog() {
        val generation = loadGeneration.incrementAndGet()
        loadIo.launch {
            var firstError: String? = null
            var failures = 0
            for (source in componentCatalog.sources()) {
                if (generation != loadGeneration.get()) return@launch
                try {
                    source.refresh(host.context())
                } catch (failure: Exception) {
                    if (firstError == null) {
                        val sourceName = source.title().lowercase(Locale.getDefault())
                        val detail = if (failure is ComponentException) uiStr(R.string.ui_error_detail, failure.message) else ""
                        firstError = uiStr(R.string.ui_couldn_t_load, sourceName, detail)
                    }
                    failures++
                }
                if (generation != loadGeneration.get()) return@launch
                rebuildCatalog(source === componentCatalog.contents())
                io.post {
                    if (generation != loadGeneration.get() || !host.isAlive()) return@post
                    syncComposeCatalog()
                    maybeAutoInstall()
                }
            }
            val error = firstError ?: return@launch
            val message = if (failures > 1) uiStr(R.string.ui_additional_failures, error, failures - 1) else error
            io.post {
                if (generation == loadGeneration.get() && host.isAlive()) {
                    WinToast.show(host.context(), message, Toast.LENGTH_LONG)
                }
            }
        }
    }

    // Serialize the scan and snapshot update across the load and install queues.
    @Synchronized
    private fun rebuildCatalog(contentsRefreshFinished: Boolean = false) {
        val rebuilt = componentCatalog.entries().sortedWith(CATALOG_ORDER)
        synchronized(catalog) {
            catalog.clear()
            catalog.addAll(rebuilt)
            initialContentsRefreshFinished = initialContentsRefreshFinished || contentsRefreshFinished
        }
    }

    private fun findComponent(id: String): ComponentEntry? = synchronized(catalog) {
        catalog.firstOrNull { it.id == id }
    }

    private fun syncComposeCatalog() {
        if (composeController == null || !host.isAlive()) return
        val sequence = syncSequence.incrementAndGet()
        rowTasks.launch { publishCatalog(sequence) }
    }

    private fun publishCatalog(sequence: Int) {
        if (sequence != syncSequence.get() || !host.isAlive()) return
        val context = host.context()
        val used = WineRuntimeGuard.runtimesInUse(context)
        val snapshot = synchronized(catalog) {
            if (initialContentsRefreshFinished) catalog.toList() else null
        }
        val rows = snapshot?.map { entry ->
            val runtime = entry.runtimeName()
            OnboardingComponent(
                entry.id, entry.type, entry.label(), entry.installed, entry.recommended,
                entry.removable(), runtime, !runtime.isNullOrEmpty() && runtime in used,
                pinnedRecommended = entry.pinnedRecommended,
            )
        }
        val bundledInstalled = WineRuntimeGuard.isBundledMainInstalled(context)
        val bundledInUse = WineInfo.MAIN_WINE_VERSION.identifier() in used
        io.post {
            if (sequence != syncSequence.get() || !host.isAlive()) return@post
            val controller = composeController ?: return@post
            if (rows != null) controller.setComponents(rows)
            controller.updateBundledRuntime(bundledInstalled, bundledInUse)
        }
    }

    private fun beginInstall(id: String, label: String? = null, progress: Int = -1) {
        installBusy = true
        composeController?.setInstallBusy(id, true)
        if (label != null) composeController?.updateInstallProgress(label, progress)
    }

    private fun installComponent(entry: ComponentEntry) {
        if (installBusy || !entry.canInstall()) return
        beginInstall(entry.id, uiStr(R.string.ui_preparing_component, entry.name), 0)
        io.launch {
            val error = try {
                entry.install(host.context(), ::postInstallProgress)
                null
            } catch (failure: ComponentException) {
                failure.message
            } catch (_: Exception) {
                uiStr(R.string.ui_unable_to_install_dot, entry.name)
            }
            rebuildCatalog()
            io.post {
                finishInstall(error)
                if (error == null) toastDone(uiStr(R.string.ui_installed, entry.name))
            }
        }
    }

    private fun toastDone(text: String) {
        if (host.isAlive()) WinToast.show(host.context(), text, Toast.LENGTH_SHORT)
    }

    private fun postInstallProgress(label: String, progress: Int) {
        io.post {
            if (installBusy) composeController?.updateInstallProgress(label, progress)
        }
    }

    private fun finishInstall(error: String?) {
        installBusy = false
        composeController?.setInstallBusy(null, false)
        syncComposeCatalog()
        if (error != null && host.isAlive()) WinToast.show(host.context(), error, Toast.LENGTH_LONG)
    }

    private fun requestRemoveComponent(componentId: String) {
        val entry = findComponent(componentId) ?: return
        if (installBusy) return
        io.launch {
            val plan = entry.planRemoval(host.context()) ?: return@launch
            io.post {
                if (!host.isAlive()) return@post
                if (plan.blocked) {
                    ThemedAlertHost.info(host.hostActivity(), plan.title, plan.message)
                } else {
                    ThemedAlertHost.confirm(
                        host.hostActivity(), plan.title, plan.message, uiStr(R.string.ui_delete),
                        { removeComponent(entry) }, destructive = true,
                    )
                }
            }
        }
    }

    private fun removeComponent(entry: ComponentEntry) {
        if (installBusy) return
        beginInstall(entry.id)
        io.launch {
            val error = try {
                entry.remove(host.context())
                null
            } catch (failure: ComponentException) {
                failure.message
            } catch (_: Exception) {
                uiStr(R.string.ui_remove_component_failed, entry.name)
            }
            rebuildCatalog()
            io.post {
                finishInstall(error)
                if (error == null) toastDone(entry.removedMessage())
            }
        }
    }

    private fun maybeAutoInstall() {
        val type = pendingInstallType
        if (autoInstallDispatched || installBusy || type.isNullOrEmpty()) return
        val version = pendingInstallVersion
        val code = pendingInstallVersionCode
        val entry = synchronized(catalog) {
            catalog.firstOrNull {
                it.type.equals(type, ignoreCase = true) &&
                    (version.isNullOrEmpty() || it.name.equals(version, ignoreCase = true)) &&
                    (if (it.isDriver()) !it.installed else code == Int.MIN_VALUE || it.versionCode == code)
            }
        } ?: return
        autoInstallDispatched = true
        if (!entry.installed) installComponent(entry)
    }

    private fun handleLocalPackagePicked(uri: Uri) {
        if (installBusy) return
        beginInstall("local")
        io.launch {
            val displayName = localDisplayName(uri)
            postInstallProgress(uiStr(R.string.ui_preparing_component, displayName), 0)
            when (sniffLocalPackage(uri)) {
                LocalPackage.DRIVER -> installLocalDriver(uri, displayName)
                LocalPackage.COMPONENT -> installLocalComponent(uri, displayName)
                LocalPackage.UNKNOWN -> io.post {
                    finishInstall(uiStr(R.string.ui_unsupported_package_pick_a_component_wcp_or))
                }
            }
        }
    }

    private fun localDisplayName(uri: Uri): String {
        val name = try {
            host.context().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) {
                    val column = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (column >= 0) it.getString(column) else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
        return name?.takeIf { it.trim { char -> char <= ' ' }.isNotEmpty() }
            ?: uri.lastPathSegment?.takeIf { it.trim { char -> char <= ' ' }.isNotEmpty() }
            ?: uiStr(R.string.ui_local_component)
    }

    private fun installLocalComponent(uri: Uri, displayName: String) {
        var category: String? = null
        val error = try {
            val installed = componentCatalog.contents().installArchive(uri, displayName, 5, ::postInstallProgress)
            category = installed.type?.let(ContentsSource::displayType)
            null
        } catch (failure: ComponentException) {
            failure.message
        } catch (_: Exception) {
            uiStr(R.string.ui_unable_to_install_dot, displayName)
        }
        rebuildCatalog()
        io.post {
            finishInstall(error)
            if (error == null) toastDone(uiStr(R.string.ui_installed, displayName))
            if (!category.isNullOrEmpty() && host.isAlive()) composeController?.revealCategory(category)
        }
    }

    private fun installLocalDriver(uri: Uri, displayName: String) {
        postInstallProgress(uiStr(R.string.ui_installing_named_component, displayName), -1)
        val ok = !adrenotoolsManager.installDriver(uri).isNullOrEmpty()
        rebuildCatalog()
        io.post {
            finishInstall(if (ok) null else uiStr(R.string.ui_unable_to_install_the_driver_make_sure))
            if (ok) {
                toastDone(uiStr(R.string.ui_installed, displayName))
                if (host.isAlive()) composeController?.revealCategory("AdrenoTools")
            }
        }
    }

    private enum class LocalPackage { UNKNOWN, COMPONENT, DRIVER }

    private fun sniffLocalPackage(uri: Uri): LocalPackage {
        val head = ByteArray(6)
        val count = try {
            host.context().contentResolver.openInputStream(uri)?.use { stream ->
                var read = 0
                while (read < head.size) {
                    val length = stream.read(head, read, head.size - read)
                    if (length <= 0) break
                    read += length
                }
                read
            } ?: return LocalPackage.UNKNOWN
        } catch (_: Exception) {
            return LocalPackage.UNKNOWN
        }

        fun startsWith(signature: ByteArray): Boolean =
            count >= signature.size && signature.indices.all { signature[it] == head[it] }

        return when {
            startsWith(ZIP_HEADER) -> LocalPackage.DRIVER
            startsWith(XZ_HEADER) || startsWith(ZSTD_HEADER) -> LocalPackage.COMPONENT
            else -> LocalPackage.UNKNOWN
        }
    }

    private companion object {
        const val BUNDLED_ID = "bundled:" + ProtonPackageManager.DEFAULT_IDENTIFIER
        val ZIP_HEADER = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4)
        val XZ_HEADER = byteArrayOf(0xFD.toByte(), '7'.code.toByte(), 'z'.code.toByte(), 'X'.code.toByte(), 'Z'.code.toByte(), 0)
        val ZSTD_HEADER = byteArrayOf(0x28, 0xB5.toByte(), 0x2F, 0xFD.toByte())
        val CATALOG_ORDER = compareBy<ComponentEntry>({ it.isDriver() }, { it.type })
            .thenBy(Comparator(VersionOrder::compareNewestFirst)) { if (it.isDriver()) "" else it.name }
            .thenByDescending { it.versionCode }
    }
}
