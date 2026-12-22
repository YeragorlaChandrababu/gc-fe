package com.gullycricket.app.offline

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject
import java.util.UUID

// All queries are isolated by server origin, account and match. No bearer secrets are stored.
@Entity(tableName="match_snapshots",primaryKeys=["origin","accountId","matchId"])
data class MatchSnapshot(val origin:String,val accountId:String,val matchId:String,val organizationId:String,
    val revision:Long,val generation:Long,val scorecard:String,val blocked:Boolean=false)

@Entity(tableName="delivery_journal",primaryKeys=["origin","accountId","matchId","eventId"],
    indices=[Index(value=["origin","accountId","matchId","expectedRevision"],unique=true)],
    foreignKeys=[ForeignKey(entity=MatchSnapshot::class,parentColumns=["origin","accountId","matchId"],
        childColumns=["origin","accountId","matchId"],onDelete=ForeignKey.RESTRICT)])
data class JournalDelivery(val origin:String,val accountId:String,val matchId:String,val eventId:String,
    val expectedRevision:Long,val generation:Long,val body:String,val createdAt:Long,val acknowledgedRevision:Long?=null,
    @ColumnInfo(defaultValue="1") val dispatched:Boolean=false)

@Entity(tableName="score_archive",primaryKeys=["origin","accountId","matchId","eventId"])
data class ArchivedScore(val origin:String,val accountId:String,val matchId:String,val eventId:String,
    val body:String,val generation:Long,val createdAt:Long,val archivedAt:Long,val reason:String)

data class DeliveryAck(val eventId:String,val acceptedRevision:Long)
class JournalConflict(message:String):IllegalStateException(message)

internal fun receiptFits(queue:List<JournalDelivery>,acks:List<DeliveryAck>,revision:Long):Boolean {
    if(acks.isEmpty() || acks.size>queue.size)return false
    if(acks.zip(queue).any{(ack,row)->ack.eventId!=row.eventId || ack.acceptedRevision!=row.expectedRevision+1})return false
    val last=acks.last().acceptedRevision
    return if(queue.size>acks.size)revision==last else revision>=last
}

@Dao
abstract class ScoringJournal {
    @Query("SELECT * FROM match_snapshots WHERE origin=:origin AND accountId=:account ORDER BY matchId")
    abstract suspend fun snapshots(origin:String,account:String):List<MatchSnapshot>
    @Query("SELECT DISTINCT matchId FROM delivery_journal WHERE origin=:origin AND accountId=:account AND acknowledgedRevision IS NULL")
    abstract suspend fun pendingMatches(origin:String,account:String):List<String>
    @Transaction
    open suspend fun local(origin:String,account:String,match:String):LocalScore? {
        val saved=snapshot(origin,account,match)?:return null
        return project(saved,pending(origin,account,match))
    }
    @Query("SELECT * FROM match_snapshots WHERE origin=:origin AND accountId=:account AND matchId=:match")
    abstract suspend fun snapshot(origin:String,account:String,match:String):MatchSnapshot?
    @Query("SELECT * FROM delivery_journal WHERE origin=:origin AND accountId=:account AND matchId=:match AND acknowledgedRevision IS NULL ORDER BY expectedRevision")
    abstract suspend fun pending(origin:String,account:String,match:String):List<JournalDelivery>
    @Query("SELECT * FROM delivery_journal WHERE origin=:origin AND accountId=:account AND matchId=:match ORDER BY expectedRevision")
    abstract fun observe(origin:String,account:String,match:String):Flow<List<JournalDelivery>>
    @Query("SELECT * FROM delivery_journal WHERE origin=:origin AND accountId=:account AND matchId=:match AND eventId=:event")
    abstract suspend fun event(origin:String,account:String,match:String,event:String):JournalDelivery?
    @Insert(onConflict=OnConflictStrategy.ABORT)
    protected abstract suspend fun insertSnapshot(snapshot:MatchSnapshot)
    @Update
    protected abstract suspend fun updateSnapshot(snapshot:MatchSnapshot):Int
    @Insert(onConflict=OnConflictStrategy.ABORT)
    protected abstract suspend fun insertDelivery(delivery:JournalDelivery)
    @Query("UPDATE delivery_journal SET acknowledgedRevision=:revision WHERE origin=:origin AND accountId=:account AND matchId=:match AND eventId=:event AND acknowledgedRevision IS NULL")
    protected abstract suspend fun markAcknowledged(origin:String,account:String,match:String,event:String,revision:Long):Int
    @Query("UPDATE match_snapshots SET blocked=1 WHERE origin=:origin AND accountId=:account AND matchId=:match")
    abstract suspend fun block(origin:String,account:String,match:String):Int

