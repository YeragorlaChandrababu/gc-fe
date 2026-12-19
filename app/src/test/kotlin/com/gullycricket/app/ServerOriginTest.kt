package com.gullycricket.app

import org.junit.Assert.*
import org.junit.Test

class ServerOriginTest {
    @Test fun acceptsHttpsOriginsOnly(){
        assertEquals("https://club.example",validatedOrigin(" https://Club.example/ "))
        assertEquals("https://club.example:8443",validatedOrigin("https://club.example:8443"))
        listOf("","http://club.example","https://user@club.example","https://club.example/api","https://club.example?x","https://club.example:99999").forEach{assertNull(validatedOrigin(it))}
    }
}
