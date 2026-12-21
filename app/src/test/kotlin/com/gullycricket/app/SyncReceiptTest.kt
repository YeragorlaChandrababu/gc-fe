package com.gullycricket.app

import com.gullycricket.app.offline.*
import org.junit.Assert.*
import org.junit.Test

class SyncReceiptTest {
    private fun row(id:String,base:Long)=JournalDelivery("origin","account","match",id,base,1,"{}",0)
    private val queue=listOf(row("a",4),row("b",5))
    private val first=DeliveryAck("a",5)
    private val second=DeliveryAck("b",6)

    @Test fun newOfflineBallRequiresAnExactServerBase(){
        assertTrue(receiptFits(queue,listOf(first),5))
        assertFalse(receiptFits(queue,listOf(first),6))
        assertTrue(receiptFits(queue,listOf(first,second),7))
    }

    @Test fun staleReversedDuplicateAndEmptyReceiptsAreRejected(){
        assertFalse(receiptFits(queue,listOf(first,second),5))
        assertFalse(receiptFits(queue,listOf(second,first),6))
        assertFalse(receiptFits(queue,listOf(first,first),6))
        assertFalse(receiptFits(queue,emptyList(),6))
        assertFalse(receiptFits(queue,listOf(first.copy(acceptedRevision=4)),4))
    }

    @Test fun formatCapacityIsCheckedBeforeScheduling(){
        for(format in listOf("T20","ODI")){
            assertFalse(4 in teamSizes(format))
            assertTrue(5 in teamSizes(format))
        }
        for(format in listOf("CUSTOM","SHORT_PITCH","T5","T10"))assertTrue(2 in teamSizes(format))
    }
    @Test fun chaseSwapsSidesAndPreservesShortPitchRules(){
        val bat=List(2){java.util.UUID.randomUUID()}
        val bowl=List(2){java.util.UUID.randomUUID()}
        val first=ScoringEngine.start(1,java.util.UUID.randomUUID(),java.util.UUID.randomUUID(),
            bat.toSet(),bowl.toSet(),Rules(1,2,sixOut=true,wideRun=false),bat[0],bat[1])
        assertTrue(runCatching{startChase(first,bowl[0],bowl[1])}.isFailure)
        val end=ScoringEngine.apply(first,Delivery(bowl[0],dismissal=Dismissal.SIX_OUT,dismissed=bat[0]))
        val chase=startChase(end,bowl[0],bowl[1])
        assertEquals(first.rules,chase.rules)
        assertEquals(1,chase.target)
        assertEquals(first.bowlingTeam,chase.battingTeam)
        assertFalse(ScoringEngine.apply(chase,Delivery(bat[0],DeliveryType.WIDE,RunKind.WIDE)).complete)
        assertTrue(ScoringEngine.apply(chase,Delivery(bat[0],runs=1)).complete)
    }
}
