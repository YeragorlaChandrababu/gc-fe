package com.gullycricket.app.offline

import android.content.Context
import com.gullycricket.app.Diagnostics
import com.gullycricket.app.Area
import com.gullycricket.app.Outcome
import androidx.work.*
import com.gullycricket.app.serverOrigin
import com.gullycricket.app.data.ApiClient
import com.gullycricket.app.data.ApiError
import com.gullycricket.app.data.AccountChanged
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

class ScoringSync private constructor(context:Context) {
    private val app=context.applicationContext
    private val api=ApiClient.shared(app)
    private val database=ScoringDatabase.get(app)
    private val dao=database.journal()
    fun changes()=database.invalidationTracker.createFlow("match_snapshots","delivery_journal")
    private val entryMutex=Mutex()
    private suspend fun <T> exclusive(action:suspend ()->T):T=mutex.withLock{entryMutex.withLock{action()}}
    private val mutex=Mutex()
    private val origin=serverOrigin(app)
    private fun path(org:String,match:String)="organizations/"+UUID.fromString(org)+"/matches/"+UUID.fromString(match)
    suspend fun snapshots(account:String):List<MatchSnapshot> = dao.snapshots(origin,account)
    suspend fun hasPending(account:String):Boolean=dao.pendingMatches(origin,account).isNotEmpty()
    suspend fun local(account:String,match:String):LocalScore?=dao.local(origin,account,match)
    suspend fun prepare(account:String,org:String,match:String,reason:String?=null):JSONObject=exclusive {
        val p=path(org,match)
        val existing=dao.snapshot(origin,account,match)
        val queue=dao.pending(origin,account,match)
        val lease=JSONObject(api.forAccount(account,p+"/scoring-device")).optJSONObject("lease")
        if(queue.isNotEmpty()){
            // Retry the original batch before comparing revisions: the server may have committed before the reply was lost.
            if(lease?.optBoolean("currentDevice")!=true || lease.getLong("generation")!=existing?.generation){
                dao.block(origin,account,match);Diagnostics.record(Area.SYNC,Outcome.BLOCKED)
                throw JournalConflict("Device changed; pending events retained")
            }
            return@exclusive lease
        }
        val card=JSONObject(api.forAccount(account,p+"/scorecard"))
        if(lease!=null && !lease.optBoolean("currentDevice") && reason.isNullOrBlank())return@exclusive lease
        val acquired=if(lease?.optBoolean("currentDevice")==true)lease else JSONObject(api.forAccount(account,p+"/scoring-device","POST",
            JSONObject().put("expectedRevision",card.getLong("revision")).put("expectedGeneration",lease?.getLong("generation")?:0L).put("handoverReason",reason?:JSONObject.NULL)))
        val fresh=JSONObject(api.forAccount(account,p+"/scorecard"))
        require(fresh.getLong("revision")>=acquired.getLong("matchRevision"))
        dao.install(MatchSnapshot(origin,account,match,org,fresh.getLong("revision"),acquired.getLong("generation"),fresh.toString()))
        acquired
    }
    suspend fun enqueue(account:String,match:String,delivery:Delivery)=entryMutex.withLock{
        dao.recordLocal(origin,account,match,delivery)
        schedule()
    }
    suspend fun sync(account:String,match:String):Boolean=mutex.withLock{
        val snapshot=dao.snapshot(origin,account,match)?:return@withLock true
        if(snapshot.blocked)return@withLock false
        val p=path(snapshot.organizationId,match)
        while(true){
            val pending=dao.pending(origin,account,match).take(100)
            if(pending.isEmpty())break
            try {
                val lease=JSONObject(api.forAccount(account,p+"/scoring-device")).optJSONObject("lease")
                if(lease?.optBoolean("currentDevice")!=true || lease.getLong("generation")!=snapshot.generation){
                    dao.block(origin,account,match);Diagnostics.record(Area.SYNC,Outcome.BLOCKED);return@withLock false
                }
                val body=JSONObject().put("deliveries",JSONArray(pending.map{JSONObject(it.body)}))
                val response=JSONObject(api.forAccount(account,p+"/events/batch","POST",body))
                val a=response.getJSONArray("acknowledged")
                val acks=(0 until a.length()).map{i->val row=a.getJSONObject(i);DeliveryAck(row.getString("eventId"),row.getLong("acceptedRevision"))}
                val card=response.getJSONObject("scorecard")
                if(acks.size!=pending.size || !receiptFits(pending,acks,card.getLong("revision"))){
                    dao.block(origin,account,match)
                    Diagnostics.record(Area.SYNC,Outcome.BLOCKED)
                    return@withLock false
                }
                if(!dao.acknowledge(origin,account,match,acks,snapshot.copy(revision=card.getLong("revision"),scorecard=card.toString()))){
                    Diagnostics.record(Area.SYNC,Outcome.BLOCKED)
                    return@withLock false
                }
                Diagnostics.record(Area.SYNC,Outcome.ACKNOWLEDGED)
            }catch(e:ApiError){
                if(e.status in setOf(400,403,404,409,413,422)){dao.block(origin,account,match);Diagnostics.record(Area.SYNC,Outcome.BLOCKED,e.status,code=e.code);return@withLock false}
                throw e
            }
        }
        true
    }
    suspend fun reconcile(account:String,match:String):String=exclusive{
        val saved=dao.snapshot(origin,account,match)?:throw JournalConflict("Missing saved match")
        val queue=dao.pending(origin,account,match)
        if(queue.isEmpty())return@exclusive "No pending deliveries; refresh device authorization."
        val p=path(saved.organizationId,match)
        val lease=JSONObject(api.forAccount(account,p+"/scoring-device")).optJSONObject("lease")
        val owns=lease?.optBoolean("currentDevice")==true
        val accepted=mutableListOf<DeliveryAck>()
        var after=queue.first().expectedRevision
        var index=0
        while(index<queue.size){
            val events=JSONArray(api.forAccount(account,p+"/events?after=$after&limit=100"))
            if(events.length()==0)break
            var mismatch=false
            for(i in 0 until events.length()){
                if(index>=queue.size)break
                val remote=events.getJSONObject(i);val row=queue[index];val body=JSONObject(row.body)
                val request=remote.optJSONObject("request")
                val exact=runCatching{
                    remote.getString("kind")=="DELIVERY" && remote.getString("eventId")==row.eventId &&
                    remote.getLong("revision")==row.expectedRevision+1 && request!=null &&
                    request.getString("eventId")==row.eventId && request.getLong("expectedRevision")==row.expectedRevision &&
                    decodeDelivery(request.getJSONObject("delivery"))==decodeDelivery(body.getJSONObject("delivery"))
                }.getOrDefault(false)
                if(!exact){mismatch=true;break}
                after=remote.getLong("revision");accepted.add(DeliveryAck(row.eventId,after));index++
            }
            if(mismatch || events.length()<100)break
        }
        val card=JSONObject(api.forAccount(account,p+"/scorecard"))
        val generation=lease?.getLong("generation")?:saved.generation
        val server=saved.copy(revision=card.getLong("revision"),generation=generation,scorecard=card.toString())
        val safe=dao.reconcile(origin,account,match,accepted,server,owns)
        val remaining=dao.pending(origin,account,match).size
        when{
            remaining==0->"All original deliveries verified on server. Refresh authorization before scoring."
            safe->"Server history matches; $remaining pending deliveries can be retried."
            else->"Conflict remains: ${accepted.size} matching events found; original journal retained. Review with match officials."
        }
    }
    // Innings transitions and undo must be online, with no pending delivery events.
    suspend fun command(account:String,org:String,match:String,suffix:String,body:JSONObject):JSONObject=exclusive {
        require(suffix in setOf("innings/start","events/undo"))
        val local=dao.local(origin,account,match)?:throw JournalConflict("Authorize this device first")
        if(local.pending.isNotEmpty() || local.snapshot.blocked)throw JournalConflict("Synchronize pending deliveries first")
        val p=path(org,match)
        val lease=JSONObject(api.forAccount(account,p+"/scoring-device")).optJSONObject("lease")
        if(lease?.optBoolean("currentDevice")!=true || lease.getLong("generation")!=local.snapshot.generation)throw JournalConflict("Device authorization changed")
        val request=JSONObject(body.toString()).put("eventId",UUID.randomUUID().toString()).put("expectedRevision",local.snapshot.revision)
        val card=JSONObject(api.forAccount(account,p+"/"+suffix,"POST",request)).getJSONObject("scorecard")
        dao.install(local.snapshot.copy(revision=card.getLong("revision"),scorecard=card.toString()))
        card
    }
    suspend fun syncAccount():Boolean {
        if(!api.hasSession())return true
        val account=JSONObject(api.authorized("users/me/profile")).getString("id")
        var ok=true
        for(match in dao.pendingMatches(origin,account)){if(!sync(account,match))ok=false}
        return ok
    }
    fun schedule(){
        val request=OneTimeWorkRequestBuilder<ScoreSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,15,TimeUnit.SECONDS).build()
        WorkManager.getInstance(app).enqueueUniqueWork("gc-score-sync",ExistingWorkPolicy.APPEND_OR_REPLACE,request)
    }
    fun periodic(){
        val request=PeriodicWorkRequestBuilder<ScoreSyncWorker>(15,TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(app).enqueueUniquePeriodicWork("gc-score-recovery",ExistingPeriodicWorkPolicy.KEEP,request)
    }
    companion object{
        @Volatile private var instance:ScoringSync?=null
        fun get(context:Context):ScoringSync=instance?:synchronized(this){instance?:ScoringSync(context).also{instance=it}}
    }
}
class ScoreSyncWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    override suspend fun doWork():Result=try{
        ScoringSync.get(applicationContext).syncAccount()
        // Conflict is retained in Room; do not retry a rejected batch automatically.
        Result.success()
    }catch(e:CancellationException){throw e}
    catch(_:AccountChanged){Result.success()}
    catch(e:ApiError){if(e.status==401)Result.success() else {Diagnostics.record(Area.SYNC,Outcome.RETRY,e.status);Result.retry()}}
    catch(e:Exception){Diagnostics.failure(Area.SYNC,e);Result.retry()}
}
