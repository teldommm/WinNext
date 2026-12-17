package com.winlator.cmod.widget

import android.content.Context
import android.view.SurfaceView
import com.winlator.cmod.renderer.ViewTransformation
import com.winlator.cmod.xserver.XServer

/** Surface and input contract shared by the activity and the X server's renderer. */
abstract class XServerRendererView protected constructor(
    context: Context,
    @JvmField protected val xServer: XServer,
) : SurfaceView(context) {
    @JvmField val viewTransformation = ViewTransformation()

    abstract fun onPause()
    abstract fun onResume()
    abstract fun onDestroy()

    abstract fun toggleFullscreen()
    abstract fun isFullscreen(): Boolean

    abstract fun setCursorVisible(visible: Boolean)
    abstract fun setScreenOffsetYRelativeToCursor(relative: Boolean)
    abstract fun setMagnifierZoom(zoom: Float)
    abstract fun getMagnifierZoom(): Float
    abstract fun setUnviewableWMClasses(vararg classes: String?)

    abstract fun onPointerMove(x: Short, y: Short)
    abstract fun requestRender()
    abstract fun queueEvent(action: Runnable)
    abstract fun onSurfaceChanged(width: Int, height: Int)
    abstract fun forceCleanup()
    abstract fun setFpsWindowId(windowId: Int)
    abstract fun setPipMode(pipMode: Boolean)
    abstract fun setFrameRating(frameRating: Any?)
    abstract fun setFpsLimit(fps: Int)
}
