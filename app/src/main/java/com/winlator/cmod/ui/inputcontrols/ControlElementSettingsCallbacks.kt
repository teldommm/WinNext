package com.winlator.cmod.ui.inputcontrols

interface ControlElementSettingsCallbacks {
    fun onTypeChanged(index: Int)
    fun onShapeChanged(index: Int)
    fun onRangeChanged(index: Int)
    fun onOrientationChanged(vertical: Boolean)
    fun onColumnsChanged(columns: Int)
    fun onScaleChanged(percent: Int)
    fun onOpacityChanged(percent: Int)

    // Preview updates stay unsaved until the slider is released.
    fun onScalePreview(percent: Int)
    fun onOpacityPreview(percent: Int)
    fun onToggleSwitchChanged(enabled: Boolean)
    fun onMouseMoveModeChanged(enabled: Boolean)
    fun onSwipeableChanged(enabled: Boolean)
    fun onTouchThroughChanged(enabled: Boolean)
    fun onDynamicStickChanged(enabled: Boolean)
    // Zone side in percent of the stick diameter (150–500).
    fun onZoneScalePreview(percent: Int)
    fun onZoneScaleChanged(percent: Int)
    // Follow speed is committed on slider release (0–100).
    fun onFollowSpeedChanged(percent: Int)
    fun onTextChanged(text: String)

    // The icon list supplies keys in the form "builtin:<id>" or "path:<absolutePath>".
    fun onIconSelected(iconKey: String)
    fun onIconLongPress(iconKey: String)
    fun onRemoveIcon()
    fun onBrowseIcon()

    fun onBindingSourceTypeChanged(bindingIndex: Int, sourceTypeIndex: Int)
    fun onBindingValueChanged(bindingIndex: Int, optionIndex: Int)

    fun onDone()
}
