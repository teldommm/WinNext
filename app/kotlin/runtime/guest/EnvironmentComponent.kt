package com.winlator.cmod.xenvironment

abstract class EnvironmentComponent {
    protected lateinit var environment: XEnvironment
        private set

    internal fun attach(environment: XEnvironment) {
        this.environment = environment
    }

    abstract fun start()
    abstract fun stop()
}
