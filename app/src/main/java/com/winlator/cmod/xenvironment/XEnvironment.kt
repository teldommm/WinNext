package com.winlator.cmod.xenvironment

import android.content.Context
import android.util.Log
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.xenvironment.components.PulseAudioComponent
import java.io.File

class XEnvironment(val context: Context, val imageFs: ImageFs) : Iterable<EnvironmentComponent> {
    private val lifecycle = Any()
    @Volatile private var stopped = false
    private var starting = false
    private var started = 0
    private val components = ArrayList<EnvironmentComponent>()
    // Audio suspend and resume can block in pactl and must run in order.
    private val audio = SessionAudioTasks()

    fun addComponent(component: EnvironmentComponent) {
        component.attach(this)
        components.add(component)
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
            synchronized(lifecycle) {
                if (stopped || starting) return
                starting = true
                FileUtils.clear(tmpDir)
            }
            for (component in components) {
                synchronized(lifecycle) {
                    if (stopped) return
                    ++started // Include a component whose start fails partway through.
                    component.start()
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
        stopped = true
        try {
            if (!audio.cancelAndWait()) Log.w(TAG, "Audio worker did not stop in time")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        synchronized(lifecycle) {
            while (started > 0) {
                try {
                    components[--started].stop()
                } catch (error: RuntimeException) {
                    Log.e(TAG, "Component shutdown failed", error)
                }
            }
        }
    }

    fun setAudioSuspended(suspend: Boolean) {
        val pulse = getComponent(PulseAudioComponent::class.java)
        if (stopped || pulse == null) return
        audio.submit {
            if (suspend) pulse.suspend() else pulse.resume()
        }
    }

    private companion object {
        const val TAG = "XEnvironment"
    }
}