    @Insert
    protected abstract suspend fun archive(row:ArchivedScore)
    @Query("SELECT * FROM score_archive WHERE origin=:origin AND accountId=:account AND matchId=:match ORDER BY archivedAt DESC,createdAt DESC")
    abstract suspend fun archiveRows(origin:String,account:String,match:String):List<ArchivedScore>
    @Query("DELETE FROM delivery_journal WHERE origin=:origin AND accountId=:account AND matchId=:match AND eventId=:event AND acknowledgedRevision IS NULL")
    protected abstract suspend fun removePending(origin:String,account:String,match:String,event:String):Int
    @Query("UPDATE delivery_journal SET dispatched=1 WHERE origin=:origin AND accountId=:account AND matchId=:match AND eventId IN (:ids) AND acknowledgedRevision IS NULL")
    protected abstract suspend fun markSent(origin:String,account:String,match:String,ids:List<String>):Int

    private suspend fun moveToArchive(row:JournalDelivery,reason:String){
        archive(ArchivedScore(row.origin,row.accountId,row.matchId,row.eventId,row.body,row.generation,row.createdAt,System.currentTimeMillis(),reason))
        check(removePending(row.origin,row.accountId,row.matchId,row.eventId)==1)
    }
    @Transaction
    open suspend fun undoUnsent(origin:String,account:String,match:String,id:String){
        val saved=snapshot(origin,account,match)?:throw JournalConflict("Missing saved score")
        val last=pending(origin,account,match).lastOrNull()
        if(saved.blocked || last==null || last.eventId!=id || last.dispatched)
            throw JournalConflict("Score changed. Check sync before undoing.")
        moveToArchive(last,"Local undo")
    }
    @Transaction
    open suspend fun dispatch(origin:String,account:String,match:String,generation:Long):List<JournalDelivery>{
        val saved=snapshot(origin,account,match)?:throw JournalConflict("Missing saved score")
        if(saved.blocked || generation!=saved.generation)throw JournalConflict("Authorization changed")
        val queue=pending(origin,account,match).take(100)
        val balls=queue.takeWhile{JSONObject(it.body).has("delivery")}
        val batch=balls.ifEmpty{queue.take(1)}
        if(batch.isNotEmpty())check(markSent(origin,account,match,batch.map{it.eventId})==batch.size)
        return batch
    }
    @Transaction
    open suspend fun archiveConflict(server:MatchSnapshot,ids:List<String>){
        validateSnapshot(server)
        val saved=snapshot(server.origin,server.accountId,server.matchId)?:throw JournalConflict("Missing saved score")
        val queue=pending(server.origin,server.accountId,server.matchId)
        require(saved.blocked && server.blocked && saved.organizationId==server.organizationId)
        require(server.revision>saved.revision && server.generation>=saved.generation)
        if(ids.isEmpty() || queue.map{it.eventId}!=ids)throw JournalConflict("Review the updated queue first")
        queue.forEach{moveToArchive(it,"Server score accepted")}
        check(updateSnapshot(server)==1)
    }

