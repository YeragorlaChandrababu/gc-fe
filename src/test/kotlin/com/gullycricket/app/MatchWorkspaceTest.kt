package com.gullycricket.app
import org.junit.Test
import org.junit.Assert.*
import java.time.ZoneId
class MatchWorkspaceTest {
 @Test fun convertsLocalSchedule(){assertEquals("2027-01-01T03:30:00Z",matchInstant("2027-01-01 09:00",ZoneId.of("Asia/Kolkata")).toString())}
 @Test fun rejectsInvalidDates(){assertTrue(runCatching{matchInstant("2027-02-30 09:00")}.isFailure)}
 @Test fun validatesLineups(){assertTrue(lineupValid(setOf("a","b"),setOf("c"),"a","b",2));assertFalse(lineupValid(setOf("a","b"),setOf("a"),"a","b",2));assertFalse(lineupValid(setOf("a","b"),emptySet(),"a","a",2))}
}
