package com.winlite.input.controls

import android.content.Context
import android.view.InputDevice
import com.winlite.input.gamepad.ExternalController
import com.winlite.input.gamepad.ExternalControllerBinding
import com.winlite.input.gamepad.GamepadState
import com.winlite.storage.FileUtils
import com.winlite.ui.inputcontrols.InputControlsView
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.util.Collections
import java.util.Locale

class ControlsProfile(private val context: Context, @JvmField val id: Int) : Comparable<ControlsProfile> {
    var name: String = ""
    var themeColor: Int = 0
    var fillColor: Int = 0
    var appearance: ControlAppearance = ControlAppearance.DEFAULT
    var isElementsLoaded: Boolean = false
        private set
    var isVirtualGamepad: Boolean = false
        private set
    val isTemplate: Boolean
        get() = name.lowercase(Locale.ENGLISH).contains("template")

    private var cursorSpeed = 1f
    private val mutableElements = ArrayList<ControlElement>()
    val elements: List<ControlElement> = Collections.unmodifiableList(mutableElements)
    private val controllers = ArrayList<ExternalController>()
    private var controllersLoaded = false
    val gamepadState: GamepadState by lazy(LazyThreadSafetyMode.NONE) { GamepadState() }

    // Keep the stored profile speed for .icp interoperability. Runtime bindings use global speed.
    fun setCursorSpeed(speed: Float) {
        val value = if (speed.isFinite() && speed > 0f) speed else 1f
        cursorSpeed = Math.round(value.coerceIn(MIN_CURSOR_SPEED, MAX_CURSOR_SPEED) * 100f) / 100f
    }

    fun hasAppearanceOverride(layer: ControlAppearance.Layer): Boolean =
        appearance.getColor(layer) != null ||
            (layer == ControlAppearance.Layer.FILL && fillColor != 0) ||
            (layer == ControlAppearance.Layer.SYMBOL && themeColor != 0)

    fun setAppearanceColor(layer: ControlAppearance.Layer, color: Int?) {
        appearance = appearance.withColor(layer, color)
        if (color == null && layer == ControlAppearance.Layer.FILL) fillColor = 0
        if (color == null && layer == ControlAppearance.Layer.SYMBOL) themeColor = 0
    }

    fun addController(id: String): ExternalController? {
        getController(id)?.let { return it }
        val controller = ExternalController.getController(id) ?: return null
        controllers.add(controller)
        controllersLoaded = true
        return controller
    }

    fun removeController(controller: ExternalController) {
        if (!controllersLoaded) loadControllers()
        controllers.remove(controller)
    }

    fun getController(id: String): ExternalController? {
        if (!controllersLoaded) loadControllers()
        return controllers.firstOrNull { it.id == id }
    }

    fun getController(deviceId: Int): ExternalController? {
        if (!controllersLoaded) loadControllers()
        controllers.firstOrNull { it.deviceId == deviceId }?.let { return it }

        val descriptor = InputDevice.getDevice(deviceId)?.descriptor ?: return null
        // Keep the same slot when a physical controller reconnects under a new device ID.
        return controllers.firstOrNull { it.id == descriptor }?.apply { this.deviceId = deviceId }
    }

    override fun toString(): String = name

    override fun compareTo(other: ControlsProfile): Int = id.compareTo(other.id)

    fun save() {
        val file = getProfileFile(context, id)
        try {
            val data = JSONObject()
                .put("id", id)
                .put("name", name)
                .put("cursorSpeed", cursorSpeed as Any)
            if (themeColor != 0) data.put("themeColor", themeColor)
            if (fillColor != 0) data.put("fillColor", fillColor)
            appearance.writeTo(data)

            val existing = if ((!isElementsLoaded || !controllersLoaded) && file.isFile) {
                JSONObject(FileUtils.readString(file))
            } else {
                null
            }
            val savedElements = if (!isElementsLoaded && existing != null) {
                existing.getJSONArray("elements")
            } else {
                JSONArray().apply {
                    for (element in elements) put(element.toJSONObject())
                }
            }
            data.put("elements", savedElements)

            val savedControllers = if (!controllersLoaded && existing != null) {
                if (existing.has("controllers")) existing.getJSONArray("controllers") else JSONArray()
            } else {
                JSONArray().apply {
                    for (controller in controllers) controller.toJSONObject()?.let { put(it) }
                }
            }
            if (savedControllers.length() > 0) data.put("controllers", savedControllers)

            FileUtils.writeString(file, data.toString())
        } catch (_: JSONException) {
            // An unreadable profile may still contain unloaded data, so keep its existing file.
        }
    }

    fun addElement(element: ControlElement) {
        mutableElements.add(element)
        isElementsLoaded = true
    }

    fun addElementAt(index: Int, element: ControlElement) {
        if (index in 0..mutableElements.size) mutableElements.add(index, element)
        else mutableElements.add(element)
        isElementsLoaded = true
    }

    fun removeElement(element: ControlElement) {
        mutableElements.remove(element)
        isElementsLoaded = true
    }

