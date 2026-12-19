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
}
