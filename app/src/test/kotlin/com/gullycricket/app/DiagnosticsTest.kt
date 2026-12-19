package com.gullycricket.app

import org.junit.Assert.*
import org.junit.Test

class DiagnosticsTest {
    @Test fun diagnosticsAreBoundedAndExcludeExceptionDetails(){
        Diagnostics.clear()
        repeat(110){Diagnostics.record(Area.API,Outcome.RESPONSE,200)}
        Diagnostics.failure(Area.SETUP,java.net.UnknownHostException("sensitive.example"))
        Diagnostics.record(Area.LOGIN,Outcome.RESPONSE,401,"sensitive.example")
        val id=java.util.UUID.randomUUID().toString()
        Diagnostics.record(Area.API,Outcome.RESPONSE,409,id)
        val items=Diagnostics.entries.value
        assertEquals(100,items.size)
        assertTrue(items.first().contains(id))
        assertTrue(items.any{it.contains("DNS")})
        assertFalse(items.any{it.contains("sensitive")})
        Diagnostics.clear()
        assertTrue(Diagnostics.entries.value.isEmpty())
    }
}
