package com.gullycricket.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoInitialsTest {
    @Test fun namesAndFallbacks(){
        assertEquals("R",photoInitials(" ravi "))
        assertEquals("CY",photoInitials(" Charan   Yeragorla "))
        assertEquals("RG",photoInitials("Ramachandrapura Ground Club"))
        assertEquals("?",photoInitials(" "))
    }
}