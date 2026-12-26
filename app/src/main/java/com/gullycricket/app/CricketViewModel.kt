package com.gullycricket.app

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gullycricket.app.data.*
import com.gullycricket.app.offline.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import org.json.JSONArray

data class Organization(val id:String,val name:String,val role:String,val kind:String,val description:String="")
data class Account(val name:String,val email:String,val username:String,val theme:String,val id:String,val bio:String,val sharing:Int=0)
data class CricketState(val drafts:List<ClubDraft> = emptyList(),val busy:Boolean=false,val refreshing:Boolean=false,val manual:Boolean=false,val offline:Boolean=false,val loadedLists:Set<String> = emptySet(),val saving:String?=null,val pendingTeams:Set<Boolean> = emptySet(),val syncingMatch:String?=null,val account:Account?=null,val restoring:Boolean=true,
    val message:String?=null,val error:String?=null,val matches:List<PublicMatch> = emptyList(),
    val filter:String="LIVE",val organizations:List<Organization> = emptyList(),val theme:String="SYSTEM",
    val detail:JSONObject?=null,val publicTournaments:List<JSONObject> = emptyList(),val workspace:Workspace?=null,val extras:AccountExtras=AccountExtras(),val matchWorkspace:MatchWorkspace=MatchWorkspace(),val recoverable:List<RecoverableMatch> = emptyList(),val offlineIdentity:Boolean=false,val tournamentWorkspace:TournamentWorkspace=TournamentWorkspace(),val publicTournamentDetail:JSONObject?=null,val insights:Insights?=null,val awards:AwardPanel?=null,val photo:PhotoPanel?=null)

class CricketViewModel(app:Application):AndroidViewModel(app) {
    private val prefs=app.getSharedPreferences("appearance",Context.MODE_PRIVATE)
    private val api=ApiClient.shared(app)
    private val scoring=ScoringSync.get(app)
    private val recovery=RecoveryStore(app)
    private val connectivity=app.getSystemService(ConnectivityManager::class.java)
    private fun connected()=connectivity?.getNetworkCapabilities(connectivity.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true
    private val mutable=MutableStateFlow(CricketState(theme=prefs.getString("deviceTheme",null)?:prefs.getString("theme","SYSTEM")?:"SYSTEM"))
    private val squadJobs=mutableMapOf<Boolean,kotlinx.coroutines.Job>()
    val state=mutable.asStateFlow()
    private val recentStats=android.util.LruCache<String,Pair<Long,Insights>>(16)
    private val previews=android.util.LruCache<String,android.graphics.Bitmap>(48)
    init {
        scoring.periodic()
        viewModelScope.launch {
            try {
                if(api.hasSession()) {
                    api.cachedProfile()?.let { cached ->
                        applyProfile(cached,true)
                        restoreClubs(cached.getString("id"))
                    }
                    if(connected()){
                        loadAccount()
                        loadOrganizations()
                    }else restoreOfflineIdentity()
                }
            }catch(e:Exception){
                if(e is CancellationException)throw e
                Diagnostics.failure(Area.REFRESH,e)
                if(e is ApiError && e.status==401 && !api.hasSession()){
                    clearPrivate()
                    mutable.update{it.copy(account=null,extras=AccountExtras(),offlineIdentity=false,recoverable=emptyList())}
                }else if(mutable.value.offlineIdentity)restoreOfflineIdentity()
                mutable.update{it.copy(error=describe(e))}
            }
            finally{mutable.update{it.copy(restoring=false)}}

        }
    }
    private fun describe(e:Exception):String=when(e) {
        is MissingClubPage->"This page hasn’t been saved yet. Open it once when connected."
        is IllegalArgumentException->e.message?.takeIf{it in setOf("Choose a JPEG or PNG image","Photo exceeds 5 MiB")} ?: "Check the submitted details."
        is InvalidDelivery->e.message?:"Invalid delivery."
        is JournalConflict->e.message?:"Scoring conflict."
        is ServerNotConfigured->"Connect to your server to continue."
        is PhotoUnavailable->"Couldn’t access photos. Please try again later."
        is ApiError->if(BuildConfig.DEBUG)e.feedbackText() else e.userMessage()
        is java.io.IOException->if(!BuildConfig.DEBUG)when(e){
            is AccountChanged->"Your account changed. Reopen this screen."
            is java.io.InterruptedIOException->"That took too long. Refresh before trying again."
            else->"Check your connection and try again."
        } else when(e){
        is java.net.UnknownHostException->"Server name unavailable. Check Tailscale and DNS."
        is javax.net.ssl.SSLException->"Secure connection failed. Check the server certificate and device clock."
        is java.io.InterruptedIOException->"Request timed out. Refresh to check for changes before retrying."
        is java.net.ConnectException->"Cannot reach the server. Check Tailscale and your connection."
        is AccountChanged->"The active account changed. Reopen this screen."
        else->"Unable to connect. Check your connection and try again."
        }
        is org.json.JSONException->if(BuildConfig.DEBUG)"Unexpected server response. Check Diagnostics and refresh." else "Couldn’t load the latest information. Try again."
        else->"Unable to complete the request. Check your connection and try again."
    }
    private var manualRequest=false
    private var activeKey:String?=null
    private val origin=serverOrigin(app)
    private val clubStore by lazy{ClubStore(getApplication<Application>(),api,origin)}
    private var lastFallback=0L
    private var supportsChanges=false
    fun serverSupport()=if(!supportsChanges)"Legacy server · Edits require an update" else "Club sync v"+changeVersion
    private var changeVersion=1
    private var serverHasPhoto=false
    private var syncingClubs=false
    private var lastClubRetry=0L
    private suspend fun clubRead(path:String,force:Boolean=false):String{
        val id=mutable.value.account?.id?:throw AccountChanged()
        val body=clubStore.read(id,path,connected(),force || (manualRequest && mutable.value.refreshing)){
            lastFallback=android.os.SystemClock.elapsedRealtime()
            mutable.update{it.copy(offline=true)}
        }
        if(mutable.value.account?.id!=id)throw AccountChanged()
        return body
    }
    private suspend fun updateDrafts(id:String){
        val queue=clubStore.pending(id)
        val before=mutable.value.drafts.firstOrNull{it.kind=="portrait"}
        val draft=queue.firstOrNull{it.kind=="portrait"}
        mutable.update{if(it.account?.id==id)it.copy(drafts=queue) else it}
        if(before!=draft && (before!=null || draft!=null))restorePortrait(id,draft)
    }
    private suspend fun restorePortrait(id:String,draft:ClubDraft?=mutable.value.drafts.firstOrNull{it.kind=="portrait"}){
        val pending=draft!=null && draft.problem.isEmpty()
        val revision=api.portraitRevision(id)
        val bytes=if(pending)clubStore.portraitPreview(id,requireNotNull(draft).id) else api.cachedPortrait(id)
        val checked=pending || bytes!=null || (revision>=0 && !serverHasPhoto)
        mutable.update{state->
            if(state.account?.id!=id)state else state.copy(
                extras=state.extras.copy(portrait=bytes,portraitChecked=checked),
                photo=state.photo?.let{panel->if(panel.path!="users/me/photo")panel else
                    panel.copy(bytes=bytes,expected=bytes!=null,loading=false,failed=false,revision=revision)})
        }
    }
    private suspend fun submitClub(w:Workspace,kind:String,body:JSONObject,target:String?=null,match:MatchWorkspace?=null,title:String?=null):String?{
        val account=mutable.value.account?.id?:throw AccountChanged()
        if(kind in managementEdits && connected() && changeVersion<6){
            loadAccount()
            if(changeVersion<6)throw JournalConflict("Update the server before saving this change.")
        }
        val key=clubStore.enqueue(account,w,kind,body,target,match,title)
        updateDrafts(account)
        val result=if(connected() && supportsChanges)clubStore.flush(account,changeVersion)[key] else null
        updateDrafts(account)
        clubCache.clear()
        recentStats.evictAll()
        if(result==null){
            val problem=mutable.value.drafts.find{it.id==key}?.problem
            mutable.update{it.copy(message=if(!problem.isNullOrBlank())problem else "Saved on device · Waiting to sync")}
        }
        return result
    }
    fun syncClubs(discard:String?=null,retryEdit:String?=null){
        val state=mutable.value
        val id=state.account?.id?:return
        if(syncingClubs || state.busy || state.restoring)return
        syncingClubs=true
        lastClubRetry=System.currentTimeMillis()
        viewModelScope.launch{
            try{
                if(retryEdit!=null && (!connected() || !supportsChanges)){
                    mutable.update{it.copy(message="Connect and refresh Account before retrying. Your edit is saved.")}
                    return@launch
                }
                if(discard!=null)clubStore.discardRejected(id,discard)
                if(connected() && supportsChanges){
                    val saved=clubStore.flush(id,changeVersion,retryEdit)
                    if(saved.isNotEmpty() && mutable.value.account?.id==id){
                        mutable.update{it.copy(message=if(retryEdit!=null)"Edit saved successfully." else "Changes synced · "+saved.size)}
                        clubCache.clear()
                        recentStats.evictAll()
                    }
                }
                updateDrafts(id)
                if(state.drafts.any{it.kind=="clubEdit"} && connected() && mutable.value.account?.id==id)loadOrganizations()
                if(retryEdit!=null && mutable.value.account?.id==id){
                    mutable.value.drafts.firstOrNull{it.id==retryEdit}?.let{draft->
                        mutable.update{it.copy(message="Edit still saved locally. "+draft.problem)}
                    }
                }
                if(state.drafts.any{it.kind=="portrait" && it.id==discard} && connected()){
                    loadAccount()
                    loadPortrait(false)
                }
                if(state.drafts.isNotEmpty() && state.drafts.all{it.kind=="portrait"})return@launch
                val now=mutable.value
                val w=now.workspace
                val match=now.matchWorkspace
                val tournament=now.tournamentWorkspace.detail
                if(now.account?.id==id && w!=null && !now.busy && !now.refreshing){
                    clubCache.clear()
                    when{
                        match.detail!=null && !match.scoringOpen && !match.recovered && match.lineupTeam==null &&
                            state.drafts.any{it.kind in setOf("lineup","reschedule","editMatch") && it.target==match.detail.optString("id")} ->
                            browse("lineup-sync",quiet=true){loadMatchDetail(w,match.detail.getString("id"))}
                        tournament!=null && state.drafts.any{it.kind=="reschedule" || (it.kind=="entry" || it.kind in tournamentChanges) && it.target==tournament.optString("id")} ->
                            browse("entry-sync",quiet=true){loadTournament(w,tournament.getString("id"))}
                        match.detail==null && tournament==null ->browse(workspacePath(w),quiet=true){loadWorkspace(w)}
                    }
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){Diagnostics.failure(Area.ACTION,e)}
            finally{syncingClubs=false}
        }
    }

    private val pages by lazy { BrowseDatabase.get(app).pages() }
    private val scores=android.util.LruCache<String,Pair<PublicPage,JSONObject>>(12)
    private val reports=android.util.LruCache<String,JSONObject>(4)
    private val recoveringScores=mutableSetOf<String>()
    private val scoreAttempts=android.util.LruCache<String,Long>(128)
    private suspend fun recoverOnce(key:String,block:suspend ()->Unit){
        if(!connected() || key in recoveringScores)return
        val now=android.os.SystemClock.elapsedRealtime()
        if(scoreAttempts.get(key)?.let{now-it<30000}==true)return
        recoveringScores.add(key)
        try{
            delay(180)
            block()
            scoreAttempts.put(key,now)
        }catch(e:CancellationException){throw e}
        catch(e:Exception){Diagnostics.failure(Area.REFRESH,e);scoreAttempts.put(key,now)}
        finally{recoveringScores.remove(key)}
    }
    suspend fun recoverPublicScore(row:PublicMatch){
        val id=safeId(row.id)
        recoverOnce("public/$id/"+row.revision){
            val cached=scores.get("matches/$id/scorecard?full=true")?.second
            if(cached!=null && row.status in setOf("COMPLETED","CORRECTED_FINALIZED") &&
                cached.getJSONObject("match").optLong("revision")==row.revision){
                rememberPublicScore(cached.getJSONObject("match"))
            }else readScore(id)
        }
    }
    private suspend fun rememberPublicScore(match:JSONObject){
        val key=mutable.value.filter
        val page=publicLists[key]?:return
        val repaired=mergePublicScores(page,listOf(match))
        if(repaired==page)return
        displayList(key,repaired)
        try{pages.save(repaired)}
        catch(e:CancellationException){throw e}
        catch(e:Exception){Diagnostics.failure(Area.API,e)}
    }
    suspend fun recoverClubScore(w:Workspace,row:JSONObject){
        val account=mutable.value.account?.id?:return
        val id=safeId(row.getString("id"))
        val base=orgBase(w)+"/matches"
        recoverOnce(account+base+id+row.optLong("revision")){
            val card=JSONObject(clubRead("$base/$id/scorecard"))
            val now=mutable.value
            if(now.account?.id!=account || now.workspace?.org?.id!=w.org.id)return@recoverOnce
            val m=now.matchWorkspace
            val pos=m.matches.indexOfFirst{it.optString("id")==id}
            if(pos<0)return@recoverOnce
            val updated=withClubScore(m.matches[pos],card)
            val next=m.copy(matches=m.matches.toMutableList().apply{set(pos,updated)})
            mutable.update{it.copy(matchWorkspace=next)}
            val key=workspacePath(w)
            clubCache[key]?.let{clubCache[key]=it.copy(matches=it.matches?.copy(matches=next.matches))}
            clubStore.rememberMatch(account,base+"?limit=50&offset="+(pos/50*50),updated)
        }
    }
    private suspend fun readScore(id:String):JSONObject{
        val path="matches/$id/scorecard?full=true"
        val prior=scores.get(path)
        val page=try{api.publicPage(path,prior?.first)}catch(e:ApiError){
            if(e.status in setOf(403,404))scores.remove(path)
            throw e
        }
        if(prior!=null && prior.first.body==page.body){
            val newer=scores.get(path)
            if(newer!=null && newer.second.getJSONObject("match").optLong("revision")>prior.second.getJSONObject("match").optLong("revision"))return newer.second
            scores.put(path,page to prior.second)
            if(mutable.value.matches.none{it.id==id && (it.homeScore.isNullOrBlank() || it.awayScore.isNullOrBlank() || it.result==null)})return prior.second
        }
        val card=withContext(Dispatchers.Default){JSONObject(page.body)}
        val match=card.getJSONObject("match")
        for(side in listOf("home","away")){
            val inn=card.reportRows("innings").lastOrNull{it.optString("battingTeam")==match.optString(side)}
            if(inn!=null)match.put(side+"Score","${inn.optInt("runs")}/${inn.optInt("wickets")} ("+oversText(inn.optInt("legalBalls"))+")")
        }
        card.optJSONObject("result")?.let{match.put("result",it)}
        require(match.getString("id")==id)
        val current=scores.get(path)?.second
        if(current!=null && current.getJSONObject("match").optLong("revision")>match.optLong("revision"))return current
        scores.put(path,page to card)
        val row=parseMatches(JSONArray().put(match).toString()).single()
        mutable.update{s->
            val old=s.matches.firstOrNull{it.id==id}
            if(old==null || old.revision>row.revision)s
            else {
                val group=when(row.status){
                    "SCHEDULED","READY","TOSS_COMPLETED"->"UPCOMING"
                    "COMPLETED","CORRECTED_FINALIZED"->"RESULTS"
                    else->"LIVE"
                }
                if(group!=s.filter){
                    publicLists.clear()
                    s.copy(matches=s.matches.filterNot{it.id==id})
                }else s.copy(matches=s.matches.map{if(it.id==id)row else it})
            }
        }
        rememberPublicScore(match)
        return card
    }
    private val publicLists=mutableMapOf<String,PublicPage>()
    private val loadedAt=mutableMapOf<String,Long>()
    private val clubCache=linkedMapOf<String,ClubPage>()
    private data class ClubPage(val workspace:Workspace,val matches:MatchWorkspace?,val events:TournamentWorkspace?,val time:Long)
    val showCommunityRules=androidx.compose.runtime.mutableStateOf(false)
    private var deferredContent:(suspend ()->Unit)?=null
    private var contentOwner:String?=null
    private var contentKey:String?=null
    private fun termsKey(id:String)="community.v1."+origin+"."+id
    private fun content(key:String?=null,action:suspend ()->Unit){
        val state=mutable.value
        val id=state.account?.id?:return
        if(state.busy || state.restoring || showCommunityRules.value)return
        if(key!="photoUpload" || prefs.getBoolean(termsKey(id),false)){execute(false,action,key);return}
        cancelRefresh()
        contentOwner=id
        contentKey=key
        deferredContent=action
        showCommunityRules.value=true
    }
    fun dismissRules(){
        deferredContent=null
        contentOwner=null
        contentKey=null
        showCommunityRules.value=false
    }
    fun acceptRules(){
        val id=contentOwner?:return
        val action=deferredContent?:return
        val key=contentKey
        dismissRules()
        if(mutable.value.account?.id!=id)return
        execute(false,{
            if(supportsChanges)api.forAccount(id,"users/me/terms","POST",JSONObject().put("revision",1))
            prefs.edit().putBoolean(termsKey(id),true).apply()
            if(mutable.value.account?.id==id)action()
        },key)
    }

    private fun clearPrivate(){
        dismissRules()
        reports.evictAll()
        previews.evictAll()
        recentStats.evictAll()
        cancelSquads()
        clubCache.clear()
        loadedAt.clear()
    }
    private fun browse(key:String,manual:Boolean=false,quiet:Boolean=false,block:suspend ()->Unit){
        if(mutable.value.refreshing && activeKey==key)return
        execute(true,block,key,manual,quiet)
    }
    private val refreshes by lazy { LatestRefresh(viewModelScope) { loading ->
        mutable.update { it.copy(refreshing=loading,manual=loading && manualRequest) }
    } }
    private fun cancelRefresh()=refreshes.cancel()

    private fun refresh(block:suspend ()->Unit)=execute(true,block)
    private fun save(key:String,block:suspend ()->Unit)=execute(false,block,key)
    private fun run(block:suspend ()->Unit)=execute(false,block)

    private fun execute(background:Boolean,block:suspend ()->Unit,key:String?=null,manual:Boolean=false,quiet:Boolean=false) {
        if(mutable.value.busy || (mutable.value.restoring && key?.startsWith("public:")!=true))return
        val work:suspend ()->Unit = work@{
            try{
                block()
                currentCoroutineContext().ensureActive()
                if(background && key!=null && connected() && android.os.SystemClock.elapsedRealtime()-lastFallback>5000)mutable.update{it.copy(offline=false)}
            }catch(e:Exception){
                if(e is CancellationException)throw e
                currentCoroutineContext().ensureActive()
                val area=if(background)Area.REFRESH else Area.ACTION
                if(e is ApiError)Diagnostics.record(area,Outcome.RESPONSE,e.status,code=e.code)
                else Diagnostics.failure(area,e)
                if(background && e is java.io.IOException && e !is ApiError && e !is AccountChanged){
                    mutable.update{it.copy(offline=true)}
                    if(quiet)return@work
                }
                if(quiet && e is ApiError && e.status>=500 && key?.startsWith("public:")!=true)return@work
                if(e is ApiError && e.status in setOf(401,403,404))clearPrivate()
                val session=try{api.hasSession()}catch(e:CancellationException){throw e}catch(_:Exception){false}
                currentCoroutineContext().ensureActive()
                mutable.update{it.copy(error=describe(e),account=if(session)it.account else null,organizations=if(session)it.organizations else emptyList(),workspace=if(session)it.workspace else null,extras=if(session)it.extras else AccountExtras(),matchWorkspace=if(session)it.matchWorkspace else MatchWorkspace(),recoverable=if(session)it.recoverable else emptyList(),offlineIdentity=session && it.offlineIdentity,tournamentWorkspace=if(session)it.tournamentWorkspace else TournamentWorkspace(),insights=if(session)it.insights else null,awards=if(session)it.awards else null,photo=if(session)it.photo else null)}
            }finally{
                if(!background)mutable.update{it.copy(busy=false,saving=null)}
            }
        }
        if(background){activeKey=key;manualRequest=manual;refreshes.start(work)}
        else {
            cancelRefresh()
            mutable.update{it.copy(busy=true,saving=key,error=null,message=null)}
            viewModelScope.launch{work()}
        }
    }
    private suspend fun loadAccount() {
        val o=api.profile()
        applyProfile(o,false)
        updateDrafts(o.getString("id"))
        restorePortrait(o.getString("id"))
        refreshRecovery()
    }
    private fun applyProfile(o:JSONObject,offline:Boolean){
        val a=Account(o.getString("displayName"),o.getString("email"),o.getString("username"),o.getString("theme"),o.getString("id"),o.optString("bio"),o.optInt("matchSharingDefault").takeIf{it in 0..2}?:0)
        val changed=mutable.value.account?.id!=a.id
        if(changed)clearPrivate()
        supportsChanges=o.optBoolean("clubChanges")
        serverHasPhoto=o.optBoolean("hasPhoto")
        changeVersion=o.optInt("clubChangeVersion",1)
        if(o.optInt("termsRevision")>=1)prefs.edit().putBoolean(termsKey(a.id),true).apply()
        prefs.edit().putString("theme",a.theme).apply()
        mutable.update{it.copy(account=a,theme=prefs.getString("deviceTheme",null)?:a.theme,offlineIdentity=offline,drafts=if(changed)emptyList() else it.drafts)}
    }
    private suspend fun restoreOfflineIdentity(){
        val profile=api.cachedProfile()?:return
        applyProfile(profile,true)
        restoreClubs(profile.getString("id"))
        refreshRecovery()
        mutable.update{it.copy(message="Offline · Saved clubs and scoring are available.")}
    }
    private suspend fun refreshRecovery(){
        val account=mutable.value.account?:return
        val rows=scoring.snapshots(account.id).mapNotNull{snapshot->
            val local=scoring.local(account.id,snapshot.matchId)
            if(local==null || (local.status=="COMPLETED" && local.pending.isEmpty()))null else recovery.load(account.id,local.snapshot,local.pending.size)?.let{it.copy(context=it.context.copy(localScore=local))}
        }
        mutable.update{if(it.account?.id==account.id)it.copy(recoverable=rows) else it}
    }
    fun reloadRecovery()=refresh run@{refreshRecovery()}
    fun resumeCachedMatch(id:String)=run{
        val s=mutable.value;val account=s.account?:return@run
        val item=s.recoverable.firstOrNull{it.snapshot.matchId==id}?:return@run
        val marker=api.sessionMarker()?:return@run
        val local=scoring.local(account.id,id)?:return@run
        mutable.update{it.copy(detail=null,insights=null,photo=null,awards=null,publicTournamentDetail=null,workspace=Workspace(item.org,WorkspacePage.MATCHES),
            matchWorkspace=item.context.copy(localScore=local,recovered=true,lease=if(recovery.matchesSession(account.id,id,marker))null else JSONObject().put("currentDevice",false)))}
    }
    private suspend fun restoreClubs(id:String){
        updateDrafts(id)
        restorePortrait(id)
        try{showClubs(JSONArray(clubStore.read(id,"organizations",false)))}catch(_:MissingClubPage){}
    }
    private suspend fun loadOrganizations() {
        showClubs(JSONArray(clubRead("organizations",true)))
    }
    private fun showClubs(list:JSONArray){
        loadedAt["clubs"]=System.currentTimeMillis()
        val clubs=(0 until list.length()).map{i->val o=list.getJSONObject(i);Organization(o.getString("id"),o.getString("name"),o.getString("role"),o.getString("kind"),o.optString("description"))}
        val previous=mutable.value.workspace?.org
        if(previous!=null && clubs.none{it.id==previous.id && it.role==previous.role}){
            clubCache.clear()
            reports.evictAll()
            recentStats.evictAll()
            mutable.update{it.copy(organizations=clubs,workspace=null,insights=null,awards=null,photo=null,
                matchWorkspace=MatchWorkspace(),tournamentWorkspace=TournamentWorkspace())}
        }else mutable.update{it.copy(organizations=clubs)}
    }
    fun login(identifier:String,password:String)=save("login"){
        api.login(identifier.trim(),password);loadAccount();loadOrganizations()
        mutable.update{it.copy(message="Signed in successfully.")}
    }
    fun register(username:String,email:String,name:String,password:String)=save("register"){
        api.authAction("register",JSONObject().put("username",username.trim()).put("email",email.trim()).put("displayName",name.trim()).put("password",password).put("termsRevision",1))
        mutable.update{it.copy(message="Request accepted. If registration succeeds, check your email for a verification code.")}
    }
    fun verify(token:String)=save("verify"){
        api.authAction("verify-email",JSONObject().put("token",token.trim()))
        mutable.update{it.copy(message="Email verified. You can now sign in.")}
    }
    fun emailAction(action:String,email:String)=save("emailAction"){
        api.authAction(action,JSONObject().put("email",email.trim()))
        mutable.update{it.copy(message="If the account is eligible, an email will be sent.")}
    }
    fun reset(token:String,password:String)=save("reset"){
        api.authAction("reset-password",JSONObject().put("token",token.trim()).put("password",password))
        mutable.update{it.copy(message="Password reset. Sign in again.")}
    }
    internal suspend fun reviewRows(account:String,offset:Int):List<JSONObject>{
        require(offset in 0..100000)
        return jsonRows(api.forAccount(account,"moderation?offset="+offset))
    }
    internal suspend fun reviewImage(account:String,ticket:String):Pair<String,android.graphics.Bitmap>{
        val data=api.forAccount(account,"moderation/"+safeId(ticket)+"/photo")
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default){
            val row=JSONObject(data)
            val bytes=android.util.Base64.decode(row.getString("image"),android.util.Base64.DEFAULT)
            require(bytes.size in 1..2097152)
            val bitmap=requireNotNull(android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size))
            safeId(row.getString("revision")) to bitmap
        }
    }
    internal suspend fun reviewDecision(account:String,ticket:String,decision:String,revision:String?){
        val body=JSONObject().put("decision",decision)
        if(decision=="REMOVED_PHOTO")body.put("revision",safeId(requireNotNull(revision)))
        api.forAccount(account,"moderation/"+safeId(ticket),"POST",body)
    }
    internal fun reviewFailure(e:Exception):String{
        if(e is ApiError){
            Diagnostics.record(Area.ACTION,Outcome.RESPONSE,e.status,code=e.code)
            if(e.status==403){
                loadedAt.remove("Privacy")
                mutable.update{it.copy(extras=it.extras.copy(canModerate=false))}
                return "Review access is no longer available."
            }
            if(e.status==404 || e.status==409)return "This report or photo changed. Refresh the queue."
        }else Diagnostics.failure(Area.ACTION,e)
        return describe(e)
    }

