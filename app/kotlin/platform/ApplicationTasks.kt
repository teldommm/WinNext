package com.winlator.cmod.core

import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Work that belongs to the process, such as an installation or a shared cache write. */
@OptIn(ExperimentalCoroutinesApi::class)
class ApplicationTasks(parallelism: Int) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(parallelism))

    fun launch(task: Runnable) {
        scope.launch { task.run() }
    }

    companion object {
        @JvmStatic
        fun post(owner: LifecycleOwner, task: Runnable) {
            post(owner.lifecycleScope, task)
        }

        @JvmStatic
        fun post(scope: CoroutineScope, task: Runnable) {
            scope.launch(Dispatchers.Main.immediate) { task.run() }
        }
    }
}
