package com.winlator.cmod.xenvironment

/** Stable component tags shared with winlite_core's dependency graph. */
enum class ComponentType(val id: Int) {
    SHARED_MEMORY(1),
    NATIVE_X11(2),
    ALSA(3),
    PULSE_AUDIO(4),
    GUEST_LAUNCHER(5),
}

abstract class EnvironmentComponent {
    protected lateinit var environment: XEnvironment
        private set

    internal fun attach(environment: XEnvironment) {
        this.environment = environment
    }

    abstract fun start()
    abstract fun stop()
}