    fun loadControllers(): ArrayList<ExternalController> {
        controllers.clear()
        controllersLoaded = false
        val file = getProfileFile(context, id)
        if (!file.isFile) return controllers

        try {
            val data = JSONObject(FileUtils.readString(file))
            if (!data.has("controllers")) return controllers
            val savedControllers = data.getJSONArray("controllers")
            for (index in 0 until savedControllers.length()) {
                val saved = savedControllers.getJSONObject(index)
                val controller = ExternalController().apply {
                    id = saved.getString("id")
                    name = saved.getString("name")
                }

                val bindings = saved.getJSONArray("controllerBindings")
                for (bindingIndex in 0 until bindings.length()) {
                    val binding = bindings.getJSONObject(bindingIndex)
                    controller.addControllerBinding(ExternalControllerBinding().apply {
                        keyCode = binding.getInt("keyCode")
                        this.binding = Binding.fromString(binding.getString("binding"))
                    })
                }
                controllers.add(controller)
            }
            controllersLoaded = true
        } catch (error: JSONException) {
            error.printStackTrace()
        }
        return controllers
    }

    // The virtual pad slot must exist before Wine enumerates input devices and before the first draw.
    fun prepareGamepad() {
        if (isElementsLoaded) return
        val file = getProfileFile(context, id)
        var found = false
        if (file.isFile) {
            try {
                val savedElements = JSONObject(FileUtils.readString(file)).getJSONArray("elements")
                for (index in 0 until savedElements.length()) {
                    val bindings = savedElements.getJSONObject(index).getJSONArray("bindings")
                    var allGamepad = true
                    for (bindingIndex in 0 until bindings.length()) {
                        if (!Binding.fromString(bindings.getString(bindingIndex)).isGamepad) allGamepad = false
                    }
                    if (allGamepad) {
                        found = true
                        break
                    }
                }
            } catch (error: JSONException) {
                error.printStackTrace()
            }
        }
        isVirtualGamepad = found
    }

    fun loadElements(view: InputControlsView) {
        mutableElements.clear()
        isElementsLoaded = false
        isVirtualGamepad = false
        val file = getProfileFile(context, id)
        if (!file.isFile) return

        try {
            val data = JSONObject(FileUtils.readString(file))
            themeColor = data.optInt("themeColor", 0)
            fillColor = data.optInt("fillColor", 0)
            appearance = ControlAppearance.fromJson(data.optJSONObject("appearance"))
            val savedElements = data.getJSONArray("elements")
            for (index in 0 until savedElements.length()) {
                val element = elementFromJSON(savedElements.getJSONObject(index), view)
                    ?: throw JSONException("Invalid control element at index $index")
                if ((0 until element.bindingCount).all { element.getBindingAt(it).isGamepad }) {
                    isVirtualGamepad = true
                }
                mutableElements.add(element)
            }
            isElementsLoaded = true
        } catch (error: JSONException) {
            error.printStackTrace()
        }
    }

    companion object {
        const val MIN_CURSOR_SPEED = 0.1f
        const val MAX_CURSOR_SPEED = 2.0f

        @JvmStatic
        fun getProfileFile(context: Context, id: Int): File =
            File(InputControlsManager.getProfilesDir(context), "controls-$id.icp")

        @JvmStatic
        fun elementFromJSON(data: JSONObject?, view: InputControlsView): ControlElement? {
            if (data == null) return null
            return try {
                ControlElement(view).apply {
                    type = ControlElement.Type.valueOf(data.getString("type"))
                    shape = ControlElement.Shape.valueOf(data.getString("shape"))
                    isToggleSwitch = data.getBoolean("toggleSwitch")
                    setX((data.getDouble("x") * view.maxWidth).toInt())
                    setY((data.getDouble("y") * view.maxHeight).toInt())
                    scale = data.getDouble("scale").toFloat()
                    text = data.getString("text")
                    setIconId(data.getInt("iconId"))
                    if (data.has("range")) range = ControlElement.Range.valueOf(data.getString("range"))
                    if (data.has("orientation")) orientation = data.getInt("orientation").toByte()
                    if (data.has("opacity")) opacity = data.getDouble("opacity").toFloat()
                    if (data.has("customColor")) customColor = data.getInt("customColor")
                    customFillColor = data.optInt("fillColor", 0)
                    appearance = ControlAppearance.fromJson(data.optJSONObject("appearance"))
                    if (data.has("mouseMoveMode")) isMouseMoveMode = data.getBoolean("mouseMoveMode")
                    isTouchThrough = data.optBoolean("touchThrough", false)
                    if (!isTouchThroughEnabled) isSwipeable = data.optBoolean("swipeable", false)
                    setDynamicStick(data.optBoolean("dynamicStick", false))
                    zoneScale = data.optDouble("zoneScale", ControlElement.DEFAULT_ZONE_SCALE.toDouble()).toFloat()
                    followSpeed = data.optDouble("followSpeed", ControlElement.DEFAULT_FOLLOW_SPEED.toDouble()).toFloat()
                    if (data.has("customIconPath")) customIconPath = data.getString("customIconPath")
                    val bindings = data.getJSONArray("bindings")
                    for (index in 0 until bindings.length()) {
                        setBindingAt(index, Binding.fromString(bindings.getString(index)))
                    }
                }
            } catch (error: JSONException) {
                error.printStackTrace()
                null
            } catch (error: IllegalArgumentException) {
                error.printStackTrace()
                null
            }
        }
    }
}
