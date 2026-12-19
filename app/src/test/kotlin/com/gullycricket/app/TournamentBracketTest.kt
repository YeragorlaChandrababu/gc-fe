package com.gullycricket.app

import org.junit.Assert.*
import org.junit.Test

class TournamentBracketTest {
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
