package com.gullycricket.app

import org.junit.Assert.*
import org.junit.Test

class TournamentBracketTest {
    @Test fun checkRegisteredSquadsBeforeGenerating(){
        val a=EntryCheck("A","APPROVED",1,3,0,0)
        val b=a.copy(team="B")
        assertTrue(generationIssues("ROUND_ROBIN",1,3,listOf(a,b)).isEmpty())
        assertEquals(3,generationIssues("ROUND_ROBIN",1,3,listOf(a,b.copy(active=2,inactive=1,shared=1))).size)
        assertTrue(generationIssues("KNOCKOUT",1,3,listOf(a,b,a.copy(team="C"))).isNotEmpty())
        assertTrue(generationIssues("GROUP_LEAGUE",2,3,listOf(a,b)).isNotEmpty())
        assertTrue(generationIssues("ROUND_ROBIN",1,3,listOf(a,b.copy(state="PENDING"))).isNotEmpty())
    }
    @Test fun missingFutureRoundsArePlaceholders(){
        val rounds=knockoutRounds((1..4).map{BracketPosition(1,it)})
        assertEquals(listOf(4,2,1),rounds.map{it.size})
        assertEquals(listOf(true,false,false),rounds.map{it.generated})
        assertEquals("Final",bracketStage(rounds.last().size))
    }
    @Test fun playoffsCanStartAfterGroupRounds(){
        val rounds=knockoutRounds(listOf(BracketPosition(6,1),BracketPosition(6,2),BracketPosition(7,1)))
        assertEquals(listOf(6,7),rounds.map{it.round})
        assertTrue(rounds.all{it.generated})
    }
    @Test fun inconsistentOrPartialLayoutIsRejected(){
        assertTrue(knockoutRounds(listOf(BracketPosition(1,2))).isEmpty())
        assertTrue(knockoutRounds(listOf(BracketPosition(1,1),BracketPosition(1,1))).isEmpty())
        assertTrue(knockoutRounds(listOf(BracketPosition(1,1),BracketPosition(1,2),BracketPosition(3,1))).isEmpty())
    }
}
