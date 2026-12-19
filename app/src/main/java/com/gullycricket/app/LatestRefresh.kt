package com.gullycricket.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch

/** Calls and callbacks run on the same dispatcher as the screen state. */
internal class LatestRefresh(private val scope: CoroutineScope, private val progress: (Boolean) -> Unit) {
    private var active: Job? = null

    fun cancel() {
        val previous = active ?: return
        active = null
        previous.cancel()
        progress(false)
    }

    fun start(load: suspend () -> Unit) {
        val previous = active
        val next = scope.launch(start = CoroutineStart.LAZY) {
            try {
                load()
            } finally {
                if (active === currentCoroutineContext()[Job]) {
                    active = null
                    progress(false)
                }
            }
        }
        active = next
        previous?.cancel()
        progress(true)
        next.start()
    }
}
