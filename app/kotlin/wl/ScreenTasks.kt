package com.winlator.cmod.core

import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Keeps work and UI callbacks within the lifetime of a screen controller. */
@OptIn(ExperimentalCoroutinesApi::class)
class ScreenTasks(owner: LifecycleOwner) {
    private val lifetime = SupervisorJob(owner.lifecycleScope.coroutineContext[Job])
    private val scope = CoroutineScope(lifetime + Dispatchers.Main.immediate)
    private val io = Dispatchers.IO.limitedParallelism(1)

    fun isActive(): Boolean = lifetime.isActive

    fun launch(task: Runnable): Job = scope.launch(io) { task.run() }

    fun launchCancellable(task: Consumer<BooleanSupplier>): Job = scope.launch(io) {
        task.accept(BooleanSupplier { !isActive })
    }

    fun post(task: Runnable) {
        scope.launch { task.run() }
    }

    fun cancel() = lifetime.cancel()
}