    fun requestDeletion(password:String)=run {
        val account=mutable.value.account?:return@run
        if(clubStore.pending(account.id).isNotEmpty())throw JournalConflict("Sync club changes before requesting deletion.")
        if(scoring.hasPending(account.id))throw JournalConflict("Sync pending scores before requesting deletion.")
        api.forAccount(account.id,"users/me/deletion","POST",JSONObject().put("password",password).put("confirm",true))
        mutable.update{it.copy(extras=it.extras.copy(deletionPending=true),message="Deletion requested. Awaiting operator review.")}
    }

    fun invitationBlock(sender:String,block:Boolean)=run {
        val account=mutable.value.account?:return@run
        val id=safeId(sender)
        if(block)api.forAccount(account.id,"users/me/blocks","POST",JSONObject().put("sender",id))
        else api.forAccount(account.id,"users/me/blocks/"+id,"DELETE")
        loadedAt.remove("Privacy")
        mutable.update{state->
            val e=state.extras
            state.copy(extras=if(block)e.copy(invitations=e.invitations.filterNot{it.optString("invited_by")==id},loadedPages=e.loadedPages-"Privacy")
                else e.copy(blockedSenders=e.blockedSenders.filterNot{it.optString("id")==id}),
                message=if(block)"Invitations blocked across all clubs." else "Invitations allowed again.")
        }
    }

    fun reportClubRecord(org:String,kind:String,target:String,reason:String)=run {
        val account=mutable.value.account?:return@run
        api.forAccount(account.id,"users/me/reports","POST",JSONObject().put("organization",safeId(org))
            .put("kind",kind).put("target",safeId(target)).put("reason",reason))
        mutable.update{it.copy(message="Report sent for review.")}
    }

