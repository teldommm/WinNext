package com.winlite.graphics

import com.winlite.runtime.EnvVars
import com.winlite.runtime.LaunchEnvironment

object WineVideoSettings {
    const val DXGI_DEVICE_MANAGER_WORKAROUND = "WINE_DO_NOT_CREATE_DXGI_DEVICE_MANAGER"

    @JvmStatic
    fun isDisabled(name: String?, value: String?): Boolean =
        name == DXGI_DEVICE_MANAGER_WORKAROUND && LaunchEnvironment.isVideoOverrideDisabled(value)

    @JvmStatic
    fun apply(environment: EnvVars) {
        val key = DXGI_DEVICE_MANAGER_WORKAROUND
        if (isDisabled(key, environment[key])) environment.remove(key)
    }
}
