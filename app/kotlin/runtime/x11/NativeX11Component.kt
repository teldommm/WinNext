package com.winlator.cmod.xenvironment.components

import com.winlator.cmod.widget.NativeX11View
import com.winlator.cmod.xconnector.UnixSocketConfig
import com.winlator.cmod.xenvironment.EnvironmentComponent
import java.io.File

/** Owns the X11 and shared memory sockets for display :0. */
class NativeX11Component(private val view: NativeX11View) : EnvironmentComponent() {
    override fun start() {
        val root = environment.imageFs.rootDir
        view.start(
            File(root, UnixSocketConfig.XSERVER_PATH.substring(1)).absolutePath,
            File(root, UnixSocketConfig.SYSVSHM_SERVER_PATH.substring(1)).absolutePath,
        )
    }

    override fun stop() = view.close()
}