    fun logout()=run {
        val account=mutable.value.account
        val pending=if(account!=null)scoring.hasPending(account.id) else false
        if(pending)throw JournalConflict("Unsynchronized deliveries remain. Synchronize them before signing out.")
        if(account!=null && clubStore.pending(account.id).isNotEmpty())throw JournalConflict("Review pending club changes before signing out.")
        if(account!=null)clubStore.wipe(account.id)
        val revoked=api.logout();clearPrivate()
        mutable.update{it.copy(account=null,organizations=emptyList(),workspace=null,extras=AccountExtras(),matchWorkspace=MatchWorkspace(),recoverable=emptyList(),offlineIdentity=false,tournamentWorkspace=TournamentWorkspace(),insights=null,awards=null,photo=null,message=if(revoked)"Signed out." else "Signed out locally. The server session could not be confirmed revoked.")}
    }
    fun refreshAccount()=browse("clubs",manual=true){if(api.hasSession()){loadAccount();loadOrganizations()}}
    fun visible(tab:String){
        val s=mutable.value
        if(s.drafts.any{it.problem.isEmpty()} && connected() && System.currentTimeMillis()-lastClubRetry>(if(supportsChanges)30000L else 300000L)){
            if(supportsChanges && s.drafts.any{it.problem.isEmpty() && changeLevel(it.kind)<=changeVersion})syncClubs()
            else if(!s.busy && !s.refreshing && !s.restoring){
                lastClubRetry=System.currentTimeMillis()
                browse("clubs",quiet=true){loadAccount();loadOrganizations()}
                return
            }
        }
        if(!connected() && !s.restoring){
            mutable.update{it.copy(offline=true)}
            if(tab=="CLUBS" || (tab=="MATCHES" && s.filter in s.loadedLists) || (tab=="TOURNAMENTS" && "TOURNAMENTS" in s.loadedLists))return
        }
        if(s.busy || s.refreshing || s.detail!=null || s.photo!=null || s.insights!=null || s.awards!=null)return
        when(tab){
            "MATCHES"->listing(s.filter,false)
            "TOURNAMENTS"->if(s.publicTournamentDetail==null)listing("TOURNAMENTS",false)
            "CLUBS"->if(s.account!=null && !s.restoring){
                val w=s.workspace
                if((s.offlineIdentity || s.offline) && connected())browse("clubs",quiet=true){loadAccount();loadOrganizations()}
                else if(w==null){
                    if(!BrowsePolicy.fresh("clubs",loadedAt["clubs"],System.currentTimeMillis()))
                        browse("clubs",quiet=loadedAt.containsKey("clubs")){loadOrganizations()}
                }else if(w.page==WorkspacePage.MATCHES && w.loaded && s.matchWorkspace.detail==null && s.matchWorkspace.offset==0 && s.pendingTeams.isEmpty()){
                    val key=workspacePath(w)
                    val hit=clubCache[key]
                    if(!BrowsePolicy.fresh("MATCHES",hit?.time,System.currentTimeMillis()))
                        browse(key,quiet=true){
                            val fresh=jsonRows(clubRead(orgBase(w)+"/matches?limit=50&offset=0"))
                            val now=mutable.value
                            val m=now.matchWorkspace
                            if(now.workspace!=w || m.detail!=null || m.offset!=0)return@browse
                            val current=m.matches.associateBy{it.optString("id")}
                            val rows=fresh.map{r->
                                val old=current[r.optString("id")]
                                mergeClubMatch(r,old)
                            }
                            val next=m.copy(matches=rows,more=rows.size==50)
                            if(next!=m)mutable.update{it.copy(matchWorkspace=next)}
                            if(hit!=null)clubCache[key]=hit.copy(matches=hit.matches?.copy(matches=rows,more=next.more),time=System.currentTimeMillis())
                        }
                }else if(w.offset==0 && w.page in setOf(WorkspacePage.PLAYERS,WorkspacePage.TEAMS,WorkspacePage.VENUES)){
                    val key=workspacePath(w)
                    if(!BrowsePolicy.fresh(w.page.name,clubCache[key]?.time,System.currentTimeMillis()))
                        browse(key,quiet=clubCache.containsKey(key)){loadWorkspace(w)}
                }
            }
        }
    }
    private fun displayList(key:String,page:PublicPage){
        if(key=="TOURNAMENTS"){
            val rows=jsonRows(page.body)
            mutable.update{it.copy(publicTournaments=rows,loadedLists=it.loadedLists+key)}
        }else{
            val existing=mutable.value.matches.associateBy{it.id}
            val rows=parseMatches(page.body).map{row->
                val old=existing[row.id]?:scores.get("matches/"+row.id+"/scorecard?full=true")?.second?.optJSONObject("match")?.let{parseMatches(JSONArray().put(it).toString()).single()}
                if(old!=null && old.revision==row.revision && old.status==row.status)row.copy(homeScore=row.homeScore?:old.homeScore,awayScore=row.awayScore?:old.awayScore,result=row.result?:old.result)
                else if(old!=null && (old.revision>row.revision ||
                    (old.copy(result=null)==row.copy(result=null) && old.result?.toString()==row.result?.toString())))old else row
            }
            mutable.update{it.copy(filter=key,matches=rows,loadedLists=it.loadedLists+key)}
        }
        publicLists[key]=page
    }
    private var listStreaming=false
    private var liveGeneration=0L
    suspend fun watchLiveList(){
        var retry=2000L
        while(currentCoroutineContext().isActive){
            if(!connected()){delay(3000);continue}
            try{
                api.publicStream(null).collect{raw->
                    if(mutable.value.filter!="LIVE" || mutable.value.detail!=null)return@collect
                    val rows=withContext(Dispatchers.Default){parseMatches(raw)}
                    currentCoroutineContext().ensureActive()
                    if(mutable.value.filter!="LIVE" || mutable.value.detail!=null)return@collect
                    listStreaming=true
                    liveGeneration++
                    retry=2000L
                    val old=publicLists["LIVE"]
                    val page=PublicPage(origin,"matches?status=LIVE&limit=50",raw,null,System.currentTimeMillis())
                    publicLists["LIVE"]=page
                    mutable.update{state->
                        val previous=state.matches.associateBy{it.id}
                        state.copy(matches=rows.map{row->
                            previous[row.id]?.takeIf{it.revision>row.revision}?:row
                        },offline=false,loadedLists=state.loadedLists+"LIVE")
                    }
                    if(old?.body!=raw)try{pages.save(page)}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){Diagnostics.failure(Area.API,e)}
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){ /* visible() keeps the HTTP fallback active */ }
            finally{listStreaming=false}
            delay(retry)
            retry=(retry*2).coerceAtMost(60000L)
        }
    }
    private fun listing(key:String,manual:Boolean){
        if(key=="LIVE" && !manual && listStreaming && mutable.value.filter=="LIVE")return
        val generation=liveGeneration
        if(mutable.value.busy)return
        val path=if(key=="TOURNAMENTS")"tournaments?limit=50" else "matches?status=$key&limit=50"
        val memory=publicLists[key]
        if(key!="TOURNAMENTS" && key!=mutable.value.filter){
            cancelRefresh()
            if(memory!=null)displayList(key,memory) else mutable.update{it.copy(filter=key,matches=emptyList())}
        }
        val now=System.currentTimeMillis()
        if(!manual && !mutable.value.offline && BrowsePolicy.fresh(key,memory?.savedAt,now))return
        browse("public:"+key,manual,!manual){
            val prior=memory ?: try {
                pages.prune(origin,now-BrowsePolicy.maxAge)
                pages.find(origin,path,now-BrowsePolicy.maxAge,now)?.also{if(key!="LIVE" || generation==liveGeneration)displayList(key,it)}
            } catch(e:CancellationException){throw e}
              catch(e:Exception){Diagnostics.failure(Area.API,e);null}
            if(!manual && !mutable.value.offline && BrowsePolicy.fresh(key,prior?.savedAt,now))return@browse
            if(!connected()){
                mutable.update{it.copy(offline=true,message=if(manual && prior==null)"No saved list yet. Connect to load it." else it.message)}
                return@browse
            }
            val received=api.publicPage(path,prior)
            if(key=="LIVE" && generation!=liveGeneration)return@browse
            // Recovery can finish while the list request is in flight. Merge against the latest page.
            val latest=publicLists[key]?:prior
            val page=if(key=="TOURNAMENTS" || latest==null || received.body==latest.body)received
                else mergePublicScores(received,jsonRows(latest.body))
            if(latest!=null && page.body==latest.body)publicLists[key]=page else displayList(key,page)
            if(prior==null || prior.body!=page.body || page.savedAt-prior.savedAt>=BrowsePolicy.lifetime(key))try{pages.save(page)}catch(e:CancellationException){throw e}catch(e:Exception){Diagnostics.failure(Area.API,e)}
        }
    }
    fun selectFilter(filter:String){if(filter!=mutable.value.filter)listing(filter,false)}
    fun refreshMatches()=listing(mutable.value.filter,true)
    fun tournaments()=listing("TOURNAMENTS",true)
    fun match(id:String)=browse("score:"+id){
        val safe=safeId(id)
        val cached=scores.get("matches/$safe/scorecard?full=true")
        val revision=mutable.value.matches.firstOrNull{it.id==safe}?.revision?:0L
        val online=connected()
        if(!online && cached==null){
            mutable.update{it.copy(offline=true,message="Connect to open this scorecard for the first time.")}
            return@browse
        }
        val card=if(cached!=null && (!online || (!cached.second.getJSONObject("match").optBoolean("publicPlayerNames") && cached.second.getJSONObject("match").optLong("revision")>=revision &&
            System.currentTimeMillis()-cached.first.savedAt in 0L until (publicScoreDelay(cached.second.getJSONObject("match").optString("status")).takeIf{it>0L}?:30000L))))cached.second else readScore(safe)
        mutable.update{it.copy(detail=card)}
    }
    fun refreshPublicScore(){
        val id=mutable.value.detail?.optJSONObject("match")?.optString("id") ?: return
        if(!connected()){
            mutable.update{it.copy(offline=true,message="Offline — showing the saved scorecard.")}
            return
        }
        browse("score:"+id,manual=true){
            val next=try{readScore(safeId(id))}catch(e:ApiError){
                if(e.status in setOf(403,404))mutable.update{it.copy(detail=null)}
                throw e
            }
            mutable.update{now->if(now.detail?.optJSONObject("match")?.optString("id")==id)now.copy(detail=next) else now}
        }
    }
    fun closeDetail(){cancelRefresh();mutable.update{it.copy(detail=null)}}
    fun editClub(org:Organization,name:String,kind:String,description:String)=content("editClub"){
        val before=JSONObject().put("name",org.name).put("kind",org.kind).put("description",org.description)
        val body=JSONObject().put("name",name.trim()).put("kind",kind).put("description",description.trim()).put("_before",before)
        if(submitClub(Workspace(org),"clubEdit",body,org.id,title="Edit club · "+org.name)!=null){
            loadOrganizations()
            mutable.update{it.copy(message="Club updated.")}
        }
    }
    fun createOrganization(name:String,kind:String)=content("createOrganization") save@{
        api.authorized("organizations","POST",JSONObject().put("name",name.trim()).put("kind",kind))
        loadOrganizations()
        mutable.update{it.copy(message="Organization created.")}
    }
    fun setSharingDefault(account:String,level:Int)=content("sharing") save@{
        if(account!=mutable.value.account?.id || level !in 0..2)return@save
        val updated=api.updateSharing(account,level)
        if(account!=mutable.value.account?.id)return@save
        applyProfile(updated,false)
        mutable.update{it.copy(message="Match visibility default saved.")}
    }
    fun theme(value:String) {
        if(value !in setOf("SYSTEM","LIGHT","DARK","DIM"))return
        prefs.edit().putString("deviceTheme",value).apply()
        mutable.update{it.copy(theme=value)}
    }
    fun saveProfile(name:String,bio:String)=content("saveProfile") save@{
        api.authorized("users/me/profile","PUT",JSONObject().put("displayName",name.trim()).put("bio",bio).put("theme",mutable.value.account?.theme ?: "SYSTEM"))
        loadAccount();mutable.update{it.copy(message="Profile saved.")}
    }
    private suspend fun loadWorkspace(w:Workspace,append:Boolean=false) {
        fetchWorkspace(w,append)
        val s=mutable.value
        val page=s.workspace?:return
        val key=workspacePath(w)
        if(workspacePath(page)!=key)return
        if(clubCache.size>=16)clubCache.remove(clubCache.keys.first())
        clubCache[key]=ClubPage(page,s.matchWorkspace.takeIf{w.page==WorkspacePage.MATCHES},
            s.tournamentWorkspace.takeIf{w.page==WorkspacePage.TOURNAMENTS},System.currentTimeMillis())
    }
    private suspend fun fetchWorkspace(w:Workspace,append:Boolean=false) {
        if(w.page==WorkspacePage.MATCHES){loadMatchWorkspace(w,append);return}
        if(w.page==WorkspacePage.TOURNAMENTS){loadTournamentList(w,append);return}
        val paged=w.page !in setOf(WorkspacePage.STAFF,WorkspacePage.SQUADS,WorkspacePage.SQUAD_PLAYERS)
        val offset=if(append)w.offset+50 else 0
        val raw=try{jsonRows(clubRead(workspacePath(w)+(if(paged)"?limit=50&offset=$offset" else "")))}
        catch(e:MissingClubPage){if(!append && mutable.value.drafts.any{it.kind==w.page.path})emptyList() else throw e}
        val rows=if(w.page in setOf(WorkspacePage.PLAYERS,WorkspacePage.TEAMS,WorkspacePage.VENUES))
            clubStore.overlay(requireNotNull(mutable.value.account).id,w,if(append)w.rows+raw else raw) else if(append)w.rows+raw else raw
        val base="organizations/"+safeId(w.org.id)
        val choices=when(w.page){
            WorkspacePage.STAFF->allRows(base+"/members")
            WorkspacePage.ROSTER->allRows(base+"/players")
            WorkspacePage.SQUAD_PLAYERS->allRows(base+"/teams/"+safeId(requireNotNull(w.teamId))+"/roster")
            else->emptyList()
        }
        mutable.update{it.copy(workspace=w.copy(rows=rows,choices=choices,offset=offset,more=paged && raw.size==50,loaded=true))}
    }
    private suspend fun allRows(path:String):List<JSONObject> {
        val result=mutableListOf<JSONObject>()
        for(offset in 0..450 step 50){
            val page=jsonRows(clubRead(path+"?limit=50&offset="+offset))
            result.addAll(page)
            if(page.size<50)break
        }
        return result
    }
    private fun navigateClub(w:Workspace){
        cancelSquads()
        val s=mutable.value
        if(s.busy || s.restoring || s.account==null)return
        val key=workspacePath(w)
        if(s.workspace?.let{workspacePath(it)}==key && s.refreshing && activeKey==key)return
        cancelRefresh()
        val hit=clubCache[key]?.takeIf{it.workspace.org==w.org && it.workspace.fromTournament==w.fromTournament}
        mutable.update{it.copy(workspace=hit?.workspace?:w.copy(rows=emptyList(),choices=emptyList(),offset=0,more=false,loaded=false),
            matchWorkspace=hit?.matches?:MatchWorkspace(),tournamentWorkspace=hit?.events?:TournamentWorkspace())}
        if(hit==null || (connected() && !BrowsePolicy.fresh(w.page.name,hit.time,System.currentTimeMillis())))
            browse(key,quiet=hit!=null){loadWorkspace(w)}
    }
    fun openOrganization(o:Organization,page:WorkspacePage=WorkspacePage.PLAYERS){
        navigateClub(Workspace(o,page))
        val id=mutable.value.account?.id?:return
        if(!connected())return
        viewModelScope.launch{
            delay(1200)
            for(kind in listOf("teams","venues","players","members","matches","tournaments","player-claims")){
                if(mutable.value.account?.id!=id || mutable.value.workspace?.org?.id!=o.id || !connected())break
                try{
                    val path="organizations/"+safeId(o.id)+"/"+kind
                    if(kind in setOf("teams","venues","players"))allRows(path) else clubRead(path+"?limit=50&offset=0")
                }
                catch(e:CancellationException){throw e}
                catch(_:java.io.IOException){break}
            }
        }
    }
    fun workspacePage(page:WorkspacePage){
        val w=mutable.value.workspace?:return
        if(w.page!=page)navigateClub(Workspace(w.org,page))
    }
    fun workspaceTeam(id:String,name:String,page:WorkspacePage){
        val w=mutable.value.workspace?:return
        if(page in setOf(WorkspacePage.STAFF,WorkspacePage.ROSTER,WorkspacePage.SQUADS))
            navigateClub(Workspace(w.org,page,teamId=safeId(id),teamName=name,fromTournament=if(w.page==WorkspacePage.TOURNAMENTS)mutable.value.tournamentWorkspace.detail?.optString("id") else null))
    }
    fun workspaceSquad(id:String,name:String){
        val w=mutable.value.workspace?:return
        navigateClub(w.copy(page=WorkspacePage.SQUAD_PLAYERS,squadId=safeId(id),squadName=name))
    }
    private suspend fun returnTournament(w:Workspace,page:String){
        val id=w.fromTournament?:return
        val parent=Workspace(w.org,WorkspacePage.TOURNAMENTS)
        loadTournamentList(parent)
        loadTournament(parent,id,force=true)
        mutable.update{it.copy(matchWorkspace=MatchWorkspace(),tournamentWorkspace=it.tournamentWorkspace.copy(returnPage=page))}
    }
    fun workspaceBack(){
        cancelSquads()
        if(mutable.value.busy)return
        val w=mutable.value.workspace?:return
        cancelRefresh()
        when(w.page){
            WorkspacePage.SQUAD_PLAYERS->navigateClub(w.copy(page=WorkspacePage.SQUADS,squadId=null,squadName=null))
            WorkspacePage.STAFF,WorkspacePage.ROSTER,WorkspacePage.SQUADS->if(w.fromTournament!=null)refresh{returnTournament(w,"Entries")} else navigateClub(Workspace(w.org,WorkspacePage.TEAMS))
            else->mutable.update{it.copy(workspace=null,matchWorkspace=MatchWorkspace(),tournamentWorkspace=TournamentWorkspace())}
        }
    }
    fun refreshWorkspace(more:Boolean=false){
        val w=mutable.value.workspace?:return
        browse(workspacePath(w),manual=true){loadWorkspace(w,more)}
    }
    fun transferClub(org:String,member:String)=run{
        val state=mutable.value
        val id=state.account?.id?:return@run
        val club=state.workspace?.org?:return@run
        if(club.id!=org || club.role!="OWNER" || member==id)return@run
        api.forAccount(id,"organizations/"+safeId(org)+"/transfer-owner","POST",JSONObject().put("userId",safeId(member)))
        loadedAt.clear()
        mutable.update{it.copy(organizations=it.organizations.map{o->if(o.id==org)o.copy(role="ADMIN") else o},
            workspace=null,matchWorkspace=MatchWorkspace(),tournamentWorkspace=TournamentWorkspace(),
            message="Ownership transferred. You are now a club admin.")}
    }

