package com.winlite.input.controls

import com.winlite.input.gamepad.ExternalController
import com.winlite.input.gamepad.GamepadState

/** Live controller bindings used by the guest input worker. */
interface SessionInput {
    val pointerSensitivity: Float
    fun configuredController(deviceId: Int): ExternalController?
    fun virtualGamepad(prepare: Boolean): GamepadState?
    fun processExternalControllerMotion(controller: ExternalController)
    fun releaseExternalController(controller: ExternalController)
    fun releaseSessionInput(activeControllers: Set<ExternalController>)
}
