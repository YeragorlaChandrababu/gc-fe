package com.gullycricket.app.offline

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ScoringJournalTest{
    private lateinit var db:ScoringDatabase
    private val origin="https://example.test"
    private val account=UUID.randomUUID().toString()
    private val match=UUID.randomUUID().toString()
    private val org=UUID.randomUUID().toString()
    private fun snapshot(rev:Long,generation:Long=1)=MatchSnapshot(origin,account,match,org,rev,generation,
        JSONObject().put("matchId",match).put("revision",rev).toString())
    private fun delivery()=JSONObject().put("runs",1).toString()
    @Before fun setup(){db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,ScoringDatabase::class.java).build()}
    @After fun close(){db.close()}
    @Test fun stableRetryAndExactAcknowledgment()=runBlocking {
        val dao=db.journal();assertTrue(dao.install(snapshot(4)))
        val id=UUID.randomUUID().toString()
        val a=dao.enqueue(origin,account,match,id,delivery())
        assertEquals(a,dao.enqueue(origin,account,match,id,delivery()))
        val b=dao.enqueue(origin,account,match,UUID.randomUUID().toString(),delivery())
        assertEquals(5L,b.expectedRevision)
        assertTrue(dao.acknowledge(origin,account,match,listOf(DeliveryAck(id,5)),snapshot(5)))
        assertEquals(listOf(b),dao.pending(origin,account,match))
        assertEquals(5L,dao.event(origin,account,match,id)?.acknowledgedRevision)
        assertTrue(dao.pending(origin,UUID.randomUUID().toString(),match).isEmpty())
    }
    @Test fun conflictPreservesOriginalQueue()=runBlocking {
        val dao=db.journal();dao.install(snapshot(4))
        val a=dao.enqueue(origin,account,match,UUID.randomUUID().toString(),delivery())
        assertFalse(dao.install(snapshot(5,2)))
        assertTrue(dao.snapshot(origin,account,match)!!.blocked)
        assertEquals(listOf(a),dao.pending(origin,account,match))
        assertTrue(runCatching{dao.enqueue(origin,account,match,UUID.randomUUID().toString(),delivery())}.isFailure)
    }
    @Test fun badAcknowledgmentDoesNotDeletePending()=runBlocking {
        val dao=db.journal();dao.install(snapshot(4))
        val a=dao.enqueue(origin,account,match,UUID.randomUUID().toString(),delivery())
        assertFalse(dao.acknowledge(origin,account,match,listOf(DeliveryAck(a.eventId,9)),snapshot(9)))
        assertEquals(listOf(a),dao.pending(origin,account,match))
    }
    @Test fun serverAdvanceDuringUploadPreservesOriginalBaseAndNewBall()=runBlocking {
        val dao=db.journal()
        dao.install(snapshot(4))
        val first=dao.enqueue(origin,account,match,UUID.randomUUID().toString(),delivery())
        val next=dao.enqueue(origin,account,match,UUID.randomUUID().toString(),delivery())
        val receipt=listOf(DeliveryAck(first.eventId,5))
        assertFalse(dao.acknowledge(origin,account,match,receipt,snapshot(6)))
        assertEquals(snapshot(4).copy(blocked=true),dao.snapshot(origin,account,match))
        assertEquals(listOf(first,next),dao.pending(origin,account,match))
        assertFalse(dao.acknowledge(origin,account,match,receipt,snapshot(5)))
        assertTrue(dao.reconcile(origin,account,match,receipt,snapshot(5),true))
        assertEquals(listOf(next),dao.pending(origin,account,match))
    }

    @Test fun undoIsRestrictedToUndispatchedTail()=runBlocking {
        val dao=db.journal()
        dao.install(snapshot(4))
        val a=dao.enqueue(origin,account,match,UUID.randomUUID().toString(),delivery())
        val b=dao.enqueue(origin,account,match,UUID.randomUUID().toString(),delivery())
        assertTrue(runCatching{dao.undoUnsent(origin,account,match,a.eventId)}.isFailure)
        dao.undoUnsent(origin,account,match,b.eventId)
        assertEquals(b.body,dao.archiveRows(origin,account,match).single().body)
        assertEquals(a.eventId,dao.dispatch(origin,account,match,1).single().eventId)
        assertTrue(runCatching{dao.undoUnsent(origin,account,match,a.eventId)}.isFailure)
        assertTrue(dao.pending(origin,account,match).single().dispatched)
        assertEquals(5L,dao.enqueue(origin,account,match,UUID.randomUUID().toString(),delivery()).expectedRevision)
    }
    @Test fun divergentQueueCanOnlyBeArchivedAfterReview()=runBlocking {
        val dao=db.journal()
        dao.install(snapshot(4))
        val a=dao.enqueue(origin,account,match,UUID.randomUUID().toString(),delivery())
        val remote=snapshot(6,2).copy(blocked=true)
        assertTrue(runCatching{dao.archiveConflict(remote,listOf(a.eventId))}.isFailure)
        dao.block(origin,account,match)
        assertTrue(runCatching{dao.archiveConflict(remote,listOf("changed"))}.isFailure)
        dao.archiveConflict(remote,listOf(a.eventId))
        assertTrue(dao.pending(origin,account,match).isEmpty())
        assertEquals(a.body,dao.archiveRows(origin,account,match).single().body)
        assertEquals(remote,dao.snapshot(origin,account,match))
        assertTrue(dao.install(remote.copy(blocked=false)))
    }
}
