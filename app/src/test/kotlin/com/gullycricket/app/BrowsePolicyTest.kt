package com.gullycricket.app

import org.junit.Assert.*
import org.junit.Test

class BrowsePolicyTest {
    @Test fun revalidateAtDeadlineAndAfterClockRollback(){
        assertTrue(BrowsePolicy.fresh("LIVE",100L,5099L))
        assertFalse(BrowsePolicy.fresh("LIVE",100L,5100L))
        assertFalse(BrowsePolicy.fresh("LIVE",200L,100L))
        assertFalse(BrowsePolicy.fresh("LIVE",null,100L))
    }
    @Test fun volatileListsExpireBeforeClubData(){
        assertFalse(BrowsePolicy.fresh("TOURNAMENTS",0L,120000L))
        assertTrue(BrowsePolicy.fresh("PLAYERS",0L,120000L))
        assertTrue(BrowsePolicy.fresh("VENUES",0L,899999L))
        assertFalse(BrowsePolicy.fresh("TEAMS",0L,300000L))
    }

    @Test fun onlyActivePublicCardsPollFrequently(){
        assertEquals(3000L,publicScoreDelay("IN_PROGRESS"))
        assertEquals(0L,publicScoreDelay("COMPLETED"))
        assertEquals(0L,publicScoreDelay("CORRECTED_FINALIZED"))
        assertTrue(publicScoreDelay("SCHEDULED")>publicScoreDelay("IN_PROGRESS"))
    }
    @Test fun searchAcrossTeamAndVenue() {
        assertTrue(matchesQuery("  ground   RAVI ", "Ravi Team", "Ramachandrapura Ground"))
        assertTrue(matchesQuery(" ", "Suri"))
        assertFalse(matchesQuery("ravi turf", "Ravi Team", "Suri Team"))
    }

    @Test fun chaseUsesRemainingLegalBalls() {
        assertEquals("13 needed from 7 balls · Required RR 11.14", chaseRequirement(13, 7))
        assertEquals("2 needed from 1 ball · Required RR 12.00", chaseRequirement(2, 1))
        assertEquals("Target reached", chaseRequirement(0, 0))
        assertEquals("No balls remaining", chaseRequirement(5, 0))
    }
}