    @Transaction
    open suspend fun install(server:MatchSnapshot):Boolean {
        validateSnapshot(server)
        require(!server.blocked)
        val existing=snapshot(server.origin,server.accountId,server.matchId)
        if(existing==null){insertSnapshot(server);return true}
        require(existing.organizationId==server.organizationId)
        if(server.revision<existing.revision || server.generation<existing.generation)return false
        val queue=pending(server.origin,server.accountId,server.matchId)
        if(queue.isNotEmpty()){
            if(existing.revision!=server.revision || existing.generation!=server.generation){
                updateSnapshot(existing.copy(blocked=true));return false
            }
            return !existing.blocked
        }
        updateSnapshot(server)
        return true
    }
    // Validate and append against one snapshot, even if a sync receipt arrives mid-entry.
    @Transaction
    open suspend fun queueCorrection(origin:String,account:String,match:String,revision:Long,reason:String){
        val local=local(origin,account,match)?:throw JournalConflict("Missing saved score")
        if(local.snapshot.blocked || local.pending.isNotEmpty() || local.snapshot.revision!=revision ||
            local.status !in setOf("IN_PROGRESS","INNINGS_BREAK","AWAITING_RESULT_APPROVAL"))
            throw JournalConflict("Score changed. Check the latest delivery first.")
        require(reason.isNotBlank() && reason.length<=500)
        val event=UUID.randomUUID().toString()
        val body=JSONObject().put("eventId",event).put("expectedRevision",revision).put("reason",reason.trim())
        insertDelivery(JournalDelivery(origin,account,match,event,revision,local.snapshot.generation,body.toString(),System.currentTimeMillis()))
    }
    @Transaction
    open suspend fun recordLocal(origin:String,account:String,match:String,delivery:Delivery) {
        val current=local(origin,account,match)?:throw JournalConflict("Authorize this device first")
        if(current.snapshot.blocked || current.status!="IN_PROGRESS")throw JournalConflict("Match not accepting deliveries")
        ScoringEngine.apply(requireNotNull(current.innings),delivery)
        enqueue(origin,account,match,UUID.randomUUID().toString(),delivery.encode().toString())
    }
    @Transaction
    open suspend fun queueChase(origin:String,account:String,match:String,striker:UUID,non:UUID){
        val current=local(origin,account,match)?:throw JournalConflict("Missing saved score")
        if(current.snapshot.blocked || current.status!="INNINGS_BREAK")throw JournalConflict("First innings must be complete")
        startChase(requireNotNull(current.innings),striker,non)
        val saved=current.snapshot
        val rev=saved.revision+current.pending.size
        val id=UUID.randomUUID().toString()
        val body=JSONObject().put("eventId",id).put("expectedRevision",rev)
            .put("striker",striker.toString()).put("nonStriker",non.toString())
        insertDelivery(JournalDelivery(origin,account,match,id,rev,saved.generation,body.toString(),System.currentTimeMillis()))
    }
    @Transaction
    open suspend fun enqueue(origin:String,account:String,match:String,eventId:String,deliveryJson:String):JournalDelivery {
        require(UUID.fromString(eventId).toString()==eventId)
        val saved=snapshot(origin,account,match)?:throw JournalConflict("Restore match before scoring")
        val delivery=JSONObject(deliveryJson)
        val duplicate=event(origin,account,match,eventId)
        if(duplicate!=null){
            // Preserve original bytes for network retries; mismatched input is never reinterpreted.
            if(JSONObject(duplicate.body).getJSONObject("delivery").toString()!=delivery.toString())throw JournalConflict("Event ID already used")
            return duplicate
        }
        if(saved.blocked)throw JournalConflict("Resolve synchronization conflict first")
        val queue=pending(origin,account,match)
        if(queue.size>=10000)throw JournalConflict("Pending queue limit reached; synchronize first")
        val revision=queue.lastOrNull()?.expectedRevision?.plus(1)?:saved.revision
        val body=JSONObject().put("eventId",eventId).put("expectedRevision",revision).put("delivery",delivery).toString()
        val row=JournalDelivery(origin,account,match,eventId,revision,saved.generation,body,System.currentTimeMillis())
        insertDelivery(row)
        return row
    }
    @Transaction
    open suspend fun acknowledge(origin:String,account:String,match:String,acks:List<DeliveryAck>,server:MatchSnapshot):Boolean {
        validateSnapshot(server)
        require(server.origin==origin && server.accountId==account && server.matchId==match)
        val saved=snapshot(origin,account,match)?:throw JournalConflict("Missing snapshot")
        require(saved.organizationId==server.organizationId && acks.size in 1..100)
        if(saved.blocked || server.generation!=saved.generation || server.revision<saved.revision){updateSnapshot(saved.copy(blocked=true));return false}
        val queue=pending(origin,account,match)
        // Validate the entire acknowledgment before modifying any journal row.
        if(!receiptFits(queue,acks,server.revision)){
            // Keep the original base AND all rows when a tail cannot follow the server history.
            updateSnapshot(saved.copy(blocked=true));return false
        }
        acks.forEach{check(markAcknowledged(origin,account,match,it.eventId,it.acceptedRevision)==1)}
        updateSnapshot(server.copy(blocked=false))
        return true
    }
    // Call only with a server-verified prefix, while the sync coordinator owns its mutex.
    @Transaction
    open suspend fun reconcile(origin:String,account:String,match:String,acks:List<DeliveryAck>,server:MatchSnapshot,ownsLease:Boolean):Boolean {
        validateSnapshot(server)
        require(server.origin==origin && server.accountId==account && server.matchId==match)
        val saved=snapshot(origin,account,match)?:throw JournalConflict("Missing local snapshot")
        require(saved.organizationId==server.organizationId && server.revision>=saved.revision)
        val queue=pending(origin,account,match)
        require(acks.size<=queue.size && acks.zip(queue).all{(a,r)->a.eventId==r.eventId && a.acceptedRevision==r.expectedRevision+1})
        require(acks.isEmpty() || server.revision>=acks.last().acceptedRevision)
        val remaining=queue.drop(acks.size)
        val sameBase=remaining.isEmpty() || server.revision==remaining.first().expectedRevision
        val safe=ownsLease && server.generation==saved.generation && sameBase
        // Retain the last base projection if divergent commands remain. Never replay them on top of a different history.
        if(remaining.isNotEmpty() && !sameBase) {
            // Keep the entire original projection available for human review; no partial marks on divergence.
            updateSnapshot(saved.copy(blocked=true))
        }else {
            acks.forEach{check(markAcknowledged(origin,account,match,it.eventId,it.acceptedRevision)==1)}
            updateSnapshot(server.copy(blocked=!safe))
        }
        return safe
    }
    private fun validateSnapshot(s:MatchSnapshot){
        require(s.origin.startsWith("https://") && s.revision>=0 && s.generation>0)
        UUID.fromString(s.accountId);UUID.fromString(s.matchId);UUID.fromString(s.organizationId)
        val card=JSONObject(s.scorecard)
        require(card.getString("matchId")==s.matchId && card.getLong("revision")==s.revision)
    }
}
@Database(entities=[MatchSnapshot::class,JournalDelivery::class,ArchivedScore::class],version=2,exportSchema=true)
abstract class ScoringDatabase:RoomDatabase(){
    abstract fun journal():ScoringJournal
    companion object{
        // Rows from older builds may have reached the server even without a receipt.
        internal val MIGRATION_1_2=object:androidx.room.migration.Migration(1,2){
            override fun migrate(db:androidx.sqlite.db.SupportSQLiteDatabase){
                db.execSQL("ALTER TABLE delivery_journal ADD COLUMN dispatched INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE TABLE score_archive (origin TEXT NOT NULL, accountId TEXT NOT NULL, matchId TEXT NOT NULL, eventId TEXT NOT NULL, body TEXT NOT NULL, generation INTEGER NOT NULL, createdAt INTEGER NOT NULL, archivedAt INTEGER NOT NULL, reason TEXT NOT NULL, PRIMARY KEY(origin,accountId,matchId,eventId))")
            }
        }
        @Volatile private var instance:ScoringDatabase?=null
        fun get(context:Context):ScoringDatabase=instance?:synchronized(this){
            instance?:Room.databaseBuilder(context.applicationContext,ScoringDatabase::class.java,"gc-scoring.db")
                .addMigrations(MIGRATION_1_2).build().also{instance=it}
        }
    }
}
