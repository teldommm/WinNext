package com.winlator.cmod.xenvironment

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(ExperimentalCoroutinesApi::class)
internal class SessionAudioTasks {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.IO.limitedParallelism(1))

    fun submit(task: Runnable) {
        scope.launch { runInterruptible { task.run() } }
    }

    @Throws(InterruptedException::class)
    fun cancelAndWait(): Boolean {
        job.cancel()
        return runBlocking {
            withTimeoutOrNull(2_000) {
                job.join()
                true
            } ?: false
        }
    }
}
