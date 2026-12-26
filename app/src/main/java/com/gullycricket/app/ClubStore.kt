package com.gullycricket.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.gullycricket.app.data.*
import com.gullycricket.app.offline.JournalConflict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.IOException
import java.util.UUID

data class ClubDraft(val id:String,val club:String,val kind:String,val title:String,val problem:String="",val target:String="",val team:String="",val preview:List<JSONObject> = emptyList(),val organizationId:String="")
class MissingClubPage:IOException()

// Private database, excluded from Android backups. Never share pages or receipts between origins or accounts.
internal class ClubStore(context:Context,private val api:ApiClient,private val origin:String):
    SQLiteOpenHelper(context,java.io.File(context.noBackupFilesDir,"clubs.db").absolutePath,null,1){
    private val vault=SessionStore(context,origin)
    private val syncLock=Mutex()
    override fun onCreate(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE pages(owner TEXT,path TEXT,body TEXT,stamp INTEGER,PRIMARY KEY(owner,path))")
        db.execSQL("CREATE TABLE changes(owner TEXT,id TEXT PRIMARY KEY,org TEXT,club TEXT,kind TEXT,title TEXT,body TEXT,problem TEXT DEFAULT '')")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int)=Unit
    private fun owner(account:String)=origin+"#"+safeId(account)
    private fun cached(account:String,path:String)=readableDatabase.rawQuery("SELECT body,stamp FROM pages WHERE owner=? AND path=?",arrayOf(owner(account),path)).use{
        if(it.moveToFirst())it.getString(0) to it.getLong(1) else null
    }
    private fun save(account:String,path:String,raw:String){
        if(raw.toByteArray().size>1400000)return
        writableDatabase.execSQL("INSERT OR REPLACE INTO pages VALUES(?,?,?,?)",arrayOf(owner(account),path,raw,System.currentTimeMillis()))
    }
    suspend fun preview(account:String,path:String,version:String,online:Boolean):ByteArray?=withContext(Dispatchers.IO){
        val key="$path?thumbnail=$version"
        val body=cached(account,key)?.first
        if(body!=null)return@withContext android.util.Base64.decode(body,android.util.Base64.NO_WRAP)
        if(!online)return@withContext null
        val data=api.preview(account,path)?:return@withContext null
        writableDatabase.delete("pages","owner=? AND path LIKE ?",arrayOf(owner(account),"$path?thumbnail=%"))
        save(account,key,android.util.Base64.encodeToString(data,android.util.Base64.NO_WRAP))
        data
    }
    suspend fun expire(account:String)=withContext(Dispatchers.IO){
        writableDatabase.execSQL("UPDATE pages SET stamp=0 WHERE owner=?",arrayOf(owner(account)))
    }
    suspend fun wipe(account:String)=withContext(Dispatchers.IO){
        writableDatabase.delete("pages","owner=?",arrayOf(owner(account)))
    }
    suspend fun read(account:String,path:String,online:Boolean,force:Boolean=false,fallback:()->Unit={}):String=withContext(Dispatchers.IO){
        require(path=="organizations" || path.startsWith("organizations/"))
        val old=cached(account,path)
        val ttl=when{
            path.contains("/matches") || path.contains("/tournaments")->45000L
            path.contains("/statistics")->120000L
            else->300000L
        }
        if(!online || (!force && old!=null && System.currentTimeMillis()-old.second in 0 until ttl)){
            if(!online)fallback()
            return@withContext old?.first?:throw MissingClubPage()
        }
        val raw=try{api.clubRead(account,path)}
        catch(e:ApiError){
            if(e.status==403 || e.status==404){
                writableDatabase.delete("pages","owner=? AND path=?",arrayOf(owner(account),path))
            }
            if(e.status<500 || old==null)throw e
            fallback()
            return@withContext old.first
        }catch(e:IOException){
            if(e is AccountChanged || old==null)throw e
            fallback()
            return@withContext old.first
        }
        if(path.contains("/matches?"))return@withContext storeMatchList(account,path,raw)
        val body=raw
        if(path=="organizations"){
            val allowed=jsonRows(body).map{it.getString("id")}.toSet()
            val invalid=readableDatabase.rawQuery("SELECT DISTINCT substr(path,15,36) FROM pages WHERE owner=? AND path LIKE 'organizations/%'",arrayOf(owner(account))).use{
                buildList{while(it.moveToNext())if(it.getString(0) !in allowed)add(it.getString(0))}
            }
            invalid.forEach{writableDatabase.delete("pages","owner=? AND path LIKE ?",arrayOf(owner(account),"organizations/$it/%"))}
        }
        save(account,path,body)
        body
    }

    // Fetch outside the transaction, then merge with the latest saved scores under the write lock.
    private fun storeMatchList(account:String,path:String,raw:String):String{
        val db=writableDatabase
        db.beginTransaction()
        try{
            val previous=cached(account,path)?.let{jsonRows(it.first).associateBy{row->row.optString("id")}}
            val body=if(previous==null)raw else org.json.JSONArray(jsonRows(raw).map{
                mergeClubMatch(it,previous[it.optString("id")])
            }).toString()
            save(account,path,body)
            db.setTransactionSuccessful()
            return body
        }finally{db.endTransaction()}
    }

    suspend fun rememberMatch(account:String,path:String,row:JSONObject)=withContext(Dispatchers.IO){
        val db=writableDatabase
        db.beginTransaction()
        try{
            val old=cached(account,path)?:return@withContext
            val rows=jsonRows(old.first)
            val index=rows.indexOfFirst{it.optString("id")==row.optString("id")}
            if(index<0)return@withContext
            val updated=org.json.JSONArray(rows).put(index,mergeClubMatch(row,rows[index])).toString()
            // A single score update must not renew the freshness of the other matches.
            db.execSQL("UPDATE pages SET body=? WHERE owner=? AND path=?",arrayOf(updated,owner(account),path))
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }

    suspend fun pending(account:String)=withContext(Dispatchers.IO){
        readableDatabase.rawQuery("SELECT id,club,kind,title,problem,body,org FROM changes WHERE owner=? ORDER BY rowid",arrayOf(owner(account))).use{
            buildList{
                while(it.moveToNext()){
                    val payload=JSONObject(it.getString(5))
                    add(ClubDraft(it.getString(0),it.getString(1),it.getString(2),it.getString(3),it.getString(4),
                        payload.optString("target"),payload.optString("team"),payload.reportRows("_preview"),it.getString(6)))
                }
            }
        }
    }

    suspend fun queuePortrait(account:String,revision:Long,bytes:ByteArray?)=withContext(Dispatchers.IO){
        require(revision>=0)
        syncLock.withLock{
            if(pending(account).any{it.kind=="portrait"})throw JournalConflict("Review the saved profile photo change first.")
            val id=UUID.randomUUID().toString()
            val data=JSONObject().put("account",account).put("target",account).put("commandId",id)
                .put("expectedRevision",revision).put("remove",bytes==null)
            if(bytes!=null)data.put("encrypted",vault.sealPortrait(account,id,bytes))
            writableDatabase.execSQL("INSERT INTO changes(owner,id,org,club,kind,title,body) VALUES(?,?,?,?,?,?,?)",
                arrayOf(owner(account),id,account,"Account","portrait",if(bytes==null)"Remove profile photo" else "Update profile photo",data.toString()))
            id
        }
    }
    suspend fun portraitPreview(account:String,id:String):ByteArray?=withContext(Dispatchers.IO){
        readableDatabase.rawQuery("SELECT body FROM changes WHERE owner=? AND id=? AND kind='portrait'",arrayOf(owner(account),id)).use{
            if(!it.moveToFirst())return@withContext null
            val data=JSONObject(it.getString(0))
            if(data.getBoolean("remove"))null else vault.openPortrait(account,id,data.getString("encrypted"))
        }
    }
    suspend fun enqueue(account:String,w:Workspace,kind:String,body:JSONObject,id:String?,match:MatchWorkspace?=null,title:String?=null):String=withContext(Dispatchers.IO){
        val key=UUID.randomUUID().toString()
        val command=JSONObject().put("commandId",key).put("kind",kind).put("body",body)
        if(kind=="roster" || kind=="squads")command.put("team",requireNotNull(w.teamId))
        if(changeLevel(kind)>1){
            val target=safeId(requireNotNull(id))
            command.put("target",target)
            if(kind=="selection"){
                command.put("team",safeId(requireNotNull(w.teamId)))
                    .put("before",org.json.JSONArray(w.rows.map{it.getString("id")}))
                val ids=body.getJSONArray("playerIds")
                val selected=(0 until ids.length()).map{ids.getString(it)}.toSet()
                val rows=w.choices.filter{it.isNull("left_at") && it.getString("player_id") in selected}
                    .map{JSONObject(it.toString()).put("id",it.getString("player_id"))}
                if(rows.size!=selected.size)throw JournalConflict("Check the active roster before saving.")
                command.put("_preview",org.json.JSONArray(rows))
            }
            if(kind in tournamentChanges || kind in managementEdits || kind=="photo"){
                val fields=JSONObject(body.toString())
                if(fields.has("_scope"))command.put("team",safeId(fields.getString("_scope")))
                if(fields.has("_before"))command.put("before",fields.getJSONObject("_before"))
                fields.remove("_scope")
                fields.remove("_before")
                command.put("body",fields)
            }
            if(kind in rosterChanges){
                val row=w.rows.firstOrNull{it.optString("id")==target && it.isNull("left_at")}
                    ?:throw JournalConflict("Refresh the roster before editing this membership.")
                command.put("team",safeId(requireNotNull(w.teamId)))
                    .put("before",JSONObject().put("player_id",row.getString("player_id"))
                        .put("jersey_number",row.opt("jersey_number")?:JSONObject.NULL))
            }
            if(kind=="lineup"){
                val current=requireNotNull(match)
                val team=safeId(requireNotNull(current.lineupTeam))
                val prior=current.lineups.filter{it.getString("team_id")==team}
                val names=current.roster.associate{it.getString("player_id") to it.optString("display_name")}
                val preview=org.json.JSONArray()
                for(field in listOf("playing","substitutes")){
                    val players=body.getJSONArray(field)
                    for(i in 0 until players.length()){
                        val player=players.getString(i)
                        preview.put(JSONObject().put("team_id",team).put("player_id",player)
                            .put("selection",if(field=="playing")"PLAYING" else "SUBSTITUTE")
                            .put("display_name",names.getValue(player)).put("captain",body.optString("captainId")==player)
                            .put("vice_captain",body.optString("viceCaptainId")==player))
                    }
                }
                command.put("team",team).put("before",org.json.JSONArray(prior)).put("_preview",preview)
            }
            if(kind=="entry")command.put("team",body.getString("teamId"))
            val existing=pending(account).firstOrNull{(it.kind==kind || (kind in progressChanges && it.kind in progressChanges) || (kind in rosterChanges && it.kind in rosterChanges)) && it.target==target && it.team==command.optString("team")}
            if(existing!=null)throw JournalConflict("Review the existing saved change before submitting another.")
        }else if(id!=null){
            val row=w.rows.firstOrNull{it.optString("id")==id}?:throw JournalConflict("Reopen this record before editing.")
            val before=JSONObject()
            for(field in listOf("display_name","batting_style","bowling_style","playing_role","name","address","surface","description"))
                if(row.has(field))before.put(field,row.get(field))
            command.put("target",safeId(id)).put("before",before)
        }
        val label=title?:body.optString("displayName",body.optString("name",body.optString("scheduledStart","Roster addition")))
        writableDatabase.execSQL("INSERT INTO changes(owner,id,org,club,kind,title,body) VALUES(?,?,?,?,?,?,?)",
            arrayOf(owner(account),key,w.org.id,w.org.name,kind,label,command.toString()))
        key
    }

    suspend fun savedPhoto(account:String,target:String):JSONObject?=withContext(Dispatchers.IO){
        val key=pending(account).firstOrNull{it.kind=="photo" && it.target==target && it.problem.isEmpty()}?.id?:return@withContext null
        readableDatabase.rawQuery("SELECT body FROM changes WHERE owner=? AND id=?",arrayOf(owner(account),key)).use{
            if(it.moveToFirst())JSONObject(it.getString(0)).getJSONObject("body") else null
        }
    }

    suspend fun overlay(account:String,w:Workspace,rows:List<JSONObject>):List<JSONObject> = withContext(Dispatchers.IO){
        val result=rows.toMutableList()
        readableDatabase.rawQuery("SELECT body FROM changes WHERE owner=? AND org=? AND kind=? AND problem='' ORDER BY rowid",arrayOf(owner(account),w.org.id,w.page.path)).use{c->
            while(c.moveToNext()){
                val command=JSONObject(c.getString(0))
                val body=command.getJSONObject("body")
                val key=command.optString("target",command.getString("commandId"))
                val index=result.indexOfFirst{it.optString("id")==key}
                if(index<0 && command.has("target"))continue
                val item=if(index<0)JSONObject().put("id",key) else JSONObject(result[index].toString())
                for(field in body.keys()){
                    val dbKey=field.replace(Regex("[A-Z]")){"_"+it.value.lowercase()}
                    item.put(dbKey,body.get(field))
                }
                item.put("localPending",true)
                if(index<0)result.add(0,item) else result[index]=item
            }
        }
        result
    }

    suspend fun discardRejected(account:String,key:String)=withContext(Dispatchers.IO){
        syncLock.withLock{writableDatabase.delete("changes","owner=? AND id=? AND problem<>''",arrayOf(owner(account),key))}
    }

    // Keep the acknowledged edit visible even if the connection drops before the next GET.
    private fun cacheConfirmedEdit(user:String,org:String,kind:String,command:JSONObject){
        if(kind !in setOf("players","teams","venues") || command.isNull("target"))return
        val db=writableDatabase
        val paths=db.rawQuery("SELECT path FROM pages WHERE owner=? AND path LIKE ?",
            arrayOf(user,"organizations/$org/$kind?limit=%")).use{cursor->
            buildList{while(cursor.moveToNext())add(cursor.getString(0))}
        }
        for(path in paths){
            val page=db.rawQuery("SELECT body FROM pages WHERE owner=? AND path=?",arrayOf(user,path)).use{
                if(it.moveToFirst())it.getString(0) else null
            }?:continue
            val updated=patchDirectoryPage(page,command)?:continue
            db.execSQL("UPDATE pages SET body=? WHERE owner=? AND path=?",arrayOf(updated,user,path))
        }
    }

    private fun expireAffected(user:String,org:String,kind:String){
        val areas=when(kind){
            "clubEdit"->{
                writableDatabase.execSQL("UPDATE pages SET stamp=0 WHERE owner=? AND path='organizations'",arrayOf(user))
                return
            }
            "editMatch","reschedule"->listOf("matches","tournaments","venues")
            "lineup"->listOf("matches")
            "claim","withdraw"->listOf("players","player-claims")
            "entry",in tournamentChanges->listOf("tournaments","matches")
            "photo"->listOf("players","teams","venues")
            "selection"->listOf("teams","matches","tournaments")
            "roster","squads","jersey","endRoster"->listOf("teams","players","tournaments")
            else->listOf(kind)
        }
        for(area in areas)writableDatabase.execSQL("UPDATE pages SET stamp=0 WHERE owner=? AND path LIKE ?",arrayOf(user,"organizations/$org/$area%"))
    }

    suspend fun flush(account:String,version:Int=1,retryEdit:String?=null):Map<String,String> = withContext(Dispatchers.IO){
        syncLock.withLock{
            val results=mutableMapOf<String,String>()
            for(draft in pending(account)){
                if(!draft.shouldSend(version,retryEdit))continue
                val entry=readableDatabase.rawQuery("SELECT org,body FROM changes WHERE owner=? AND id=?",arrayOf(owner(account),draft.id)).use{
                    if(it.moveToFirst())it.getString(0) to it.getString(1) else null
                }?:continue
                val response=try{
                    if(draft.kind=="portrait"){
                        val request=JSONObject(entry.second)
                        request.remove("target")
                        val bytes=if(request.getBoolean("remove"))null else vault.openPortrait(account,draft.id,request.remove("encrypted") as String)
                        api.changePortrait(account,request,bytes)
                    }else if(draft.isDirectoryEdit()){
                        val command=JSONObject(entry.second)
                        val base="organizations/"+safeId(entry.first)
                        sendDirectoryEdit(command){suffix->api.forAccount(account,"$base/$suffix","POST",command)}
                    }else api.forAccount(account,"organizations/"+safeId(entry.first)+"/changes","POST",JSONObject(entry.second).apply{remove("_preview")})
                }catch(e:ApiError){
                    Diagnostics.record(Area.ACTION,Outcome.RESPONSE,e.status,code=e.code)
                    val error=when(e.status){
                        404,405->if(draft.isDirectoryEdit())"Edit could not be confirmed. Check the club and retry the saved edit." else if(version>=2)"Record no longer available. Refresh the club." else break
                        400,413,422->"Check the entered details."
                        403->"Permission changed. Contact the club owner."
                        409->if(draft.kind=="generate")"Registration changed or squads are not ready. Check Entries before generating again." else if(draft.kind in setOf("schedule","reschedule","editMatch"))"Check team and ground availability or refresh the match schedule." else if(draft.kind=="portrait")"Your profile photo changed on another device. Review it before trying again." else "The record changed or conflicts with another entry. Review the latest club data."
                        else->break
                    }
                    expireAffected(owner(account),entry.first,draft.kind)
                    writableDatabase.execSQL("UPDATE changes SET problem=? WHERE owner=? AND id=?",arrayOf(error,owner(account),draft.id))
                    continue
                }catch(e:IOException){Diagnostics.failure(Area.ACTION,e);break}
                val id=JSONObject(response).getString("id")
                val db=writableDatabase
                db.beginTransaction()
                try{
                    cacheConfirmedEdit(owner(account),entry.first,draft.kind,JSONObject(entry.second))
                    expireAffected(owner(account),entry.first,draft.kind)
                    db.delete("changes","owner=? AND id=?",arrayOf(owner(account),draft.id))
                    db.setTransactionSuccessful()
                }finally{db.endTransaction()}
                results[draft.id]=id
            }
            results
        }
    }
}

internal val expandedChanges=setOf("lineup","claim","withdraw","entry")

internal fun mergeClubMatch(fresh:JSONObject,prior:JSONObject?):JSONObject{
    if(prior==null || prior.optString("id")!=fresh.optString("id"))return fresh
    if(prior.optLong("revision")>fresh.optLong("revision"))return prior
    if(prior.optLong("revision")!=fresh.optLong("revision") || prior.optString("status")!=fresh.optString("status"))return fresh
    val out=JSONObject(fresh.toString())
    for(key in listOf("home_score","away_score","outcome","margin","margin_unit","winner_team_id","winner","winnerTeamId","marginUnit"))
        if((out.isNull(key) || out.optString(key).isBlank()) && !prior.isNull(key))out.put(key,prior.get(key))
    return out
}

internal val rosterChanges=setOf("endRoster","jersey")
internal fun changeLevel(kind:String)=when(kind){
    in managementEdits->6
    "portrait"->5
    "photo","selection",in tournamentChanges->4
    in rosterChanges->3
    in expandedChanges->2
    else->1
}

internal val progressChanges=setOf("generate","advance","finish")
internal val managementEdits=setOf("clubEdit","editMatch","editTournament","editEntry","removeEntry","reschedule")
internal val tournamentChanges=progressChanges+setOf("schedule","review","editTournament","editEntry","removeEntry")

internal fun withClubScore(row:JSONObject,card:JSONObject):JSONObject {
    if(card.optLong("revision")<row.optLong("revision"))return row
    if(card.has("matchId") && card.optString("matchId")!=row.optString("id"))return row
    val out=JSONObject(row.toString()).put("status",card.optString("status",row.optString("status")))
        .put("revision",card.optLong("revision",row.optLong("revision")))
    if(card.optLong("revision")>row.optLong("revision") || out.optString("status")!=row.optString("status")){
        for(key in listOf("home_score","away_score","winner","winner_team_id","winnerTeamId","outcome","margin","margin_unit","marginUnit"))out.remove(key)
    }
    for(side in listOf("home","away")){
        val team=row.optString(side+"_team_id")
        val inn=card.reportRows("innings").lastOrNull{it.optString("battingTeam")==team}?:continue
        out.put(side+"_score",inn.optInt("runs").toString()+"/"+inn.optInt("wickets")+" ("+oversText(inn.optInt("legalBalls"))+")")
    }
    card.optJSONObject("result")?.let{result->
        for(key in listOf("winner","winner_team_id","winnerTeamId","outcome","margin","margin_unit","marginUnit")){
            out.remove(key)
            if(!result.isNull(key))out.put(key,result.get(key))
        }
    }
    return out
}

internal fun patchDirectoryPage(page:String,command:JSONObject):String? {
    val target=command.optString("target")
    if(target.isBlank())return null
    val rows=org.json.JSONArray(page)
    val row=(0 until rows.length()).map{rows.getJSONObject(it)}.firstOrNull{it.optString("id")==target}?:return null
    val fields=command.getJSONObject("body")
    for(key in listOf("name","description","address","surface","displayName","battingStyle","bowlingStyle","playingRole")){
        if(fields.has(key))row.put(key.replace(Regex("[A-Z]")){"_"+it.value.lowercase()},fields.get(key))
    }
    return rows.toString()
}

internal fun ClubDraft.isDirectoryEdit()=kind in setOf("players","teams","venues") && target.isNotBlank() && target!="null"

internal fun ClubDraft.shouldSend(version:Int,retryEdit:String?):Boolean {
    if(version<changeLevel(kind))return false
    return if(retryEdit==null)problem.isEmpty() else id==retryEdit && problem.isNotEmpty() && isDirectoryEdit()
}

// Both routes validate the before-image under the same lock and share the command receipt.
// Never switch to an unconditional PUT after a conflict or an uncertain response.
internal suspend fun sendDirectoryEdit(command:JSONObject,post:suspend (String)->String):String {
    val response=try{post("directory-edits")}catch(e:ApiError){
        if(e.status!=404 && e.status!=405)throw e
        post("changes")
    }
    if(runCatching{JSONObject(response).getString("id")}.getOrNull()!=command.getString("target"))
        throw IOException("Directory edit receipt did not match the target")
    return response
}