    fun workspaceWrite(action:String,body:JSONObject,id:String?=null,original:JSONObject?=null)=content run@{
        val w=mutable.value.workspace?:return@run
        val base="organizations/"+safeId(w.org.id)
        val path=when(action){
            "claim"->base+"/players/"+safeId(requireNotNull(id))+"/claims"
            "review"->base+"/player-claims/"+safeId(requireNotNull(id))+"/review"
            "invite"->base+"/invitations"
            "revokeStaff"->workspacePath(w)+"/"+safeId(requireNotNull(id))+"/"+body.getString("role").also{
                require(it in setOf("MANAGER","COACH","CAPTAIN","VICE_CAPTAIN"))
            }
            "role"->base+"/members/"+safeId(requireNotNull(id))+"/role"
            "withdraw"->base+"/player-claims/"+safeId(requireNotNull(id))
            "jersey","edit","remove"->workspacePath(w)+"/"+safeId(requireNotNull(id))
            else->workspacePath(w)
        }
        if(action=="selection" && (changeVersion>=4 || !connected())){
            val idOfSquad=requireNotNull(w.squadId)
            val label=w.squadName.orEmpty()+" · "+body.getJSONArray("playerIds").length()+" selected"
            if(submitClub(w,"selection",body,idOfSquad,title=label)!=null){
                loadWorkspace(w)
                mutable.update{it.copy(message="Squad selection saved.")}
            }
            return@run
        }
        if(w.page==WorkspacePage.ROSTER && action in setOf("jersey","remove") && (changeVersion>=3 || !connected())){
            val row=w.rows.firstOrNull{it.optString("id")==id}?:throw JournalConflict("Refresh the roster and try again.")
            val kind=if(action=="remove")"endRoster" else "jersey"
            val change=when{
                kind=="endRoster"->"End membership"
                body.isNull("jerseyNumber")->"Clear jersey number"
                else->"Jersey #"+body.getInt("jerseyNumber")
            }
            val label=change+" · "+row.optString("display_name")+" · "+w.teamName.orEmpty()
            if(submitClub(w,kind,body,requireNotNull(id),title=label)!=null){
                loadWorkspace(w)
                mutable.update{it.copy(message=if(kind=="endRoster")"Membership ended." else "Jersey updated.")}
            }
            return@run
        }
        if(action in setOf("claim","withdraw") && (changeVersion>=2 || !connected())){
            val row=w.rows.firstOrNull{it.optString("id")==id}?:throw JournalConflict("Refresh the player or claim before submitting.")
            val label=if(action=="claim")"Claim · "+row.optString("display_name") else "Withdraw · "+row.optString("player_name")
            val result=submitClub(w,action,body,requireNotNull(id),title=label)
            if(result!=null){
                loadWorkspace(w)
                mutable.update{it.copy(message=if(action=="claim")"Claim sent for review." else "Claim withdrawn.")}
            }
            return@run
        }
        val directory=w.page in setOf(WorkspacePage.PLAYERS,WorkspacePage.TEAMS,WorkspacePage.VENUES)
        if(directory && action=="edit" && original!=null){
            val current=w.rows.firstOrNull{it.optString("id")==id}
            if(current==null || !sameDirectoryRecord(w.page,original,current))
                throw JournalConflict("This record changed while you were editing. Reopen it to review the latest details.")
        }
        if((supportsChanges || !connected()) && ((directory && action in setOf("create","edit")) ||
            (w.page in setOf(WorkspacePage.ROSTER,WorkspacePage.SQUADS) && action=="create"))){
            val saved=submitClub(w,w.page.path,body,if(action=="edit")id else null)
            if(saved!=null || directory)loadWorkspace(w)
            if(saved!=null)mutable.update{it.copy(message="Saved successfully.")}
            return@run
        }
        val method=when(action){"remove","withdraw","revokeStaff"->"DELETE";"edit","jersey","role","selection"->"PUT";else->"POST"}
        try{api.authorized(path,method,if(method=="DELETE")null else body)}
        catch(error:ApiError){
            if(action=="claim" && error.status==409 && api.hasSession()){
                val claims=jsonRows(api.authorized(base+"/player-claims?limit=50"))
                if(claims.none{it.optString("player_id")==id && it.optString("claimant_id")==mutable.value.account?.id && it.optString("status")=="PENDING"}){
                    mutable.update{it.copy(error="This player or account may already be linked. Check Claims.")};return@run
                }
            }else if(action in setOf("jersey","edit","withdraw") && error.status in setOf(404,405)){
                if(action!="edit" || w.page !in setOf(WorkspacePage.PLAYERS,WorkspacePage.TEAMS,WorkspacePage.VENUES))throw error
                // Old endpoints and method-filtering proxies can return 404/405. Never retry ambiguous writes.
                try{api.authorized("$path/edit","POST",body)}
                catch(fallback:ApiError){
                    if(fallback.status !in setOf(404,405))throw fallback
                    Diagnostics.record(Area.ACTION,Outcome.RESPONSE,fallback.status,code=fallback.code)
                    submitClub(w,w.page.path,body,requireNotNull(id))
                    loadWorkspace(w)
                    mutable.update{it.copy(message="Edit saved on this device. Sync needs a server update.")}
                    return@run
                }
            }else throw error
        }
        recentStats.evictAll()
        clubCache.clear()
        clubStore.expire(requireNotNull(mutable.value.account).id)
        loadWorkspace(w)
        mutable.update{it.copy(message=when(action){"claim"->"Claim pending review.";"withdraw"->"Claim withdrawn.";"review"->if(body.optBoolean("approve"))"Claim approved. Player linked." else "Claim rejected.";else->"Saved successfully."})}
    }
    private suspend fun loadPortrait(force:Boolean){
        val state=mutable.value
        val id=state.account?.id?:return
        if(state.drafts.any{it.kind=="portrait" && it.problem.isEmpty()})return
        if(state.offlineIdentity || (state.extras.portraitChecked && (!force || changeVersion>=5)))return
        val bytes=try{api.photo(id,"users/me/photo")}
        catch(e:CancellationException){throw e}
        catch(e:Exception){
            if(e is AccountChanged || (e is ApiError && e.status==401))throw e
            Diagnostics.failure(Area.MEDIA,e)
            return
        }
        val revision=api.portraitRevision(id)
        mutable.update{if(it.account?.id==id)it.copy(extras=it.extras.copy(portrait=bytes,portraitChecked=true),
            photo=it.photo?.let{panel->if(panel.path=="users/me/photo")panel.copy(bytes=bytes,revision=revision,failed=false,expected=bytes!=null) else panel}) else it}
    }

    private val unreadLock=kotlinx.coroutines.sync.Mutex()
    private var unreadStamp=0L
    private var unreadOwner:String?=null
    private suspend fun unreadCount(account:String):Long{
        unreadLock.lock()
        try{
            val now=android.os.SystemClock.elapsedRealtime()
            if(unreadOwner==account && now-unreadStamp in 0L until 15000L && !manualRequest)
                return mutable.value.extras.unread
            val count=JSONObject(api.authorized("users/me/notifications?limit=1")).getLong("unread")
            if(mutable.value.account?.id==account){
                unreadOwner=account
                unreadStamp=now
                mutable.update{it.copy(extras=it.extras.copy(unread=count))}
            }
            return count
        }finally{unreadLock.unlock()}
    }
    suspend fun notificationCount(){
        val state=mutable.value
        val account=state.account?.id?:return
        if(state.offlineIdentity || !connected() || state.busy || state.restoring)return
        try{
            unreadCount(account)
        }catch(e:CancellationException){throw e}
        catch(e:Exception){Diagnostics.failure(Area.API,e)}
    }

