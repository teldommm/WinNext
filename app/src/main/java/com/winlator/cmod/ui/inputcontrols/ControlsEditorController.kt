package com.winlator.cmod.ui.inputcontrols

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import com.winlator.cmod.R
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.NativeFileIndex
import com.winlator.cmod.inputcontrols.Binding
import com.winlator.cmod.inputcontrols.ControlAppearance
import com.winlator.cmod.inputcontrols.ControlElement
import com.winlator.cmod.inputcontrols.ControlsProfile
import com.winlator.cmod.inputcontrols.InputControlsManager
import com.winlator.cmod.ui.ThemedAlertHost
import com.winlator.cmod.ui.UiStrings
import com.winlator.cmod.ui.filemanager.FilePickerDialog
import com.winlator.cmod.ui.toast.WinToast
import com.winlator.cmod.widget.InputControlsView
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID

/** Hosts the same controls editor in the full-screen activity and over a running game. */
class ControlsEditorController(
    private val activity: AppCompatActivity,
    private val container: FrameLayout,
    initialProfile: ControlsProfile,
    overlayMode: Boolean,
    onExit: Runnable?
) {
    private var profile = initialProfile
    private var released = false
    private var pendingIconRequest: IconRequest? = null
    private var iconCache: List<CachedIcon>? = null
    private val handler = Handler(Looper.getMainLooper())

    // A slider drag or a burst of typing is undone as one edit.
    private var editOpen = false
    private var textSavePending = false
    private val textSaveRunnable = Runnable {
        textSavePending = false
        profile.save()
        endEdit()
    }

    private val inputControlsView = InputControlsView(activity).apply {
        setEditMode(true)
        setEditorOverlayMode(overlayMode)
        setOverlayOpacity(1f)
        setProfile(initialProfile)
    }
    private val overlay: ControlsEditorOverlay

    init {
        container.addView(inputControlsView, 0)
        val profiles = InputControlsManager(activity).getProfiles()
        val editorProfiles = if (profiles.any { it.id == initialProfile.id }) {
            profiles
        } else {
            listOf(initialProfile) + profiles
        }
        overlay = ControlsEditorOverlay(
            container,
            inputControlsView,
            editorProfiles.map { it.id },
            editorProfiles.map { it.name },
            initialProfile.id,
            PreferenceManager.getDefaultSharedPreferences(activity)
                .getFloat("overlay_opacity", InputControlsView.DEFAULT_OVERLAY_OPACITY),
            createEditorActions(),
            createSettingsCallbacks(),
            onExit?.let { exit ->
                Runnable {
                    flushPendingTextSave()
                    exit.run()
                }
            }
        )
        inputControlsView.setEditorListener(object : InputControlsView.EditorListener {
            override fun onSelectionChanged(element: ControlElement?) {
                flushPendingTextSave()
                overlay.setHasSelection(element != null)
                if (!overlay.isElementSettingsOpen()) return
                if (element == null) {
                    overlay.hideSettings()
                } else {
                    overlay.updateSettings(buildElementSettingsModel(element))
                    overlay.onCanvasChanged()
                }
            }

            override fun onElementsChanged() {
                overlay.onCanvasChanged()
                inputControlsView.selectedElement?.let(::refreshElementSettings)
            }

            override fun onElementGestureChanged(active: Boolean) {
                if (active) flushPendingTextSave()
                overlay.setDimmed(active)
            }

            override fun onUndoAvailabilityChanged(available: Boolean) {
                overlay.setUndoAvailable(available)
            }
        })
    }

    fun getProfileId(): Int = profile.id

    /** Writes out custom text still waiting for its debounce. */
    fun flush() {
        flushPendingTextSave()
    }

    fun isSettingsOpen(): Boolean = overlay.isSettingsOpen()

    fun closeSettings() {
        flushPendingTextSave()
        overlay.navigateBack()
    }

    fun release() {
        if (released) return
        flushPendingTextSave()
        released = true
        pendingIconRequest = null
        handler.removeCallbacksAndMessages(null)
        overlay.release()
        container.removeView(inputControlsView)
    }

    fun showMixWarningIfNeeded() {
        handler.postDelayed({
            if (released || activity.isFinishing || activity.isDestroyed) return@postDelayed
            val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
            if (!prefs.getBoolean("mix_warning_shown_v4", false)) {
                prefs.edit().putBoolean("mix_warning_shown_v4", true).apply()
                ThemedAlertHost.info(
                    activity,
                    "Gamepad + Mouse",
                    "Mixing gamepad and mouse bindings on the same controller may cause unexpected behavior in games. It is recommended to use only gamepad bindings or only mouse/keyboard bindings."
                )
            }
        }, 500)
    }

    private fun createEditorActions() = object : ControlsEditorActions {
        override fun onAddElement() {
            flushPendingTextSave()
            if (!inputControlsView.addElement()) toast(R.string.ui_no_profile_selected)
        }

        override fun onRemoveElement() {
            flushPendingTextSave()
            if (!inputControlsView.removeElement()) toast(R.string.ui_no_control_element_selected)
        }

        override fun onDuplicateElement() {
            flushPendingTextSave()
            if (!inputControlsView.duplicateElement()) toast(R.string.ui_no_control_element_selected)
        }

        override fun onUndo() {
            flushPendingTextSave()
            if (inputControlsView.undo()) overlay.refreshAppearance()
        }

        override fun onOpenSettings() {
            val element = inputControlsView.selectedElement
            if (element == null) {
                toast(R.string.ui_no_control_element_selected)
            } else {
                overlay.showSettings(buildElementSettingsModel(element))
            }
        }

        override fun onSelectProfile(profileId: Int) {
            switchProfile(profileId)
        }

        override fun onAppearanceChanged(
            entireProfile: Boolean,
            layer: ControlAppearance.Layer,
            color: Int?
        ) {
            flushPendingTextSave()
            if (entireProfile) {
                inputControlsView.recordProfileAppearanceSnapshot()
                profile.setAppearanceColor(layer, color)
                profile.save()
                inputControlsView.invalidate()
            } else {
                editSelected { it.setAppearanceColor(layer, color) }
            }
        }
    }

    private fun toast(stringRes: Int) {
        WinToast.show(activity, UiStrings.get(stringRes), Toast.LENGTH_SHORT)
    }

    private fun switchProfile(profileId: Int) {
        if (profile.id == profileId) return
        flushPendingTextSave()
        endEdit()
        val next = InputControlsManager.loadProfile(
            activity, ControlsProfile.getProfileFile(activity, profileId)
        )
        if (next == null) {
            toast(R.string.ui_profile_not_found)
            return
        }
        pendingIconRequest = null
        profile = next
        inputControlsView.setProfile(next)
        overlay.setProfile(next.id)
        inputControlsView.invalidate()
    }

    private fun beginEdit(element: ControlElement) {
        if (editOpen) return
        inputControlsView.recordElementSnapshot(element)
        editOpen = true
    }

    private fun startEdit(element: ControlElement) {
        flushPendingTextSave()
        beginEdit(element)
    }

    private fun endEdit() {
        editOpen = false
    }

    private fun commit(element: ControlElement) {
        profile.save()
        inputControlsView.invalidate()
        refreshElementSettings(element)
        endEdit()
    }

    private inline fun editSelected(update: (ControlElement) -> Unit) {
        val element = inputControlsView.selectedElement ?: return
        startEdit(element)
        update(element)
        commit(element)
    }

    private inline fun previewSelected(update: (ControlElement) -> Unit) {
        val element = inputControlsView.selectedElement ?: return
        startEdit(element)
        update(element)
        inputControlsView.invalidate()
    }

    private fun flushPendingTextSave() {
        if (!textSavePending) return
        handler.removeCallbacks(textSaveRunnable)
        textSaveRunnable.run()
    }

    private fun createSettingsCallbacks() = object : ControlElementSettingsCallbacks {
        override fun onTypeChanged(index: Int) = editSelected {
            it.type = ControlElement.Type.entries[index]
            inputControlsView.keepInside(it)
        }

        override fun onShapeChanged(index: Int) = editSelected {
            it.shape = ControlElement.Shape.entries[index]
            inputControlsView.keepInside(it)
        }

        override fun onRangeChanged(index: Int) = editSelected {
            it.range = ControlElement.Range.entries[index]
            inputControlsView.keepInside(it)
        }

        override fun onOrientationChanged(vertical: Boolean) = editSelected {
            it.orientation = if (vertical) 1 else 0
            inputControlsView.keepInside(it)
        }

        override fun onColumnsChanged(columns: Int) = editSelected {
            it.bindingCount = columns
            inputControlsView.keepInside(it)
        }

        override fun onScalePreview(percent: Int) = previewSelected {
            it.scale = percent / 100f
            inputControlsView.keepInside(it)
        }

        override fun onScaleChanged(percent: Int) {
            val element = inputControlsView.selectedElement ?: return
            startEdit(element)
            element.scale = percent / 100f
            inputControlsView.keepInside(element)
            commit(element)
            overlay.onCanvasChanged()
        }

        override fun onOpacityPreview(percent: Int) = previewSelected { it.opacity = percent / 100f }
        override fun onOpacityChanged(percent: Int) = editSelected { it.opacity = percent / 100f }
        override fun onToggleSwitchChanged(enabled: Boolean) =
            editSelected { it.isToggleSwitch = enabled }

        override fun onMouseMoveModeChanged(enabled: Boolean) =
            editSelected { it.isMouseMoveMode = enabled }

        override fun onDynamicStickChanged(enabled: Boolean) = editSelected { it.setDynamicStick(enabled) }
        override fun onZoneScalePreview(percent: Int) = previewSelected { it.zoneScale = percent / 100f }
        override fun onZoneScaleChanged(percent: Int) = editSelected { it.zoneScale = percent / 100f }
        override fun onFollowSpeedChanged(percent: Int) = editSelected { it.followSpeed = percent / 100f }
        override fun onSwipeableChanged(enabled: Boolean) = editSelected { it.isSwipeable = enabled }
        override fun onTouchThroughChanged(enabled: Boolean) = editSelected { it.isTouchThrough = enabled }

        override fun onTextChanged(text: String) {
            val element = inputControlsView.selectedElement ?: return
            beginEdit(element)
            element.text = text
            inputControlsView.invalidate()
            refreshElementSettings(element)
            handler.removeCallbacks(textSaveRunnable)
            textSavePending = true
            handler.postDelayed(textSaveRunnable, TEXT_SAVE_DELAY_MS)
        }

        override fun onIconSelected(iconKey: String) = editSelected {
            when {
                iconKey.startsWith(CUSTOM_ICON_PREFIX) -> {
                    it.customIconPath = iconKey.removePrefix(CUSTOM_ICON_PREFIX)
                    it.setIconId(NO_ICON_ID)
                }
                iconKey.startsWith(BUILTIN_ICON_PREFIX) -> {
                    it.customIconPath = null
                    it.setIconId(iconKey.removePrefix(BUILTIN_ICON_PREFIX).toByte().toInt())
                }
            }
        }

        override fun onIconLongPress(iconKey: String) {
            val element = inputControlsView.selectedElement ?: return
            if (!iconKey.startsWith(BUILTIN_ICON_PREFIX)) return
            val id = iconKey.removePrefix(BUILTIN_ICON_PREFIX).toByte().toInt()
            if (id != NO_ICON_ID) launchIconPicker(element, id)
        }

        override fun onRemoveIcon() = editSelected { it.customIconPath = null }

        override fun onBrowseIcon() {
            val element = inputControlsView.selectedElement ?: return
            launchIconPicker(element, null)
        }

        override fun onBindingSourceTypeChanged(bindingIndex: Int, sourceTypeIndex: Int) =
            editSelected {
                val binding = bindingValuesForSourceType(sourceTypeIndex).firstOrNull() ?: Binding.NONE
                it.setBindingAt(bindingIndex, binding)
            }

        override fun onBindingValueChanged(bindingIndex: Int, optionIndex: Int) {
            val element = inputControlsView.selectedElement ?: return
            val current = element.getBindingAt(bindingIndex)
            val binding = bindingValuesForSourceType(sourceTypeIndex(current)).getOrNull(optionIndex)
                ?: Binding.NONE
            if (binding == current) {
                refreshElementSettings(element)
            } else {
                startEdit(element)
                element.setBindingAt(bindingIndex, binding)
                commit(element)
            }
        }

        override fun onDone() {
            flushPendingTextSave()
        }
    }

    private fun refreshElementSettings(element: ControlElement) {
        if (element === inputControlsView.selectedElement) {
            overlay.updateSettings(buildElementSettingsModel(element))
        }
    }

    private fun buildElementSettingsModel(element: ControlElement): ControlElementSettingsModel {
        val type = element.type
        val isButton = type == ControlElement.Type.BUTTON
        val isRangeButton = type == ControlElement.Type.RANGE_BUTTON
        return ControlElementSettingsModel(
            typeIndex = type.ordinal,
            typeOptions = ControlElement.Type.names().asList(),
            showShape = isButton,
            shapeIndex = element.shape.ordinal,
            shapeOptions = ControlElement.Shape.names().asList(),
            showRange = isRangeButton,
            rangeIndex = element.range.ordinal,
            rangeOptions = ControlElement.Range.names().asList(),
            showOrientation = isRangeButton,
            verticalOrientation = element.orientation.toInt() == 1,
            showColumns = isRangeButton,
            columns = element.bindingCount,
            columnsMin = 3,
            columnsMax = 8,
            scalePercent = Math.round(element.scale * 100),
            opacityPercent = Math.round(element.opacity * 100),
            showToggleSwitch = isButton,
            toggleSwitch = element.isToggleSwitch,
            showMouseMoveMode = isButton,
            mouseMoveMode = element.isMouseMoveMode,
            showDynamicStick = type == ControlElement.Type.STICK,
            dynamicStick = element.dynamicStickFlag,
            zoneScalePercent = Math.round(element.zoneScale * 100),
            followSpeedPercent = Math.round(element.followSpeed * 100),
            showSwipeable = isButton || type == ControlElement.Type.D_PAD,
            swipeable = element.isSwipeable,
            swipeableBlocked = isButton && (element.isToggleSwitch || element.isMouseMoveMode),
            touchThrough = element.isTouchThrough,
            showTextAndIcon = isButton,
            text = element.text.orEmpty(),
            icons = buildIconList(element),
            hasCustomIcon = element.customIconPath != null,
            bindings = buildBindingRows(element)
        )
    }

    private fun buildBindingRows(element: ControlElement): List<ControlElementBindingRow> {
        val labels = when (element.type) {
            ControlElement.Type.BUTTON -> listOf("Binding", "Secondary Binding")
            ControlElement.Type.D_PAD, ControlElement.Type.STICK, ControlElement.Type.TRACKPAD ->
                listOf("Up", "Right", "Down", "Left")
            else -> emptyList()
        }
        return labels.mapIndexed { index, label ->
            val binding = element.getBindingAt(index)
            val sourceType = sourceTypeIndex(binding)
            ControlElementBindingRow(
                label,
                sourceType,
                bindingLabelsForSourceType(sourceType).asList(),
                bindingValuesForSourceType(sourceType).indexOf(binding).coerceAtLeast(0)
            )
        }
    }

    private fun sourceTypeIndex(binding: Binding): Int = when {
        binding.isKeyboard -> 0
        binding.isMouse -> 1
        else -> 2
    }

    private fun bindingValuesForSourceType(index: Int): Array<Binding> = when (index) {
        0 -> Binding.keyboardBindingValues()
        1 -> Binding.mouseBindingValues()
        else -> Binding.gamepadBindingValues()
    }

    private fun bindingLabelsForSourceType(index: Int): Array<String> = when (index) {
        0 -> Binding.keyboardBindingLabels()
        1 -> Binding.mouseBindingLabels()
        else -> Binding.gamepadBindingLabels()
    }

    private class CachedIcon(
        val key: String,
        val bitmap: Bitmap,
        val tint: ControlElementIconTint,
        val dimmed: Boolean = false,
        val longPressable: Boolean = false,
        val customPath: String? = null,
        val builtinId: Int = NO_ICON_ID
    )

    private class IconRequest(val element: ControlElement, val overrideId: Int?)

    private fun buildIconList(element: ControlElement): List<ControlElementIcon> {
        val cached = iconCache ?: loadIconCache().also { iconCache = it }
        val currentPath = element.customIconPath
        val selectedId = element.iconId.toInt()
        return cached.map { icon ->
            val selected = if (icon.customPath != null) {
                icon.customPath == currentPath
            } else {
                icon.builtinId == selectedId && currentPath == null
            }
            ControlElementIcon(icon.key, icon.bitmap, selected, icon.tint, icon.dimmed, icon.longPressable)
        }
    }

    private fun loadIconCache(): List<CachedIcon> = buildList {
        val directory = customIconsDir()
        val files = if (directory.exists()) NativeFileIndex.endingIn(directory, ".png") else null
        for (file in files.orEmpty().sortedBy { it.name }) {
            if (file.name.startsWith("override_")) continue
            val path = file.absolutePath
            val bitmap = loadAndScaleBitmap(path) ?: continue
            val tint = if (isDarkBitmap(bitmap)) ControlElementIconTint.INVERT else ControlElementIconTint.NONE
            add(CachedIcon(CUSTOM_ICON_PREFIX + path, bitmap, tint, customPath = path))
        }

        val icons = try {
            activity.assets.list(ICON_ASSET_DIR).orEmpty().mapNotNull { name ->
                FileUtils.getBasename(name).toByteOrNull()?.toInt()
            }.sorted()
        } catch (error: IOException) {
            Log.w(TAG, "Cannot list built-in icons", error)
            emptyList()
        }
        for (id in icons) {
            val override = getBuiltinOverridePath(id)
            val hasOverride = id != NO_ICON_ID && override.exists()
            val overridden = if (hasOverride) loadAndScaleBitmap(override.absolutePath) else null
            val bitmap = overridden ?: loadBuiltinIcon(id) ?: continue
            val icon = CachedIcon(
                BUILTIN_ICON_PREFIX + id, bitmap, ControlElementIconTint.BLUE,
                dimmed = hasOverride, longPressable = id != NO_ICON_ID, builtinId = id
            )
            if (id == NO_ICON_ID) add(0, icon) else add(icon)
        }
    }

    private fun loadBuiltinIcon(id: Int): Bitmap? = try {
        activity.assets.open("$ICON_ASSET_DIR/$id.png").use { BitmapFactory.decodeStream(it) }
            .also { if (it == null) Log.w(TAG, "Built-in icon $id failed to decode") }
    } catch (error: IOException) {
        Log.w(TAG, "Cannot open built-in icon $id", error)
        null
    }

    private fun loadAndScaleBitmap(path: String): Bitmap? {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) {
                Log.w(TAG, "Cannot decode dimensions of $path")
                return null
            }
            if (width <= MAX_ICON_DIMENSION && height <= MAX_ICON_DIMENSION) {
                return BitmapFactory.decodeFile(path)
            }

            var sampleSize = 1
            while (maxOf(width, height) / sampleSize / 2 >= MAX_ICON_DIMENSION) {
                sampleSize *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val sampled = BitmapFactory.decodeFile(path, options) ?: return null
            val scale = MAX_ICON_DIMENSION.toFloat() / maxOf(sampled.width, sampled.height)
            val scaled = try {
                Bitmap.createScaledBitmap(
                    sampled,
                    (sampled.width * scale).toInt().coerceAtLeast(1),
                    (sampled.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } catch (error: Exception) {
                sampled.recycle()
                throw error
            }
            if (scaled !== sampled) sampled.recycle()
            return scaled
        } catch (error: Exception) {
            Log.w(TAG, "Cannot decode $path", error)
            return null
        }
    }

    private fun isDarkBitmap(bitmap: Bitmap): Boolean {
        val step = (minOf(bitmap.width, bitmap.height) / 16).coerceAtLeast(1)
        var totalLuminance = 0L
        var count = 0
        for (y in 0 until bitmap.height step step) {
            for (x in 0 until bitmap.width step step) {
                val pixel = bitmap.getPixel(x, y)
                if ((pixel ushr 24) <= 32) continue
                val red = (pixel shr 16) and 0xff
                val green = (pixel shr 8) and 0xff
                val blue = pixel and 0xff
                totalLuminance += (red * 299L + green * 587L + blue * 114L) / 1000L
                count++
            }
        }
        return count > 0 && totalLuminance / count < 50
    }

    private fun launchIconPicker(element: ControlElement, overrideId: Int?) {
        flushPendingTextSave()
        val request = IconRequest(element, overrideId)
        pendingIconRequest = request
        FilePickerDialog.showImage(activity, UiStrings.get(R.string.ui_select_image), null) { picked ->
            if (pendingIconRequest === request) {
                pendingIconRequest = null
                applyPickedIcon(picked, request)
            }
        }
    }

    private fun applyPickedIcon(picked: File, request: IconRequest) {
        val destination = try {
            savePickedIcon(picked, request.overrideId)
        } catch (error: Exception) {
            Log.w(TAG, "Cannot save picked icon $picked", error)
            toast(R.string.ui_unable_to_set_icon)
            return
        }

        inputControlsView.invalidateIconCache()
        iconCache = null
        val element = request.element
        startEdit(element)
        element.customIconPath = destination.absolutePath
        element.setIconId(NO_ICON_ID)
        commit(element)
    }

    private fun savePickedIcon(picked: File, overrideId: Int?): File {
        val directory = customIconsDir()
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Cannot create icon directory $directory")
        }
        val destination = overrideId?.let(::getBuiltinOverridePath)
            ?: File(directory, "icon_${UUID.randomUUID()}.png")
        val bitmap = loadAndScaleBitmap(picked.absolutePath) ?: throw IOException("Invalid image")
        try {
            val temporary = Files.createTempFile(directory.toPath(), ".icon-", ".tmp")
            try {
                Files.newOutputStream(temporary).use { output ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                        throw IOException("Cannot encode icon")
                    }
                }
                // Keep the previous override available until the replacement PNG is complete.
                Files.move(temporary, destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(temporary)
            }
        } finally {
            bitmap.recycle()
        }
        return destination
    }

    companion object {
        private const val TAG = "Icons"
        private const val BUILTIN_ICON_PREFIX = "builtin:"
        private const val CUSTOM_ICON_PREFIX = "path:"
        private const val NO_ICON_ID = 0
        private const val ICON_ASSET_DIR = "inputcontrols/icons"
        private const val MAX_ICON_DIMENSION = 256
        private const val TEXT_SAVE_DELAY_MS = 400L

        private fun customIconsDir(): File =
            File(Environment.getExternalStorageDirectory(), "winlator/custom_icons")

        @JvmStatic
        fun getBuiltinOverridePath(iconId: Int): File = File(customIconsDir(), "override_$iconId.png")
    }
}
