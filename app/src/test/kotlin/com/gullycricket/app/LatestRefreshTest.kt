package com.gullycricket.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class LatestRefreshTest {
    @Test fun replacingRefreshKeepsProgressAndDiscardsStaleData() = runBlocking {
        val progress = mutableListOf<Boolean>()
        val refresh = LatestRefresh(this) { progress.add(it) }
        var data = "cached"
        val stale = CompletableDeferred<String>()
        val latest = CompletableDeferred<String>()
        refresh.start { data = stale.await() }
        yield()
        refresh.start { data = latest.await() }
        stale.complete("old")
        yield()
        assertEquals("cached", data)
        assertTrue(progress.last())
        latest.complete("new")
        yield()
        assertEquals("new", data)
        assertFalse(progress.last())
    }

    @Test fun navigationOrWriteCancelsPendingResult() = runBlocking {
        var loading = false
        val refresh = LatestRefresh(this) { loading = it }
        val result = CompletableDeferred<String>()
        var data = "initial"
        refresh.start { data = result.await() }
        yield()
        refresh.cancel()
        data = "edited"
        result.complete("old")
        yield()
        assertEquals("edited", data)
        assertFalse(loading)
    }
}
