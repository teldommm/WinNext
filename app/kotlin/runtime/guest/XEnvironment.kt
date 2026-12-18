package com.winlite.runtime.guest

import android.content.Context
import android.util.Log
import com.winlite.audio.PulseAudioComponent
import com.winlite.audio.SessionAudioTasks
import com.winlite.components.ImageFs
import com.winlite.runtime.ComponentKind
import com.winlite.runtime.SessionBridge
import com.winlite.storage.FileUtils
import java.io.File

class XEnvironment(val context: Context, val imageFs: ImageFs) : Iterable<EnvironmentComponent> {
    private val lifecycleLock = Any()
    // Core orders components. The Android adapter owns the handles that actually started.
    private var startClaimed = false
    @Volatile private var stopRequested = false
    private val components = ArrayList<EnvironmentComponent>()
    private val componentTypes = ArrayList<ComponentKind>()
    private val started = ArrayList<Int>()
    // Audio suspend and resume can block in pactl and must run in order.
    private val audio = SessionAudioTasks()

    internal fun addComponent(component: EnvironmentComponent, type: ComponentKind) {
        synchronized(lifecycleLock) {
            check(!startClaimed && !stopRequested) { "Component registration is closed" }
            component.attach(this)
            components.add(component)
            componentTypes.add(type)
        }
    }

    fun <T : EnvironmentComponent> getComponent(componentClass: Class<T>): T? =
        components.firstOrNull { it.javaClass == componentClass }?.let(componentClass::cast)

    override fun iterator(): MutableIterator<EnvironmentComponent> = components.iterator()

    val tmpDir: File
        get() {
            val directory = File(context.filesDir, "tmp")
            if (!directory.isDirectory) {
                directory.mkdirs()
                FileUtils.chmod(directory, 0x1f9)
            }
            return directory
        }

    fun startEnvironmentComponents() {
        try {
            synchronized(lifecycleLock) {
                if (startClaimed || stopRequested) return
                startClaimed = true
                FileUtils.clear(tmpDir)
            }
            val order = SessionBridge.componentOrder(IntArray(componentTypes.size) { componentTypes[it].id })
            for (index in order) {
                synchronized(lifecycleLock) {
                    if (stopRequested) return
                    // A partially started component also needs cleanup.
                    started.add(index)
                    components[index].start()
                }
            }
        } catch (failure: RuntimeException) {
            stopEnvironmentComponents()
            throw failure
        } catch (failure: Error) {
            stopEnvironmentComponents()
            throw failure
        }
    }

    fun stopEnvironmentComponents() {
        stopRequested = true
        try {
            if (!audio.cancelAndWait()) Log.w(TAG, "Audio worker did not stop in time")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        synchronized(lifecycleLock) {
            while (true) {
                val index = if (started.isEmpty()) -1 else started.removeAt(started.lastIndex)
                if (index < 0) break
                try {
                    components[index].stop()
                } catch (error: RuntimeException) {
                    Log.e(TAG, "Component shutdown failed", error)
                }
            }
        }
    }

    fun setAudioSuspended(suspend: Boolean) {
        val pulse = getComponent(PulseAudioComponent::class.java)
        if (pulse == null || stopRequested) return
        audio.submit {
            if (suspend) pulse.suspend() else pulse.resume()
        }
    }

    private companion object {
        const val TAG = "XEnvironment"
    }
}
