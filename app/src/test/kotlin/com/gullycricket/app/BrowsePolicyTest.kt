package com.gullycricket.app

import org.junit.Assert.*
import org.junit.Test

class BrowsePolicyTest {
    @Test fun revalidateAtDeadlineAndAfterClockRollback(){
        assertTrue(BrowsePolicy.fresh("LIVE",100L,30099L))
        assertFalse(BrowsePolicy.fresh("LIVE",100L,30100L))
        assertFalse(BrowsePolicy.fresh("LIVE",200L,100L))
        assertFalse(BrowsePolicy.fresh("LIVE",null,100L))
    }
    @Test fun volatileListsExpireBeforeClubData(){
        assertFalse(BrowsePolicy.fresh("TOURNAMENTS",0L,120000L))
        assertTrue(BrowsePolicy.fresh("PLAYERS",0L,120000L))
        assertTrue(BrowsePolicy.fresh("VENUES",0L,899999L))
        assertFalse(BrowsePolicy.fresh("TEAMS",0L,300000L))
    }
}