    private suspend fun loadSection(page:String){
        val e=mutable.value.extras
        when(page){
            "Home"->{
                val unread=unreadCount(mutable.value.account?.id?:throw AccountChanged())
                val invites=jsonRows(api.authorized("organization-invitations?limit=50"))
                mutable.update{it.copy(extras=it.extras.copy(unread=unread,invitations=invites))}
                loadedAt["Invitations"]=System.currentTimeMillis()
                mutable.update{it.copy(extras=it.extras.copy(loadedPages=it.extras.loadedPages+"Invitations"))}
            }
            "Privacy"->{
                val response=JSONObject(api.authorized("users/me/privacy"))
                val blocked=jsonRows(response.getJSONArray("blocks").toString())
                mutable.update{it.copy(extras=it.extras.copy(canModerate=response.optBoolean("moderator"),deletionPending=response.getBoolean("pending"),blockedSenders=blocked))}
            }
            "Inbox"->accountPage(page,e.inboxOffset)
            "Following"->accountPage(page,e.followingOffset)
            "Security activity"->accountPage(page,e.securityOffset)
            "Devices"->{
                val rows=jsonRows(api.authorized("sessions"))
                mutable.update{it.copy(extras=it.extras.copy(sessions=rows))}
            }
            "Invitations"->{
                val rows=jsonRows(api.authorized("organization-invitations?limit=50"))
                mutable.update{it.copy(extras=it.extras.copy(invitations=rows))}
            }
            "Notifications"->{
                val prefs=JSONObject(api.authorized("users/me/notification-preferences"))
                val values=listOf("invitations","claims","matchResults").map{prefs.getBoolean(it)}
                mutable.update{it.copy(extras=it.extras.copy(preferences=values))}
            }
            else->return
        }
        loadedAt[page]=System.currentTimeMillis()
        mutable.update{it.copy(extras=it.extras.copy(loadedPages=it.extras.loadedPages+page+
            (if(page=="Home")setOf("Invitations") else emptySet())))}
    }
    fun accountSection(page:String,manual:Boolean=false){
        val s=mutable.value
        if(s.account==null || page=="Change password" || s.detail!=null)return
        if(!manual && !connected())return
        if(page=="Profile"){
            if(manual || !s.extras.portraitChecked)browse("account:Profile",manual,quiet=!manual){
                if(manual)loadAccount()
                loadPortrait(manual)
            }
            return
        }
        val cached=page in s.extras.loadedPages
        if(!manual && cached && BrowsePolicy.fresh(page,loadedAt[page],System.currentTimeMillis()))return
        if(!manual && s.refreshing && activeKey?.startsWith("account:")!=true)return
        browse("account:"+page,manual,quiet=cached && !manual){
            if(manual && page=="Home")loadAccount()
            loadSection(page)
            if(page=="Home")loadPortrait(manual)
        }
    }
    private suspend fun accountPage(section:String,offset:Int,unreadOnly:Boolean=mutable.value.extras.unreadOnly){
        require(offset in 0..100000)
        val account=mutable.value.account?.id?:return
        val path=when(section){
            "Inbox"->"notifications?unreadOnly=$unreadOnly&"
            "Following"->"followed-matches?"
            "Security activity"->"security-activity?"
            else->error("Unknown account page")
        }
        val raw=api.authorized("users/me/"+path+"limit=51&offset=$offset")
        val inbox=if(section=="Inbox")JSONObject(raw)else null
        val rows=jsonRows(inbox?.getJSONArray("notifications")?.toString()?:raw)
        if(rows.isEmpty() && offset>0){accountPage(section,0,unreadOnly);return}
        mutable.update{s->
            if(s.account?.id!=account)s else s.copy(extras=when(section){
                "Inbox"->s.extras.copy(notifications=rows.take(50),moreInbox=rows.size>50,unread=requireNotNull(inbox).getLong("unread"),unreadOnly=unreadOnly,inboxOffset=offset)
                "Following"->s.extras.copy(followed=rows.take(50),moreFollowing=rows.size>50,followingOffset=offset)
                else->s.extras.copy(security=rows.take(50),moreSecurity=rows.size>50,securityOffset=offset)
            })
        }
    }
    fun showAccountPage(section:String,offset:Int,unreadOnly:Boolean=mutable.value.extras.unreadOnly)=refresh run@{
        accountPage(section,offset,unreadOnly)
    }
    fun saveNotifications(values:List<Boolean>)=save("saveNotifications"){
        require(values.size==3)
        api.authorized("users/me/notification-preferences","PUT",JSONObject().put("invitations",values[0]).put("claims",values[1]).put("matchResults",values[2]))
        mutable.update{it.copy(extras=it.extras.copy(preferences=values),message="Notification preferences saved.")}
    }
    fun readNotification(id:String?)=run{
        api.authorized(if(id==null)"users/me/notifications/read-all" else "users/me/notifications/"+safeId(id)+"/read","POST")
        accountPage("Inbox",if(id==null)0 else mutable.value.extras.inboxOffset)
    }
    fun decideInvitation(id:String,accept:Boolean)=run{
        api.authorized("organization-invitations/"+safeId(id)+"/decision","POST",JSONObject().put("accept",accept))
        loadOrganizations();loadSection("Invitations")
    }
    fun revokeDevice(id:String,current:Boolean)=run{
        if(current && mutable.value.account?.let{scoring.hasPending(it.id)}==true)throw JournalConflict("Synchronize deliveries before revoking this device.")
        api.authorized("sessions/"+safeId(id),"DELETE")
        if(current){api.logout();clearPrivate();mutable.update{it.copy(account=null,organizations=emptyList(),workspace=null,extras=AccountExtras(),matchWorkspace=MatchWorkspace(),recoverable=emptyList(),offlineIdentity=false,tournamentWorkspace=TournamentWorkspace(),insights=null,awards=null,photo=null,message="Device signed out.")}}
        else loadSection("Devices")
    }
    fun changePassword(current:String,replacement:String)=save("changePassword"){
        if(mutable.value.account?.let{scoring.hasPending(it.id)}==true)throw JournalConflict("Synchronize deliveries before changing password.")
        api.authorized("users/me/password","POST",JSONObject().put("currentPassword",current).put("newPassword",replacement))
        api.logout();clearPrivate();mutable.update{it.copy(account=null,organizations=emptyList(),workspace=null,extras=AccountExtras(),matchWorkspace=MatchWorkspace(),recoverable=emptyList(),offlineIdentity=false,tournamentWorkspace=TournamentWorkspace(),insights=null,awards=null,photo=null,message="Password changed. Sign in again.")}
    }
    fun followMatch(id:String,follow:Boolean)=run{
        api.authorized("users/me/followed-matches/"+safeId(id),if(follow)"PUT" else "DELETE")
        loadedAt.remove("Following")
        if(!follow)accountPage("Following",mutable.value.extras.followingOffset)
        mutable.update{it.copy(message=if(follow)"Match followed." else "Match unfollowed.")}
    }
    private fun orgBase(w:Workspace)="organizations/"+safeId(w.org.id)
    private suspend fun loadMatchWorkspace(w:Workspace,append:Boolean=false) {
        val base=orgBase(w)
        val old=mutable.value.matchWorkspace
        val offset=if(append)old.offset+50 else 0
        val byId=old.matches.associateBy{it.optString("id")}
        val rows=try{jsonRows(clubRead(base+"/matches?limit=50&offset="+offset))}catch(e:MissingClubPage){if(append)throw e else emptyList()}.map{mergeClubMatch(it,byId[it.optString("id")])}
        val teams=if(append)old.teams else try{allRows(base+"/teams")}catch(_:MissingClubPage){old.teams}
        val venues=if(append)old.venues else try{allRows(base+"/venues")}catch(_:MissingClubPage){old.venues}
        val members=if(append)old.members else try{allRows(base+"/members")}catch(_:MissingClubPage){old.members}
        mutable.update{it.copy(workspace=w.copy(loaded=true),matchWorkspace=MatchWorkspace(teams,venues,members,
            if(append)(old.matches+rows).distinctBy{it.optString("id")} else rows,offset=offset,more=rows.size==50))}
    }
    private fun cancelSquads(){
        squadJobs.values.forEach{it.cancel()}
        squadJobs.clear()
        mutable.update{it.copy(pendingTeams=emptySet())}
    }
    fun matchTeams(home:Boolean,id:String){
        val w=mutable.value.workspace?:return
        if(w.page!=WorkspacePage.MATCHES || mutable.value.busy)return
        squadJobs.remove(home)?.cancel()
        mutable.update{state->
            val m=state.matchWorkspace
            state.copy(pendingTeams=state.pendingTeams+home,matchWorkspace=if(home)m.copy(homeChoice=id,homeSquads=emptyList())
                else m.copy(awayChoice=id,awaySquads=emptyList()))
        }
        val job=viewModelScope.launch(start=kotlinx.coroutines.CoroutineStart.LAZY){
            try{
                val squads=if(id.isEmpty())emptyList() else try{
                    jsonRows(clubRead(orgBase(w)+"/teams/"+safeId(id)+"/squads"))
                }catch(_:MissingClubPage){
                    // An uncached squad list must still allow the default active roster.
                    emptyList()
                }
                currentCoroutineContext().ensureActive()
                mutable.update{state->
                    val m=state.matchWorkspace
                    if(state.workspace?.org?.id!=w.org.id || state.workspace?.page!=WorkspacePage.MATCHES)state
                    else if(home && m.homeChoice==id)state.copy(matchWorkspace=m.copy(homeSquads=squads))
                    else if(!home && m.awayChoice==id)state.copy(matchWorkspace=m.copy(awaySquads=squads))
                    else state
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                currentCoroutineContext().ensureActive()
                Diagnostics.failure(Area.REFRESH,e)
                mutable.update{state->
                    val m=state.matchWorkspace
                    state.copy(error=describe(e),matchWorkspace=if(m.detail!=null)m else if(home)m.copy(homeChoice="") else m.copy(awayChoice=""))
                }
            }finally{
                if(squadJobs[home]===currentCoroutineContext()[kotlinx.coroutines.Job]){
                    squadJobs.remove(home)
                    mutable.update{it.copy(pendingTeams=it.pendingTeams-home)}
                }
            }
        }
        squadJobs[home]=job
        job.start()
    }
    fun updateMatch(row:JSONObject,body:JSONObject,back:()->Unit)=content("schedule") save@{
        val w=mutable.value.workspace?:return@save
        val id=row.getString("id")
        if(mutable.value.matchWorkspace.detail?.optString("id")!=id)return@save
        body.put("_before",JSONObject().put("revision",row.getLong("revision")))
        val result=submitClub(w,"editMatch",body,id,title="Match · "+activityTime(body.getString("scheduledStart")))
        if(result!=null){
            loadMatchDetail(w,id)
            mutable.update{it.copy(message="Match updated.")}
            back()
        }else if(mutable.value.drafts.any{it.target==id && it.kind=="editMatch" && it.problem.isBlank()})back()
    }
    fun scheduleMatch(body:JSONObject,onQueued:()->Unit={})=content("schedule") save@{
        if(mutable.value.pendingTeams.isNotEmpty())return@save
        clubCache.clear()
        val w=mutable.value.workspace?:return@save
        val m=mutable.value.matchWorkspace
        fun teamLabel(field:String)=m.teams.firstOrNull{it.optString("id")==body.optString(field)}?.optString("name") ?: "Team"
        val title=teamLabel("homeTeamId")+" vs "+teamLabel("awayTeamId")+" · "+activityTime(body.getString("scheduledStart"))
        val id=if(supportsChanges || !connected()){
            val before=mutable.value.drafts.map{it.id}.toSet()
            val saved=submitClub(w,"matches",body,title=title)
            if(saved==null){
                if(mutable.value.drafts.any{it.id !in before && it.kind=="matches" && it.organizationId==w.org.id && it.problem.isEmpty()})onQueued()
                return@save
            }
            saved
        }
            else JSONObject(api.authorized(orgBase(w)+"/matches","POST",body)).getString("id")
        clubStore.expire(requireNotNull(mutable.value.account).id)
        loadMatchWorkspace(w);loadMatchDetail(w,id);mutable.update{it.copy(message="Match scheduled.")}
    }
    private suspend fun loadMatchDetail(w:Workspace,id:String) {
        val path=orgBase(w)+"/matches/"+safeId(id)
        val detail=JSONObject(clubRead(path))
        val lineups=jsonRows(clubRead(path+"/lineups"))
        val officials=jsonRows(clubRead(path+"/officials"))
        val report=if(detail.optString("status") in setOf("IN_PROGRESS","INNINGS_BREAK","AWAITING_RESULT_APPROVAL","COMPLETED","CORRECTED_FINALIZED","SUSPENDED","ABANDONED")){
            try{JSONObject(clubRead(path+"/report?recentLimit=100"))}
            catch(e:ApiError){if(e.status !in setOf(404,405,422))throw e else null}
            catch(_:MissingClubPage){null}
        }else null
        val card=report?.optJSONObject("scorecard")?:JSONObject(clubRead(path+"/scorecard"))
        mutable.update{state->
            val old=state.matchWorkspace
            val newer=old.detail?.optString("id")==id && (old.scorecard?.optLong("revision")?:-1L)>card.optLong("revision")
            state.copy(matchWorkspace=old.copy(detail=if(newer)old.detail else detail,lineups=lineups,officials=officials,
                scorecard=if(newer)old.scorecard else card,lineupTeam=null,roster=emptyList(),report=if(newer)old.report else report))
        }
        warmLineups(w,detail)
    }
    private fun warmLineups(w:Workspace,detail:JSONObject){
        if(!connected() || detail.optString("status")!="SCHEDULED")return
        val account=mutable.value.account?.id?:return
        viewModelScope.launch{
            delay(800)
            for(side in listOf("home","away")){
                val state=mutable.value
                if(state.account?.id!=account || state.matchWorkspace.detail?.optString("id")!=detail.optString("id") || !connected())return@launch
                val base=orgBase(w)+"/teams/"+safeId(detail.getString(side+"_team_id"))
                try{
                    allRows(base+"/roster")
                    if(!detail.isNull(side+"_squad_id"))clubRead(base+"/squads/"+safeId(detail.getString(side+"_squad_id"))+"/players")
                }catch(e:CancellationException){throw e}
                catch(e:Exception){Diagnostics.failure(Area.REFRESH,e)}
            }
        }
    }
    suspend fun linkedClub(id:String):String?{
        val s=mutable.value
        val account=s.account?.id?:return null
        for(club in s.organizations){
            val path="organizations/"+safeId(club.id)+"/matches?limit=50&offset=0"
            val rows=try{jsonRows(clubStore.read(account,path,false))}catch(_:MissingClubPage){continue}
            if(rows.any{it.optString("id")==id} && mutable.value.account?.id==account)return club.id
        }
        return null
    }
    fun openMemberMatch(org:String,id:String,showClub:()->Unit)=run{
        val account=mutable.value.account?.id?:return@run
        loadOrganizations()
        val club=mutable.value.organizations.firstOrNull{it.id==safeId(org)}?:throw ApiError(403)
        val workspace=Workspace(club,WorkspacePage.MATCHES)
        loadMatchWorkspace(workspace)
        loadMatchDetail(workspace,safeId(id))
        if(mutable.value.account?.id==account)showClub()
    }
    fun openMatch(id:String)=browse("match:"+id,manual=mutable.value.matchWorkspace.detail!=null){
        mutable.value.workspace?.let{loadMatchDetail(it,id)}
    }
    fun matchBack()=refresh run@{
        cancelSquads()
        val w=mutable.value.workspace?:return@run
        val m=mutable.value.matchWorkspace
        when{
            m.recovered->mutable.update{it.copy(workspace=null,matchWorkspace=MatchWorkspace())}
            m.scoringOpen->mutable.update{it.copy(matchWorkspace=m.copy(scoringOpen=false,localScore=null,lease=null))}
            m.lineupTeam!=null->mutable.update{it.copy(matchWorkspace=m.copy(lineupTeam=null,roster=emptyList()))}
            w.fromTournament!=null->returnTournament(w,"Fixtures")
            m.detail!=null->{
                val updated=m.matches.map{row->
                    val card=m.scorecard
                    if(row.optString("id")!=m.detail.optString("id") || card==null || card.optLong("revision")<row.optLong("revision"))row
                    else {
                        val next=withClubScore(row,card)
                        m.venues.firstOrNull{it.optString("id")==m.detail.optString("venue_id")}?.let{next.put("venue_name",it.optString("name"))}
                        if(row.optString("home_team_id")!=m.detail.optString("home_team_id") || row.optString("away_team_id")!=m.detail.optString("away_team_id")){
                            for(side in listOf("home","away"))m.teams.firstOrNull{it.optString("id")==m.detail.optString(side+"_team_id")}?.let{team->next.put(side,team.optString("name")).put(side+"_name",team.optString("name"))}
                        }
                        for(key in listOf("toss_winner_id","toss_decision","visibility","scheduled_start","scheduled_end","venue_id","home_team_id","away_team_id","format","kind","team_size","overs","home_squad_id","away_squad_id"))if(m.detail.has(key))next.put(key,m.detail.opt(key))
                        next
                    }
                }
                val account=mutable.value.account
                val pos=updated.indexOfFirst{it.optString("id")==m.detail.optString("id")}
                if(account!=null && pos>=0)clubStore.rememberMatch(account.id,orgBase(w)+"/matches?limit=50&offset="+(pos/50*50),updated[pos])
                val list=MatchWorkspace(m.teams,m.venues,m.members,updated,offset=m.offset,more=m.more)
                mutable.update{it.copy(matchWorkspace=list)}
                val key=workspacePath(w)
                clubCache[key]?.let{clubCache[key]=it.copy(matches=list)}
                if(!clubCache.containsKey(key))clubCache[key]=ClubPage(w,list,null,System.currentTimeMillis())
            }
            else->navigateClub(Workspace(w.org,WorkspacePage.PLAYERS))
        }
    }
    fun openMatchReport()=refresh run@{
        val s=mutable.value
        val account=s.account?.id?:return@run
        val w=s.workspace?:return@run
        val id=s.matchWorkspace.detail?.optString("id")?:return@run
        if(s.matchWorkspace.recovered)return@run
        val key=account+"/"+w.org.id+"/"+id
        val hit=reports.get(key)?.takeIf{s.matchWorkspace.report==null && it.optLong("revision")==s.matchWorkspace.scorecard?.optLong("revision")}
        val report=hit?:try{JSONObject(clubRead(orgBase(w)+"/matches/"+safeId(id)+"/report?recentLimit=100",force=true))}
        catch(e:ApiError){
            if(e.status in setOf(401,403,404))mutable.update{now->
                if(now.account?.id==account && now.workspace?.org?.id==w.org.id && now.matchWorkspace.detail?.optString("id")==id)
                    now.copy(matchWorkspace=now.matchWorkspace.copy(report=null)) else now
            }
            throw e
        }
        require(report.getString("matchId")==id)
        mutable.update{now->
            val m=now.matchWorkspace
            if(now.account?.id!=account || now.workspace?.org?.id!=w.org.id || m.detail?.optString("id")!=id)now
            else if((m.report?.optLong("revision")?:-1L)>report.getLong("revision"))now
            else {
                reports.put(key,report)
                val card=report.optJSONObject("scorecard")?.takeIf{it.optLong("revision")>(m.scorecard?.optLong("revision")?:-1L)}
                now.copy(matchWorkspace=m.copy(report=report,scorecard=card?:m.scorecard,
                    detail=if(card==null)m.detail else JSONObject(m.detail.toString()).put("revision",card.optLong("revision")).put("status",card.optString("status"))))
            }
        }
    }
    fun editLineup(team:String)=refresh run@{
        val w=mutable.value.workspace?:return@run
        val m=mutable.value.matchWorkspace
        val d=m.detail?:return@run
        val squad=if(team==d.getString("home_team_id"))"home_squad_id" else "away_squad_id"
        val base=orgBase(w)+"/teams/"+safeId(team)
        val pending=mutable.value.drafts.filter{it.kind=="lineup" && it.target==d.optString("id") && it.problem.isBlank()}
        val selected=m.lineups.filter{row->pending.none{it.team==row.optString("team_id")}}+pending.flatMap{it.preview}
        val opposition=selected.filter{it.optString("team_id")!=team}.map{it.optString("player_id")}.toSet()
        val leaving=mutable.value.drafts.filter{it.kind=="endRoster" && it.team==team && it.problem.isEmpty()}.map{it.target}.toSet()
        val active=allRows(base+"/roster").filter{it.optString("id") !in leaving && it.isNull("left_at") && it.optString("player_id") !in opposition}
        val eligible=if(d.isNull(squad))active else {
            val squadId=d.getString(squad)
            val preview=mutable.value.drafts.firstOrNull{it.kind=="selection" && it.target==squadId && it.problem.isEmpty()}?.preview
            val ids=(preview?:jsonRows(clubRead(base+"/squads/"+safeId(squadId)+"/players"))).map{it.getString("id")}.toSet()
            active.filter{it.getString("player_id") in ids}
        }
        mutable.update{it.copy(matchWorkspace=m.copy(lineupTeam=team,roster=eligible))}
    }
    fun matchWrite(action:String,body:JSONObject=JSONObject(),id:String?=null,role:String?=null)=content run@{
        clubCache.clear()
        val w=mutable.value.workspace?:return@run
        val m=mutable.value.matchWorkspace
        val matchId=m.detail?.getString("id")?:return@run
        if(action=="ready" && mutable.value.drafts.any{it.kind=="lineup" && it.target==matchId})
            throw JournalConflict("Resolve the saved lineups before marking this match ready.")
        if(action=="lineup" && (changeVersion>=2 || !connected())){
            val team=m.teams.firstOrNull{it.optString("id")==m.lineupTeam}?.optString("name")?:"Team"
            val result=submitClub(w,"lineup",body,matchId,m,"Lineup · "+team+" · "+matchId.take(8))
            if(result==null){
                mutable.update{it.copy(matchWorkspace=it.matchWorkspace.copy(lineupTeam=null,roster=emptyList()))}
            }else{
                loadMatchDetail(w,matchId)
                mutable.update{it.copy(message="Lineup saved.")}
            }
            return@run
        }
        val path=orgBase(w)+"/matches/"+safeId(matchId)+when(action){
            "lineup"->"/lineups/"+safeId(requireNotNull(m.lineupTeam))
            "removeOfficial"->"/officials/"+safeId(requireNotNull(id))+"/"+requireNotNull(role).also{require(it in setOf("SCORER","UMPIRE","REFEREE","COMMENTATOR"))}
            else->"/"+action.also{require(it in setOf("officials","ready","toss","cancel","visibility"))}
        }
        val method=when(action){"lineup","visibility"->"PUT";"removeOfficial"->"DELETE";else->"POST"}
        api.authorized(path,method,if(method=="DELETE")null else body)
        if(action=="visibility")scores.remove("matches/$matchId/scorecard?full=true")
        clubStore.expire(requireNotNull(mutable.value.account).id)
        loadMatchDetail(w,matchId);mutable.update{it.copy(message="Match updated.")}
    }
    fun moveMatch(row:JSONObject,body:JSONObject)=content("moveMatch") save@{
        val w=mutable.value.workspace?:return@save
        val fixture=w.page==WorkspacePage.TOURNAMENTS
        val id=row.getString(if(fixture)"current_match_id" else "id")
        body.put("_before",JSONObject().put("revision",row.getLong("revision")))
        if(submitClub(w,"reschedule",body,id,title="Reschedule · "+activityTime(body.getString("scheduledStart")))!=null){
            if(fixture)loadTournament(w,requireNotNull(mutable.value.tournamentWorkspace.detail).getString("id"))
            else loadMatchDetail(w,id)
            mutable.update{it.copy(message="Schedule updated.")}
        }
    }
    fun enterScoring()=run{
        val s=mutable.value;val account=s.account?:return@run
        val id=s.matchWorkspace.detail?.getString("id")?:return@run
        val local=scoring.local(account.id,id)
        val marker=api.sessionMarker()
        val authorized=marker!=null && recovery.matchesSession(account.id,id,marker)
        mutable.update{it.copy(matchWorkspace=it.matchWorkspace.copy(scoringOpen=true,localScore=local,lease=if(local!=null && !authorized)JSONObject().put("currentDevice",false) else null))}
    }
    private suspend fun refreshLocal(account:String,id:String) {
        val local=scoring.local(account,id)
        mutable.update{s->
            val m=s.matchWorkspace
            if(s.account?.id!=account || m.detail?.optString("id")!=id || !m.scoringOpen)s
            else {
                val card=local?.snapshot?.scorecard?.let{JSONObject(it)}
                val d=m.detail
                val changed=if(card!=null && d!=null && card.getLong("revision")>=d.optLong("revision")){
                    JSONObject(d.toString()).put("revision",card.getLong("revision")).put("status",card.getString("status"))
                }else d
                s.copy(matchWorkspace=m.copy(localScore=local,scorecard=card?:m.scorecard,detail=changed))
            }
        }
    }
    suspend fun observeLocalScoring(account:String,id:String){
        scoring.changes().collect {
            try{refreshLocal(account,id)}
            catch(e:CancellationException){throw e}
            catch(e:Exception){
                Diagnostics.failure(Area.SYNC,e)
                mutable.update{state->if(state.account?.id==account && state.matchWorkspace.detail?.optString("id")==id)
                    state.copy(error="Could not load the saved score. Reopen the match before scoring.") else state}
            }
        }
    }
    fun authorizeScoring(reason:String?=null)=run{
        val s=mutable.value;val account=s.account?:return@run;val w=s.workspace?:return@run
        val id=s.matchWorkspace.detail?.getString("id")?:return@run
        try {
            val lease=scoring.prepare(account.id,w.org.id,id,reason)
            mutable.update{it.copy(matchWorkspace=it.matchWorkspace.copy(lease=lease))}
            if(lease.optBoolean("currentDevice")){recovery.save(account.id,w.org,mutable.value.matchWorkspace,requireNotNull(api.sessionMarker()));refreshRecovery()}
            if(!lease.optBoolean("currentDevice"))mutable.update{it.copy(message="Another session holds the scoring lease.")}
        }finally{refreshLocal(account.id,id);refreshRecovery()}
    }
    fun recordBall(delivery:Delivery)=run{
        val s=mutable.value;val account=s.account?:return@run
        val id=s.matchWorkspace.detail?.getString("id")?:return@run
        if(!recovery.matchesSession(account.id,id,api.sessionMarker()?:throw JournalConflict("Sign in again")))throw JournalConflict("Reauthorize this scoring device first")
        scoring.enqueue(account.id,id,delivery)
        refreshLocal(account.id,id)
        syncDeliveries(automatic=true)
        refreshRecovery()
    }
    fun syncBalls()=syncDeliveries(automatic=false)
    private fun syncDeliveries(automatic:Boolean){
        val s=mutable.value
        val account=s.account?:return
        val id=s.matchWorkspace.detail?.getString("id")?:return
        if(s.syncingMatch!=null || (!automatic && s.busy) || s.restoring)return
        if(automatic && (!connected() || s.matchWorkspace.localScore?.pending?.isNotEmpty()!=true))return
        mutable.update{it.copy(syncingMatch=id)}
        fun visible(state:CricketState)=state.account?.id==account.id &&
            state.matchWorkspace.detail?.optString("id")==id && state.matchWorkspace.scoringOpen
        viewModelScope.launch {
            try{
                val ok=scoring.sync(account.id,id)
                refreshLocal(account.id,id)
                refreshRecovery()
                mutable.update{state->when{
                    !visible(state)->state
                    !ok->state.copy(error="Sync conflict. Pending deliveries are saved. Review the journal.")
                    !automatic && state.matchWorkspace.localScore?.pending?.isEmpty()==true->state.copy(message="Deliveries synchronized.")
                    else->state
                }}
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                if(e is ApiError)Diagnostics.record(Area.SYNC,Outcome.RESPONSE,e.status,code=e.code)
                else Diagnostics.failure(Area.SYNC,e)
                mutable.update{if(visible(it) && !automatic)it.copy(error=describe(e)+" Check the saved journal.") else it}
            }finally{mutable.update{it.copy(syncingMatch=null)}}
        }
    }
    private fun localEdit(operation:suspend (String,String)->Unit)=run{
        val s=mutable.value
        val account=s.account?.id?:return@run
        val id=s.matchWorkspace.detail?.getString("id")?:return@run
        if(!recovery.matchesSession(account,id,api.sessionMarker()?:throw JournalConflict("Sign in again")))
            throw JournalConflict("Reauthorize this scoring device first")
        operation(account,id)
        refreshLocal(account,id)
        syncDeliveries(automatic=true)
        refreshRecovery()
    }
    fun startChaseOffline(striker:String,non:String)=localEdit{a,id->scoring.chase(a,id,striker,non)}
    fun queueUndo(revision:Long,reason:String)=localEdit{a,id->scoring.correct(a,id,revision,reason)}
    fun undoLocal(event:String)=localEdit{a,id->scoring.undoLocal(a,id,event)}
    suspend fun archivedScores(account:String,id:String)=scoring.archive(account,id)
    fun acceptServer(review:ScoreReview)=run{
        val s=mutable.value
        val a=s.account?.id?:return@run
        val id=s.matchWorkspace.detail?.getString("id")?:return@run
        scoring.acceptServer(a,id,review)
        refreshLocal(a,id)
        refreshRecovery()
        mutable.update{it.copy(message="Local events archived. Refresh authorization before scoring.")}
    }
    fun reconcileBalls(onReview:(ScoreReview)->Unit)=run{
        val s=mutable.value;val a=s.account?:return@run;val id=s.matchWorkspace.detail?.getString("id")?:return@run
        try{val message=scoring.reconcile(a.id,id,onReview);mutable.update{it.copy(message=message)}}
        finally{refreshLocal(a.id,id);refreshRecovery()}
    }
    fun scoreCommand(suffix:String,body:JSONObject)=run{
        clubCache.clear()
        val s=mutable.value;val account=s.account?:return@run;val w=s.workspace?:return@run
        val id=s.matchWorkspace.detail?.getString("id")?:return@run
        try{scoring.command(account.id,w.org.id,id,suffix,body)}finally{refreshLocal(account.id,id)}
        mutable.update{it.copy(message="Match state updated.")}
    }
    fun approveResult()=run{
        clubCache.clear()
        val s=mutable.value;val account=s.account?:return@run;val w=s.workspace?:return@run
        val m=s.matchWorkspace;val id=m.detail?.getString("id")?:return@run
        val card=m.scorecard?:return@run
        require(card.getString("status")=="AWAITING_RESULT_APPROVAL")
        if(scoring.local(account.id,id)?.pending?.isNotEmpty()==true)throw JournalConflict("Synchronize pending deliveries first.")
        api.forAccount(account.id,orgBase(w)+"/matches/"+safeId(id)+"/result/approve","POST",
            JSONObject().put("eventId",java.util.UUID.randomUUID().toString()).put("expectedRevision",card.getLong("revision")))
        loadMatchDetail(w,id);recentStats.evictAll();mutable.update{it.copy(recoverable=it.recoverable.filterNot{entry->entry.snapshot.matchId==id},message="Result approved.")}
    }
    suspend fun watchPrivateScore(account:String,org:String,id:String){
        var retry=1000L
        fun status(value:String){mutable.update{s->
            val m=s.matchWorkspace
            if(s.account?.id==account && s.workspace?.org?.id==org && m.detail?.optString("id")==id && !m.scoringOpen && !m.recovered)
                s.copy(matchWorkspace=m.copy(liveStatus=value)) else s
        }}
        try{
            while(currentCoroutineContext().isActive){
                if(!connected()){status("Saved score");delay(15000);continue}
                status("Connecting live scores")
                try{
                    api.scoreStream(account,org,id).collect{card->
                        retry=1000L
                        mutable.update{s->
                            val m=s.matchWorkspace
                            val d=m.detail
                            if(s.account?.id!=account || s.workspace?.org?.id!=org || d?.optString("id")!=id || m.scoringOpen || m.recovered)s
                            else if(card.getLong("revision")<(m.scorecard?.optLong("revision")?:-1L))s
                            else if(card.getLong("revision")==m.scorecard?.optLong("revision")) {
                                if(m.liveStatus=="Live connection")s else s.copy(matchWorkspace=m.copy(liveStatus="Live connection"))
                            }
                            else s.copy(matchWorkspace=m.copy(scorecard=card,detail=JSONObject(d.toString()).put("status",card.getString("status")).put("revision",card.getLong("revision")),liveStatus="Live connection"))
                        }
                    }
                }catch(e:CancellationException){throw e}
                catch(_:AccountChanged){status("Account changed");return}
                catch(e:ApiError){if(e.status in setOf(401,403,404)){status("Live access unavailable — refresh match");return}}
                catch(_:Exception){}
                status("Live connection interrupted · last received score")
                delay(retry);retry=(retry*2).coerceAtMost(30000L)
            }
        }finally{status("Last received score")}
    }
    suspend fun watchPublicScore(id:String){
        var summary:PublicPage?=null
        var reconnectAt=0L
        var backoff=2000L
        while(currentCoroutineContext().isActive){
            val status=mutable.value.detail?.optJSONObject("match")?.optString("status")
            val interval=publicScoreDelay(status)
            if(interval==0L)return
            if(connected() && android.os.SystemClock.elapsedRealtime()>=reconnectAt){
                try{
                    api.publicStream(id).takeWhile{
                        val current=mutable.value.detail?.optJSONObject("match")
                        current?.optString("id")==id && publicScoreDelay(current.optString("status"))>0L
                    }.collect{raw->
                        val revision=JSONObject(raw).getLong("revision")
                        val old=mutable.value.detail?.optJSONObject("match")?:return@collect
                        if(revision>old.getLong("revision")){
                            val next=readScore(safeId(id))
                            val match=next.getJSONObject("match")
                            if(match.getLong("revision")<revision)throw java.io.IOException("Stale score")
                            mutable.update{state->
                                val active=state.detail?.optJSONObject("match")
                                if(active?.optString("id")==id && active.optLong("revision")<=match.getLong("revision"))
                                    state.copy(detail=next,offline=false) else state
                            }
                        }else if(mutable.value.offline)mutable.update{it.copy(offline=false)}
                        backoff=2000L
                    }
                }catch(e:CancellationException){throw e}
                catch(e:ApiError){
                    if(e.status==404){
                        scores.remove("matches/$id/scorecard?full=true")
                        mutable.update{if(it.detail?.optJSONObject("match")?.optString("id")==id)it.copy(detail=null,error="Match is no longer public.") else it}
                        return
                    }
                }catch(_:Exception){}
                summary=null
                reconnectAt=android.os.SystemClock.elapsedRealtime()+backoff
                backoff=(backoff*2).coerceAtMost(60000L)
            }else delay(interval)
            if(!connected()){
                mutable.update{it.copy(offline=true)}
                continue
            }
            try{
                // Check the lightweight score before asking for the full delivery history.
                val path="matches/"+safeId(id)+"/scorecard"
                val page=api.publicPage(path,summary)
                val previous=summary
                summary=page
                if(previous?.body==page.body && !mutable.value.offline)continue
                val current=mutable.value.detail?.optJSONObject("match")?:return
                if(current.optString("id")!=id)return
                val latest=JSONObject(page.body).getJSONObject("match")
                if(latest.optLong("revision")==current.optLong("revision") && latest.optString("status")==current.optString("status")){
                    if(mutable.value.offline)mutable.update{it.copy(offline=false)}
                    continue
                }
                summary=null
                val next=readScore(safeId(id))
                if(mutable.value.offline)mutable.update{it.copy(offline=false)}
                mutable.update{s->
                    val old=s.detail?.optJSONObject("match")
                    val new=next.optJSONObject("match")
                    if(s.detail!==next && old!=null && new!=null && old.optString("id")==id && new.optString("id")==id && new.optLong("revision")>=old.optLong("revision"))s.copy(detail=next) else s
                }
            }catch(e:CancellationException){throw e}
            catch(e:ApiError){if(e.status==404){scores.remove("matches/$id/scorecard?full=true");mutable.update{s->if(s.detail?.optJSONObject("match")?.optString("id")==id)s.copy(detail=null,error="Match is no longer public.") else s};return}}
            catch(_:Exception){}
        }
    }
    private suspend fun loadTournamentList(w:Workspace,append:Boolean=false){
        val previous=mutable.value.tournamentWorkspace
        val offset=if(append)previous.offset+50 else 0
        val rows=jsonRows(clubRead(orgBase(w)+"/tournaments?limit=50&offset=$offset"))
        val teams=try{allRows(orgBase(w)+"/teams")}catch(_:MissingClubPage){emptyList()};val venues=try{allRows(orgBase(w)+"/venues")}catch(_:MissingClubPage){emptyList()}
        mutable.update{it.copy(workspace=w.copy(loaded=true),tournamentWorkspace=TournamentWorkspace(
            if(append)previous.tournaments+rows else rows,offset,rows.size==50,teams=teams,venues=venues))}
    }
    private suspend fun loadTournament(w:Workspace,id:String,append:Boolean=false,force:Boolean=false){
        val p=orgBase(w)+"/tournaments/"+safeId(id)
        val previous=mutable.value.tournamentWorkspace
        val offset=if(append)previous.fixtureOffset+50 else 0
        val detail=JSONObject(clubRead(p,force))
        val entries=jsonRows(clubRead(p+"/entries",force))
        val fixtures=jsonRows(clubRead(p+"/fixtures?limit=50&offset=$offset",force))
        val standings=if(detail.getString("competition_type")=="KNOCKOUT")emptyList() else jsonRows(clubRead(p+"/standings",force))
        mutable.update{it.copy(tournamentWorkspace=previous.copy(detail=detail,entries=entries,tournaments=previous.tournaments.map{if(it.optString("id")==id)detail else it},
            fixtures=if(append)previous.fixtures+fixtures else fixtures,standings=standings,fixtureOffset=offset,moreFixtures=fixtures.size==50,attempts=null))}
    }
    fun tournamentOpen(id:String)=refresh run@{mutable.value.workspace?.let{loadTournament(it,id,force=true)}}
    fun tournamentBack()=refresh run@{
        val w=mutable.value.workspace?:return@run
        val t=mutable.value.tournamentWorkspace
        if(t.attempts!=null)mutable.update{it.copy(tournamentWorkspace=t.copy(attempts=null))}
        else if(t.detail!=null){
            mutable.update{it.copy(tournamentWorkspace=TournamentWorkspace(t.tournaments,t.offset,t.more,teams=t.teams,venues=t.venues))}
            if(t.offset==0 && !clubCache.containsKey(workspacePath(w)))loadWorkspace(w)
        }
        else navigateClub(Workspace(w.org))
    }
    fun tournamentRefresh(more:Boolean=false)=refresh run@{
        val w=mutable.value.workspace?:return@run
        val id=mutable.value.tournamentWorkspace.detail?.optString("id")
        if(id==null)loadTournamentList(w,more) else loadTournament(w,id,more,force=!more)
    }
    fun tournamentTeam(id:String)=refresh run@{
        val w=mutable.value.workspace?:return@run
        val squads=jsonRows(clubRead(orgBase(w)+"/teams/"+safeId(id)+"/squads",true))
        mutable.update{it.copy(tournamentWorkspace=it.tournamentWorkspace.copy(selectedTeam=id,squads=squads))}
    }
    fun tournamentWrite(action:String,body:JSONObject=JSONObject(),target:String?=null)=content run@{
        clubCache.clear()
        val w=mutable.value.workspace?:return@run
        val p=orgBase(w)+"/tournaments"
        if(action=="create"){
            val id=if(supportsChanges || !connected())submitClub(w,"tournaments",body)?:return@run
                else JSONObject(api.authorized(p,"POST",body)).getString("id")
            clubStore.expire(requireNotNull(mutable.value.account).id)
            loadTournamentList(w);loadTournament(w,id)
        }else{
            val id=mutable.value.tournamentWorkspace.detail?.getString("id")?:return@run
            if(action=="entries" && (changeVersion>=2 || !connected())){
                val t=mutable.value.tournamentWorkspace
                val name=t.teams.firstOrNull{it.optString("id")==body.optString("teamId")}?.optString("name")?:"Team"
                if(submitClub(w,"entry",body,id,title=name+" · "+t.detail?.optString("name"))!=null){
                    loadTournament(w,id)
                    mutable.update{it.copy(message="Team submitted for review.")}
                }
                return@run
            }
            if(action in tournamentChanges && (action in managementEdits || changeVersion>=4 || !connected())){
                val t=mutable.value.tournamentWorkspace
                val d=requireNotNull(t.detail)
                val label=when(action){
                    "editTournament","editEntry","removeEntry"->{
                        body.put("_before",JSONObject().put("version",d.getString("progressVersion")))
                        if(target!=null)body.put("_scope",target)
                        when(action){"editTournament"->"Edit rules";"editEntry"->"Edit registration";else->"Remove registration"}
                    }
                    "schedule"->{
                        val fixture=t.fixtures.first{it.getString("id")==target}
                        body.put("_scope",target).put("_before",JSONObject().put("attempt",fixture.opt("current_match_id")?:JSONObject.NULL))
                        "Schedule · "+fixture.optString("home_name")+" v "+fixture.optString("away_name")
                    }
                    "review"->{
                        body.put("_scope",target)
                        (if(body.getBoolean("approve"))"Approve · " else "Reject · ")+t.entries.first{it.getString("team_id")==target}.optString("name")
                    }
                    else->{
                        val version=d.optString("progressVersion")
                        if(action in progressChanges && connected()){
                            val fresh=JSONObject(clubRead(p+"/"+safeId(id),true))
                            if(fresh.optString("progressVersion")!=version || fresh.optString("status")!=d.optString("status")){
                                loadTournament(w,id,force=true)
                                mutable.update{it.copy(message="Tournament refreshed. Review the changes and confirm again.")}
                                return@run
                            }
                        }
                        if(version.isBlank())throw JournalConflict("Refresh the tournament online before changing rounds.")
                        if(mutable.value.drafts.any{it.target==id || it.kind=="selection" && t.entries.any{row->row.optString("squad_id")==it.target}})
                            throw JournalConflict("Sync the entries, squads and fixtures first.")
                        body.put("_before",JSONObject().put("version",version))
                        action.replaceFirstChar{it.uppercase()}
                    }
                }
                if(submitClub(w,action,body,id,title=label+" · "+d.optString("name"))!=null){
                    loadTournament(w,id,force=true)
                    mutable.update{it.copy(message=if(action=="editEntry")"Entry updated. Review it for approval." else "Tournament saved.")}
                }else if(connected() && mutable.value.drafts.any{it.kind==action && it.target==id && it.problem.isNotEmpty()}){
                    loadTournament(w,id,force=true)
                }
                return@run
            }
            val suffix=when(action){
                "review"->"entries/"+safeId(requireNotNull(target))+"/review"
                "schedule"->"fixtures/"+safeId(requireNotNull(target))+"/schedule"
                else->action.also{require(it in setOf("entries","generate","advance","finish","visibility"))}
            }
            api.authorized(p+"/"+safeId(id)+"/"+suffix,if(action=="visibility")"PUT" else "POST",body)
            clubStore.expire(requireNotNull(mutable.value.account).id)
            loadTournament(w,id)
        }
        mutable.update{it.copy(message="Tournament saved.")}
    }
    fun tournamentAttempts(fixture:String)=refresh run@{
        val w=mutable.value.workspace?:return@run
        val id=mutable.value.tournamentWorkspace.detail?.getString("id")?:return@run
        val rows=jsonRows(clubRead(orgBase(w)+"/tournaments/"+safeId(id)+"/fixtures/"+safeId(fixture)+"/attempts"))
        mutable.update{it.copy(tournamentWorkspace=it.tournamentWorkspace.copy(attempts=rows))}
    }
    fun tournamentMatch(id:String)=run{
        val w=mutable.value.workspace?:return@run
        val matches=Workspace(w.org,WorkspacePage.MATCHES,fromTournament=mutable.value.tournamentWorkspace.detail?.optString("id"))
        loadMatchWorkspace(matches);loadMatchDetail(matches,id)
    }
    fun publicTournament(id:String,offset:Int=0)=refresh run@{
        val safe=safeId(id)
        require(offset in 0..100000)
        val d=try{JSONObject(api.publicGet("tournaments/$safe?limit=50&offset=$offset"))}
        catch(e:ApiError){if(e.status==404)mutable.update{it.copy(publicTournamentDetail=null,detail=null)};throw e}
        require(d.getJSONObject("tournament").getString("id")==safe)
        d.put("fixtureOffset",offset)
        mutable.update{it.copy(publicTournamentDetail=d)}
    }
    fun closePublicTournament(){cancelRefresh();mutable.update{it.copy(publicTournamentDetail=null,detail=null)}}
    private suspend fun fetchInsights(i:Insights,append:Boolean=false){
        val base="organizations/"+safeId(i.org)
        val offset=if(append)i.offset+50 else 0
        val filters=(if(i.format.isNotBlank())"&format="+i.format.also{require(it in setOf("T5","T10","T20","ODI","CUSTOM","SHORT_PITCH"))}else "")+
            (i.tournament?.let{"&tournament="+safeId(it)}?:"")
        val next=when(i.kind){
            "PLAYER","TEAM"->{
                val path=base+"/"+(if(i.kind=="PLAYER")"players" else "teams")+"/"+safeId(requireNotNull(i.id))
                val response=if(append)null else JSONObject(clubRead(path+"/statistics?"+if(i.kind=="PLAYER")"includeHistory=true"+filters else filters.removePrefix("&")))
                val stats=response?.optJSONObject("stats")?:response?:i.stats
                val history=if(i.kind=="PLAYER")response?.optJSONArray("history")?.let{jsonRows(it.toString())}
                    ?:jsonRows(clubRead(path+"/match-history?limit=50&offset=$offset")) else emptyList()
                val comparison=if(i.kind=="PLAYER" && i.comparisonId!=null)
                    JSONObject(clubRead(base+"/players/"+safeId(i.comparisonId)+"/statistics?"+filters.removePrefix("&")))
                    else null
                i.copy(stats=stats,history=if(append)i.history+history else history,offset=offset,more=history.size==50,comparison=comparison)
            }
            "AUDIT"->{
                val resource=if(i.query.isEmpty())"" else "&resourceType="+i.query.also{require(Regex("[A-Z_]{1,40}").matches(it))}
                val rows=jsonRows(clubRead(base+"/audit?limit=50&offset=$offset"+resource))
                i.copy(rows=if(append)(i.rows+rows).distinctBy{it.getString("id")}else rows,offset=offset,more=rows.size==50)
            }
            "LEADERS"->{
                require(i.metric in setOf("RUNS","WICKETS","FOURS","SIXES"))
                val rows=jsonRows(clubRead(base+"/leaderboards?metric="+i.metric+"&limit=50&offset=$offset"+filters))
                i.copy(rows=if(append)i.rows+rows else rows,offset=offset,more=rows.size==50)
            }
            "SEARCH"->{
                if(i.query.trim().length !in 2..120) i.copy(rows=emptyList(),teams=emptyList(),more=false)
                else {
                    val q=java.net.URLEncoder.encode(i.query.trim(),"UTF-8")
                    val r=JSONObject(clubRead(base+"/search?q=$q&limit=50&offset=$offset"))
                    val players=jsonRows(r.getJSONArray("players").toString());val teams=jsonRows(r.getJSONArray("teams").toString())
                    i.copy(rows=if(append)i.rows+players else players,teams=if(append)i.teams+teams else teams,offset=offset,more=players.size==50 || teams.size==50)
                }
            }
            else->error("Unknown insight")
        }
        if(!append && i.kind in setOf("PLAYER","TEAM") && i.format.isEmpty() && i.comparisonId==null && i.tournament==null)
            recentStats.put(i.org+"/"+i.kind+"/"+i.id,android.os.SystemClock.elapsedRealtime() to next)
        mutable.update{it.copy(insights=next)}
    }
    fun openInsights(kind:String,id:String?=null,title:String="Statistics",tournament:String?=null)=refresh run@{
        val org=mutable.value.workspace?.org?.id?:return@run
        val request=Insights(org,title,kind,id,tournament=tournament)
        if(kind in setOf("PLAYER","TEAM")){
            val cached=recentStats.get("$org/$kind/$id")
            val fresh=cached?.takeIf{android.os.SystemClock.elapsedRealtime()-it.first<30000L}?.second
            mutable.update{it.copy(insights=fresh?.copy(title=title)?:request)}
            if(fresh!=null)return@run
        }
        fetchInsights(request)
    }
    fun filterInsights(format:String?=null,metric:String?=null,query:String?=null,more:Boolean=false)=refresh run@{
        val i=mutable.value.insights?:return@run
        fetchInsights(i.copy(format=format?:i.format,metric=metric?:i.metric,query=query?:i.query),more)
    }
    fun findComparison(query:String)=refresh run@{
        val i=mutable.value.insights?.takeIf{it.kind=="PLAYER"}?:return@run
        val term=query.trim()
        require(term.length in 2..120)
        val encoded=java.net.URLEncoder.encode(term,"UTF-8")
        val result=JSONObject(clubRead("organizations/"+safeId(i.org)+"/search?q=$encoded&limit=50"))
        val rows=jsonRows(result.getJSONArray("players").toString()).filter{it.optString("id")!=i.id}
        val keep=rows.any{it.optString("id")==i.comparisonId}
        mutable.update{state->if(state.insights==i)state.copy(insights=i.copy(comparisonQuery=term,comparisonCandidates=rows,
            comparisonId=if(keep)i.comparisonId else null,comparison=if(keep)i.comparison else null))else state}
    }
    fun comparePlayer(id:String)=refresh run@{
        val i=mutable.value.insights?.takeIf{it.kind=="PLAYER"}?:return@run
        require(id!=i.id && i.comparisonCandidates.any{it.optString("id")==id})
        val filters=listOfNotNull(i.format.takeIf{it.isNotBlank()}?.let{"format="+it.also{f->require(f in setOf("T5","T10","T20","ODI","CUSTOM","SHORT_PITCH"))}},
            i.tournament?.let{"tournament="+safeId(it)}).joinToString("&")
        val stats=JSONObject(clubRead("organizations/"+safeId(i.org)+"/players/"+safeId(id)+"/statistics?"+filters))
        mutable.update{state->if(state.insights==i)state.copy(insights=i.copy(comparisonId=id,comparison=stats))else state}
    }
    fun clearComparison(){cancelRefresh();mutable.update{state->state.copy(insights=state.insights?.copy(comparisonId=null,comparison=null))}}
    fun closeInsights(){cancelRefresh();mutable.update{it.copy(insights=null)}}
    private suspend fun fetchAwards(org:String,kind:String,id:String,admin:Boolean){
        require(kind in setOf("matches","tournaments"))
        val base="organizations/"+safeId(org)
        val path=base+"/"+kind+"/"+safeId(id)+"/awards"
        val rows=jsonRows(clubRead(path,force=true))
        val players=if(admin)jsonRows(clubRead("$path?candidates=true",force=true)).filter{it.has("matches")} else emptyList()
        mutable.update{it.copy(awards=AwardPanel(org,kind,id,admin,rows,players))}
    }
    fun openAwards(kind:String,id:String)=refresh run@{
        val w=mutable.value.workspace?:return@run
        fetchAwards(w.org.id,kind,id,w.org.role in setOf("OWNER","ADMIN"))
    }
    fun saveAward(player:String,reason:String,revoke:String?=null)=content run@{
        val a=mutable.value.awards?:return@run
        val base="organizations/"+safeId(a.org)
        val body=JSONObject().put("reason",reason.trim())
        val path=if(revoke==null){body.put("playerId",safeId(player));base+"/"+a.kind+"/"+safeId(a.id)+"/awards"}
            else base+"/awards/"+safeId(revoke)+"/revoke"
        api.authorized(path,"POST",body)
        fetchAwards(a.org,a.kind,a.id,a.admin);mutable.update{it.copy(message="Award updated.")}
    }
    fun closeAwards(){cancelRefresh();mutable.update{it.copy(awards=null)}}
    fun openPhoto(type:String,id:String?=null,title:String="Profile photo")=refresh run@{
        val s=mutable.value;val a=s.account?:return@run
        val path=if(type=="SELF")"users/me/photo" else {
            require(type in setOf("PLAYER","TEAM","VENUE"))
            "organizations/"+safeId(requireNotNull(s.workspace).org.id)+"/photos/"+type+"/"+safeId(requireNotNull(id))
        }
        val own=type=="PLAYER" && s.workspace?.rows?.any{it.optString("id")==id && it.optBoolean("mine")}==true
        val edit=type=="SELF" || own || s.workspace?.org?.role in setOf("OWNER","ADMIN")
        val row=s.workspace?.rows?.firstOrNull{it.optString("id")==id || it.optString("player_id")==id}
        val expected=row!=null && !row.isNull("photo_version") && row.optString("photo_version").isNotBlank()
        val empty=type!="SELF" && row!=null && row.has("photo_version") && !expected
        val cached=empty || (type=="SELF" && (s.extras.portraitChecked || !connected()))
        val panel=PhotoPanel(a.id,path,title,if(cached && type=="SELF")s.extras.portrait else null,edit,loading=!cached,revision=if(type=="SELF")api.portraitRevision(a.id) else -1L,name=if(type=="SELF")a.name else title,expected=expected || (type=="SELF" && s.extras.portrait!=null))
        val waiting=if(type!="SELF" && id!=null && s.drafts.any{it.kind=="photo" && it.target==id})clubStore.savedPhoto(a.id,id) else null
        if(waiting!=null){
            val bytes=if(waiting.has("image"))android.util.Base64.decode(waiting.getString("image"),android.util.Base64.NO_WRAP) else null
            mutable.update{it.copy(photo=panel.copy(bytes=bytes,expected=bytes!=null,loading=false))}
        }else{
            mutable.update{it.copy(photo=panel)}
            if(!cached)readPhoto(panel)
        }
    }
    // Bound concurrent thumbnail work and share the cached result across duplicate list rows.
    private val previewLocks=Array(12){kotlinx.coroutines.sync.Mutex()}
    suspend fun thumbnail(account:String,path:String,version:String):android.graphics.Bitmap? {
        val cacheKey="$account/$path/$version"
        previews.get(cacheKey)?.let{return it}
        delay(90)
        val lock=previewLocks[(cacheKey.hashCode() and Int.MAX_VALUE)%previewLocks.size]
        lock.lock()
        return try{loadThumbnail(account,path,version)}finally{lock.unlock()}
    }
    private suspend fun loadThumbnail(account:String,path:String,version:String):android.graphics.Bitmap? {
        val key="$account/$path/$version"
        previews.get(key)?.let{return it}
        return try{
            val data=clubStore.preview(account,path,version,connected())?:return null
            val bitmap=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default){
                val bounds=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
                android.graphics.BitmapFactory.decodeByteArray(data,0,data.size,bounds)
                if(bounds.outWidth !in 1..1024 || bounds.outHeight !in 1..1024)return@withContext null
                bounds.inJustDecodeBounds=false
                while(maxOf(bounds.outHeight,bounds.outWidth)/bounds.inSampleSize.coerceAtLeast(1)>256)
                    bounds.inSampleSize=bounds.inSampleSize.coerceAtLeast(1)*2
                android.graphics.BitmapFactory.decodeByteArray(data,0,data.size,bounds)
            }?:return null
            if(mutable.value.account?.id!=account)return null
            previews.put(key,bitmap)
            bitmap
        }catch(e:CancellationException){throw e}
        catch(e:Exception){Diagnostics.failure(Area.MEDIA,e);null}
    }
    private suspend fun photoChanged(path:String,available:Boolean){
        mutable.value.account?.let{clubStore.expire(it.id)}
        if(path=="users/me/photo")return
        clubCache.clear()
        val id=path.substringAfterLast("/")
        mutable.update{state->
            val w=state.workspace?:return@update state
            state.copy(workspace=w.copy(rows=w.rows.map{row->
                if(row.optString("id")!=id && row.optString("player_id")!=id)row else JSONObject(row.toString()).put("photo_version",if(available)System.nanoTime().toString() else JSONObject.NULL)
            }))
        }
    }
    private suspend fun readPhoto(panel:PhotoPanel){
        try{
            val data=if(!panel.expected && panel.path!="users/me/photo")api.preview(panel.account,panel.path) else api.photo(panel.account,panel.path)
            val revision=if(panel.path=="users/me/photo")api.portraitRevision(panel.account) else -1L
            mutable.update{if(it.photo===panel)it.copy(photo=panel.copy(bytes=data,loading=false,revision=revision)) else it}
        }catch(e:CancellationException){throw e}
        catch(e:Exception){
            if(e is AccountChanged || (e is ApiError && e.status in setOf(401,403,404))){
                mutable.update{if(it.photo===panel)it.copy(photo=null) else it}
                throw e
            }
            Diagnostics.failure(Area.MEDIA,e)
            mutable.update{if(it.photo===panel)it.copy(photo=panel.copy(loading=false,failed=panel.expected)) else it}
        }
    }
    fun retryPhoto()=refresh {
        val previous=mutable.value.photo?:return@refresh
        if(!previous.failed || previous.account!=mutable.value.account?.id)return@refresh
        val panel=previous.copy(loading=true,failed=false)
        mutable.update{it.copy(photo=panel)}
        readPhoto(panel)
    }
    private suspend fun queueClubPhoto(panel:PhotoPanel,bytes:ByteArray?):Boolean {
        if(panel.path=="users/me/photo"){
            if(panel.revision<0){
                if(!connected())throw JournalConflict("Refresh Account online once to enable offline photo changes.")
                return false
            }
            val key=clubStore.queuePortrait(panel.account,panel.revision,bytes)
            updateDrafts(panel.account)
            val saved=if(connected() && changeVersion>=5)clubStore.flush(panel.account,changeVersion)[key] else null
            if(saved!=null)serverHasPhoto=bytes!=null
            updateDrafts(panel.account)
            val problem=mutable.value.drafts.firstOrNull{it.id==key}?.problem
            mutable.update{it.copy(message=when{
                !problem.isNullOrEmpty()->problem
                saved==null->"Profile photo change saved on this device"
                bytes==null->"Photo removed."
                else->"Photo saved."
            })}
            return true
        }
        if(connected() && changeVersion<4)return false
        val w=mutable.value.workspace?:throw AccountChanged()
        val target=panel.path.substringAfterLast("/")
        val type=panel.path.substringBeforeLast("/").substringAfterLast("/")
        val row=w.rows.firstOrNull{it.optString("id")==target || it.optString("player_id")==target}
            ?:throw JournalConflict("Open the photo from the club directory.")
        val body=JSONObject().put("type",type).put("_before",JSONObject().put("version",row.opt("photo_version")?:JSONObject.NULL))
        if(bytes==null)body.put("delete",true)
        else body.put("image",android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP))
        val label=(if(bytes==null)"Remove photo · " else "Upload photo · ")+panel.name
        val saved=submitClub(w,"photo",body,target,title=label)
        if(saved!=null || mutable.value.drafts.any{it.kind=="photo" && it.target==target && it.problem.isEmpty()}){
            mutable.update{it.copy(photo=panel.copy(bytes=bytes,failed=false,loading=false,expected=bytes!=null))}
        }
        if(saved!=null){
            loadWorkspace(w)
            mutable.update{it.copy(message=if(bytes==null)"Photo removed." else "Photo saved.")}
        }
        return true
    }
    fun uploadPhoto(uri:android.net.Uri)=content("photoUpload") run@{
        val p=mutable.value.photo?:return@run
        require(mutable.value.account?.id==p.account && p.canEdit)
        val input=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
            val resolver=getApplication<Application>().contentResolver
            prepareUpload(resolver,uri)
        }
        if(queueClubPhoto(p,input.first))return@run
        val updated=api.photo(p.account,p.path,"PUT",input.first,input.second) ?: api.photo(p.account,p.path)
        photoChanged(p.path,updated!=null)
        mutable.update{it.copy(photo=p.copy(bytes=updated,failed=false,loading=false,expected=updated!=null),extras=if(p.path=="users/me/photo")it.extras.copy(portrait=updated,portraitChecked=true) else it.extras,message="Photo saved.")}
    }
    fun removePhoto()=run{
        val p=mutable.value.photo?:return@run
        require(mutable.value.account?.id==p.account && p.canEdit)
        if(queueClubPhoto(p,null))return@run
        api.photo(p.account,p.path,"DELETE")
        photoChanged(p.path,false)
        mutable.update{it.copy(photo=p.copy(bytes=null,expected=false,failed=false,loading=false),extras=if(p.path=="users/me/photo")it.extras.copy(portrait=null,portraitChecked=true) else it.extras,message="Photo removed.")}
    }
    fun closePhoto(){cancelRefresh();mutable.update{it.copy(photo=null)}}
    fun dismiss(){mutable.update{it.copy(message=null,error=null)}}
}

