package com.gullycricket.app

import org.junit.Assert.*
import org.junit.Test
import java.text.NumberFormat

class ScorecardMetricsTest {
    @Test fun publishedFiguresPreserveCaptainLabelsAndHideIdentifiers(){
        val keys=listOf("Charan (VC)","Suri (C)","Charan (VC)","00000000-0000-0000-0000-000000000000")
        assertTrue(publicFigureLabels(false,keys).isEmpty())
        assertEquals(mapOf("Charan (VC)" to "Charan (VC)","Suri (C)" to "Suri (C)"),publicFigureLabels(true,keys))
    }
    @Test fun tossAndScheduledStart(){
        assertNull(tossText("null","FIELD"))
        assertEquals("Reds won the toss and chose to field",tossText("Reds","FIELD"))
        assertEquals("Blues won the toss and chose to bat",tossText("Blues","BAT"))
        val now=java.time.Instant.parse("2026-12-21T08:00:00Z")
        assertEquals("Starts in 15 min",startLabel("2026-12-21T08:15:00Z",now))
        assertEquals("Awaiting start",startLabel(now.toString(),now))
    }
    @Test fun resultsHandleMarginsAndMissingWinners(){
        assertEquals("Lions won by 1 run",outcomeLabel("WIN","Lions",1,"RUNS"))
        assertEquals("Stars won by 5 wickets",outcomeLabel("WIN","Stars",5,"WICKETS"))
        assertEquals("Match tied",outcomeLabel("TIE",null,0,""))
        assertNull(outcomeLabel("WIN",null,0,""))
        assertEquals("Stars won",outcomeLabel("WIN","Stars",0,""))
    }
    @Test fun oversAreBallNotationAndRatesUseLegalBalls(){
        assertEquals("2.5",oversText(17))
        assertEquals("3.0",oversText(18))
        assertEquals("—",rateText(4,0))
        assertEquals(9.0,NumberFormat.getNumberInstance().parse(rateText(27,18))!!.toDouble(),0.001)
        assertEquals(150.0,NumberFormat.getNumberInstance().parse(rateText(9,6,100))!!.toDouble(),0.001)
    }
    @Test fun chaseUsesRemainingLegalDeliveries(){
        val chase=chaseProgress(100,73,42,10,false)!!
        assertEquals(27,chase.runsNeeded)
        assertEquals(18,chase.ballsRemaining)
        assertEquals(9.0,NumberFormat.getNumberInstance().parse(chase.requiredRate)!!.toDouble(),0.001)
        assertNull(chaseProgress(null,73,42,10,false))
        assertNull(chaseProgress(100,73,42,10,true))
        assertNull(chaseProgress(100,100,42,10,false))
        assertNull(chaseProgress(100,73,60,10,false))
        assertNull(chaseProgress(100,73,42,0,false))
    }
}
