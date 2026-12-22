package com.gullycricket.app.offline

import androidx.room.Room
import com.gullycricket.app.ClubStore
import com.gullycricket.app.shouldSend
import com.gullycricket.app.sendDirectoryEdit
import com.gullycricket.app.data.ApiError
import com.gullycricket.app.Workspace
import com.gullycricket.app.Organization
import com.gullycricket.app.mergeClubMatch
import com.gullycricket.app.data.ApiClient
import com.gullycricket.app.data.SessionStore
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.json.JSONArray
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ScoringJournalTest{
    @Test fun publicResultPersistsAcrossSparseRefreshAndRespectsCorrections(){
        val sparse=JSONObject("""{"id":"m","home":"Ravi","away":"Suri","status":"COMPLETED","revision":9}""")
        val full=JSONObject(sparse.toString()).put("homeScore","49/0 (2.0)").put("awayScore","35/0 (2.0)")
            .put("result",JSONObject().put("winner","Ravi").put("margin",14)).put("breakdown","private")
        val page=com.gullycricket.app.data.PublicPage(origin,"matches?status=RESULTS",JSONArray().put(sparse).toString(),"tag",1L)
        val repaired=com.gullycricket.app.mergePublicScores(page,listOf(full))
        val row=JSONArray(repaired.body).getJSONObject(0)
        assertEquals("49/0 (2.0)",row.getString("homeScore"))
        assertEquals("35/0 (2.0)",row.getString("awayScore"))
        assertEquals(14,row.getJSONObject("result").getInt("margin"))
        assertFalse(row.has("breakdown"))
        assertEquals(repaired,com.gullycricket.app.mergePublicScores(page,listOf(row)))
        val corrected=page.copy(body=JSONArray().put(sparse.put("revision",10)).toString())
        assertEquals(corrected,com.gullycricket.app.mergePublicScores(corrected,listOf(row)))
    }

    @Test fun acknowledgedEditsPreservePhotosAndRejectConcurrentFieldChanges(){
        val original=JSONObject("""{"id":"p","display_name":"Ravi","photo_version":"v1"}""")
        val command=JSONObject().put("target","p").put("body",JSONObject().put("displayName","Ravi Kumar"))
        val page=JSONArray().put(original).toString()
        val changed=JSONArray(requireNotNull(com.gullycricket.app.patchDirectoryPage(page,command))).getJSONObject(0)
        assertEquals("Ravi Kumar",changed.getString("display_name"))
        assertEquals("v1",changed.getString("photo_version"))
        assertFalse(com.gullycricket.app.sameDirectoryRecord(com.gullycricket.app.WorkspacePage.PLAYERS,original,changed))
        assertNull(com.gullycricket.app.patchDirectoryPage(page,command.put("target","other")))
    }

    @Test fun completedMatchRecoversByBattingTeamAndSurvivesSparseRefresh(){
        val row=JSONObject("""{"id":"m","home_team_id":"r","away_team_id":"s","revision":9,"status":"COMPLETED"}""")
        val card=JSONObject("""{"matchId":"m","revision":9,"status":"COMPLETED","innings":[
            {"battingTeam":"s","runs":35,"wickets":0,"legalBalls":12},
            {"battingTeam":"r","runs":49,"wickets":0,"legalBalls":12}],
            "result":{"winnerTeamId":"r","outcome":"WIN","margin":14,"marginUnit":"RUNS"}}""")
        val recovered=com.gullycricket.app.withClubScore(row,card)
        val merged=mergeClubMatch(row,recovered)
        assertEquals("49/0 (2.0)",merged.getString("home_score"))
        assertEquals("35/0 (2.0)",merged.getString("away_score"))
        assertEquals("r",merged.getString("winnerTeamId"))
        assertEquals(14,merged.getInt("margin"))
        assertFalse(com.gullycricket.app.withClubScore(row,card.put("revision",8)).has("outcome"))
    }

    @Test fun portraitSurvivesRestartWithoutClubOrNetworkAndStaysAccountScoped()=runBlocking{
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val storage=SessionStore(ctx,origin)
        val api=ApiClient(origin,storage)
        val other=UUID.randomUUID().toString()
        val bytes=ByteArray(700000){(it%221).toByte()}
        val first=ClubStore(ctx,api,origin)
        val id=first.queuePortrait(account,3,bytes)
        first.close()
        val reopened=ClubStore(ctx,api,origin)
        try{
            assertTrue(reopened.flush(account,4).isEmpty())
            assertEquals("portrait",reopened.pending(account).single().kind)
            assertArrayEquals(bytes,reopened.portraitPreview(account,id))
            assertNull(reopened.portraitPreview(other,id))
            assertTrue(runCatching{reopened.queuePortrait(account,3,null)}.exceptionOrNull() is JournalConflict)
            val deletion=reopened.queuePortrait(other,8,null)
            assertNull(reopened.portraitPreview(other,deletion))
            val sealedImage=storage.sealPortrait(account,id,byteArrayOf(1,2,3))
            assertTrue(runCatching{storage.openPortrait(other,id,sealedImage)}.isFailure)
        }finally{reopened.close()}
    }

    @Test fun pendingClubSelectionPhotoAndFixtureStayPrivateUntilUpgrade()=runBlocking{
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val api=ApiClient(origin,SessionStore(ctx,origin))
        val team=UUID.randomUUID().toString()
        val player=UUID.randomUUID().toString()
        val squad=UUID.randomUUID().toString()
        val row=JSONObject().put("player_id",player).put("display_name","Batter")
        val w=Workspace(Organization(org,"Club","OWNER","CLUB"),teamId=team,choices=listOf(row))
        val first=ClubStore(ctx,api,origin)
        first.enqueue(account,w,"selection",JSONObject().put("playerIds",JSONArray().put(player)),squad)
        first.enqueue(account,w,"photo",JSONObject().put("image","YWJj").put("type","PLAYER"),player)
        first.enqueue(account,w,"schedule",JSONObject().put("_scope",match),org)
        first.close()
        val reopened=ClubStore(ctx,api,origin)
        try{
            assertTrue(reopened.flush(account,3).isEmpty())
            val drafts=reopened.pending(account)
            assertEquals(player,drafts.single{it.kind=="selection"}.preview.single().getString("id"))
            assertEquals(match,drafts.single{it.kind=="schedule"}.team)
            assertEquals("YWJj",reopened.savedPhoto(account,player)?.getString("image"))
            assertNull(reopened.savedPhoto(UUID.randomUUID().toString(),player))
        }finally{reopened.close()}
    }

    @Test fun rosterExitSurvivesRestartAndBlocksCompetingJerseyChange()=runBlocking{
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val api=ApiClient(origin,SessionStore(ctx,origin))
        val team=UUID.randomUUID().toString()
        val membership=UUID.randomUUID().toString()
        val row=JSONObject().put("id",membership).put("player_id",UUID.randomUUID().toString())
        val w=Workspace(Organization(org,"Club","OWNER","CLUB"),com.gullycricket.app.WorkspacePage.ROSTER,rows=listOf(row),teamId=team)
        val first=ClubStore(ctx,api,origin)
        first.enqueue(account,w,"endRoster",JSONObject(),membership,title="End membership")
        first.close()
        val reopened=ClubStore(ctx,api,origin)
        try{
            assertTrue(reopened.flush(account,2).isEmpty())
            val draft=reopened.pending(account).single()
            assertEquals(team,draft.team)
            assertEquals(membership,draft.target)
            assertTrue(runCatching{reopened.enqueue(account,w,"jersey",JSONObject(),membership)}.exceptionOrNull() is JournalConflict)
        }finally{reopened.close()}
    }

    @Test fun pendingLineupSurvivesRestartAndWaitsForCompatibleServer()=runBlocking{
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val api=ApiClient(origin,SessionStore(ctx,origin))
        val w=Workspace(Organization(org,"Club","OWNER","CLUB"))
        val team=UUID.randomUUID().toString()
        val ids=List(3){UUID.randomUUID().toString()}
        val roster=ids.mapIndexed{i,id->JSONObject().put("player_id",id).put("display_name","Player $i")}
        val m=com.gullycricket.app.MatchWorkspace(lineupTeam=team,roster=roster)
        val body=JSONObject().put("playing",JSONArray(ids.take(2))).put("substitutes",JSONArray(ids.drop(2)))
            .put("captainId",ids.first()).put("viceCaptainId",ids[1])
        val first=ClubStore(ctx,api,origin)
        first.enqueue(account,w,"lineup",body,match,m,"Home")
        first.close()
        val reopened=ClubStore(ctx,api,origin)
        try{
            assertTrue(reopened.flush(account,1).isEmpty())
            val draft=reopened.pending(account).single()
            assertEquals(team,draft.team)
            assertEquals(match,draft.target)
            assertTrue(draft.preview[0].getBoolean("captain"))
            assertTrue(draft.preview[1].getBoolean("vice_captain"))
            assertEquals("SUBSTITUTE",draft.preview[2].getString("selection"))
            assertEquals("Player 2",draft.preview[2].getString("display_name"))
            assertTrue(runCatching{reopened.enqueue(account,w,"lineup",body,match,m)}.exceptionOrNull() is JournalConflict)
        }finally{reopened.close()}
    }

    @Test fun clubDraftSurvivesRestartAndIsScopedToItsAccount()=runBlocking{
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val api=ApiClient(origin,SessionStore(ctx,origin))
        val w=Workspace(Organization(org,"Club","OWNER","CLUB"))
        val first=ClubStore(ctx,api,origin)
        val key=first.enqueue(account,w,"players",JSONObject().put("displayName","New batter"),null)
        first.close()
        val reopened=ClubStore(ctx,api,origin)
        assertEquals(key,reopened.pending(account).single().id)
        assertTrue(reopened.pending(UUID.randomUUID().toString()).isEmpty())
        val player=reopened.overlay(account,w,emptyList()).single()
        assertEquals("New batter",player.getString("display_name"))
        assertTrue(player.getBoolean("localPending"))
        reopened.close()
    }
    @Test fun rejectedEditCanBeRetriedWithOriginalReceiptAfterRestart()=runBlocking{
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val api=ApiClient(origin,SessionStore(ctx,origin))
        val target=UUID.randomUUID().toString()
        val player=JSONObject().put("id",target).put("display_name","Old name")
        val w=Workspace(Organization(org,"Club","OWNER","CLUB"),rows=listOf(player))
        val first=ClubStore(ctx,api,origin)
        val key=first.enqueue(account,w,"players",JSONObject().put("displayName","New name"),target)
        first.writableDatabase.execSQL("UPDATE changes SET problem=? WHERE id=?",arrayOf("Record no longer available. Refresh the club.",key))
        first.close()
        val store=ClubStore(ctx,api,origin)
        try{
            val draft=store.pending(account).single()
            assertFalse(draft.shouldSend(5,null))
            assertFalse(draft.shouldSend(5,"different"))
            assertTrue(draft.shouldSend(5,key))
            val command=store.readableDatabase.rawQuery("SELECT body FROM changes WHERE id=?",arrayOf(key)).use{
                assertTrue(it.moveToFirst())
                JSONObject(it.getString(0))
            }
            assertEquals(key,command.getString("commandId"))
            assertEquals("Old name",command.getJSONObject("before").getString("display_name"))
            val paths=mutableListOf<String>()
            sendDirectoryEdit(command){route->
                paths.add(route)
                if(route=="directory-edits")throw ApiError(404)
                JSONObject().put("id",target).toString()
            }
            assertEquals(listOf("directory-edits","changes"),paths)
            paths.clear()
            val error=runCatching{sendDirectoryEdit(command){paths.add(it);throw ApiError(409)}}.exceptionOrNull()
            assertEquals(409,(error as ApiError).status)
            assertEquals(listOf("directory-edits"),paths)
            assertTrue(runCatching{sendDirectoryEdit(command){"""{"id":"wrong"}"""}}.isFailure)
        }finally{store.close()}
    }

    @Test fun equalRevisionCannotEraseResults(){
        val fresh=JSONObject().put("id",match).put("status","COMPLETED").put("revision",9)
        val old=JSONObject(fresh.toString()).put("winner","XI").put("home_score","40/2 (5.0)")
        val merged=mergeClubMatch(fresh,old)
        assertEquals("XI",merged.getString("winner"))
        assertEquals("40/2 (5.0)",merged.getString("home_score"))
        assertFalse(mergeClubMatch(fresh.put("revision",10),old).has("winner"))
    }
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

    @Test fun offlineChaseReplaysAcrossBatchBoundaries()=runBlocking {
        val dao=db.journal()
        val bat=List(2){UUID.randomUUID()}
        val bowl=List(2){UUID.randomUUID()}
        val figures="""{"runs":0,"balls":0,"fours":0,"sixes":0}"""
        val innings="""{"number":1,"battingTeam":"${UUID.randomUUID()}","bowlingTeam":"${UUID.randomUUID()}",
            "battingPlayers":["${bat[0]}","${bat[1]}"],"bowlingPlayers":["${bowl[0]}","${bowl[1]}"],
            "rules":{"overs":1,"teamSize":2,"maxBowlerOvers":1,"freeHitEnabled":true,"sixOut":true,"wideRun":false},
            "striker":"${bat[0]}","nonStriker":"${bat[1]}","runs":0,"wickets":0,"legalBalls":0,
            "wides":0,"noBalls":0,"byes":0,"legByes":0,"freeHit":false,"complete":false,
            "batting":{"${bat[0]}":$figures,"${bat[1]}":$figures},"bowling":{}}"""
        val card=JSONObject(snapshot(4).scorecard).put("status","IN_PROGRESS").put("innings",JSONArray("[$innings]"))
        dao.install(snapshot(4).copy(scorecard=card.toString()))
        assertTrue(runCatching{dao.queueCorrection(origin,account,match,3,"Wrong ball")}.exceptionOrNull() is JournalConflict)
        dao.queueCorrection(origin,account,match,4,"Wrong ball")
        val correction=requireNotNull(dao.local(origin,account,match))
        assertEquals("CORRECTION_PENDING",correction.status)
        assertTrue(runCatching{dao.recordLocal(origin,account,match,Delivery(bowl[0],runs=1))}.exceptionOrNull() is JournalConflict)
        dao.undoUnsent(origin,account,match,correction.pending.single().eventId)
        dao.recordLocal(origin,account,match,Delivery(bowl[0],dismissal=Dismissal.SIX_OUT,dismissed=bat[0]))
        dao.queueChase(origin,account,match,bowl[0],bowl[1])
        dao.recordLocal(origin,account,match,Delivery(bat[0],runs=1))
        val local=requireNotNull(dao.local(origin,account,match))
        assertEquals("AWAITING_RESULT_APPROVAL",local.status)
        assertEquals(1,local.innings?.target)
        assertEquals(listOf(4L,5L,6L),local.pending.map{it.expectedRevision})
        assertEquals(local.pending.first().eventId,dao.dispatch(origin,account,match,1).single().eventId)
        dao.undoUnsent(origin,account,match,local.pending.last().eventId)
        assertEquals("IN_PROGRESS",dao.local(origin,account,match)?.status)
        dao.undoUnsent(origin,account,match,local.pending[1].eventId)
        assertEquals("INNINGS_BREAK",dao.local(origin,account,match)?.status)
    }

    @Test fun runOutJournalFieldsSurviveReplay(){
        val d=Delivery(UUID.randomUUID(),runs=1,dismissal=Dismissal.RUN_OUT,dismissed=UUID.randomUUID(),
            nextBatter=UUID.randomUUID(),fielder=UUID.randomUUID(),crossed=true)
        assertEquals(d,decodeDelivery(JSONObject(d.encode().toString())))
        val legacy=d.encode()
        legacy.remove("fielder")
        legacy.remove("crossed")
        assertEquals(d.copy(fielder=null,crossed=false),decodeDelivery(legacy))
    }
}