// Persist only public list fields. Never transfer private report or player details into this cache.
internal fun mergePublicScores(page:PublicPage,known:List<JSONObject>):PublicPage{
    val byId=known.associateBy{it.optString("id")}
    val rows=JSONArray(page.body)
    var changed=false
    for(i in 0 until rows.length()){
        val row=rows.getJSONObject(i)
        val source=byId[row.getString("id")]?:continue
        if(row.optString("status")!=source.optString("status") ||
            row.optString("home")!=source.optString("home") || row.optString("away")!=source.optString("away"))continue
        val revision=source.optLong("revision")
        if(revision<row.optLong("revision"))continue
        val newer=revision>row.optLong("revision")
        for(field in listOf("homeScore","awayScore","result")){
            val missing=row.isNull(field) || row.optString(field).isBlank()
            if(!newer && !missing)continue
            if(!source.isNull(field) && source.optString(field).isNotBlank()){
                row.put(field,source.get(field))
                changed=true
            }else if(newer)row.remove(field)
        }
        if(newer){
            row.put("revision",revision)
            changed=true
        }
    }
    return if(changed)page.copy(body=rows.toString()) else page
}

internal fun sameDirectoryRecord(page:WorkspacePage,original:JSONObject,current:JSONObject):Boolean {
    if(original.optString("id")!=current.optString("id") || current.optBoolean("localPending"))return false
    val fields=when(page){
        WorkspacePage.PLAYERS->listOf("display_name","playing_role","batting_style","bowling_style")
        WorkspacePage.TEAMS->listOf("name","description")
        WorkspacePage.VENUES->listOf("name","surface","address")
        else->return false
    }
    return fields.all{original.opt(it)==current.opt(it)}
}
