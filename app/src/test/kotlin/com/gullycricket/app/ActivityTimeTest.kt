package com.gullycricket.app

import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class ActivityTimeTest {
    @Test fun displayUsesTheDeviceZoneAndKeepsUnknownFormats(){
        val value="2026-12-19T21:15:00Z"
        val utc=activityTime(value,ZoneId.of("UTC"))
        assertNotEquals(value,utc)
        assertNotEquals(utc,activityTime(value,ZoneId.of("Asia/Kolkata")))
        assertEquals("—",activityTime("null"))
        assertEquals("unknown",activityTime("unknown"))
    }
}
