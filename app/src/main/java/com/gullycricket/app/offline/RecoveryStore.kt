package com.gullycricket.app.offline

import android.content.Context
import com.gullycricket.app.*
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

// Only cache context for a match that has a durable authorized snapshot.
// No tokens; app-private storage, scoped to server and account.
data class RecoverableMatch(val snapshot:MatchSnapshot,val org:Organization,val context:MatchWorkspace,val pending:Int)
class RecoveryStore(context:Context){
    private val origin=serverOrigin(context)
    private val prefs=context.getSharedPreferences("scoring_context_v1",Context.MODE_PRIVATE)
    private fun key(account:String,match:String):String {
        val bytes=MessageDigest.getInstance("SHA-256").digest((origin+"|"+safeId(account)+"|"+safeId(match)).toByteArray())
        return bytes.joinToString(""){"%02x".format(it.toInt() and 255)}
    }
    fun matchesSession(account:String,match:String,marker:String):Boolean {
        val raw=prefs.getString(key(account,match),null)?:return false
        return runCatching{JSONObject(raw).optString("marker")==marker && marker.isNotBlank()}.getOrDefault(false)
    }
    fun save(account:String,org:Organization,m:MatchWorkspace,marker:String){
        val d=m.detail?:return
        val json=JSONObject().put("marker",marker).put("org",JSONObject().put("id",org.id).put("name",org.name).put("role",org.role).put("kind",org.kind))
            .put("detail",d).put("teams",JSONArray(m.teams)).put("lineups",JSONArray(m.lineups)).put("officials",JSONArray(m.officials))
        check(prefs.edit().putString(key(account,d.getString("id")),json.toString()).commit())
    }
    fun load(account:String,snapshot:MatchSnapshot,pending:Int):RecoverableMatch? {
        require(snapshot.accountId==account && snapshot.origin==origin)
        val raw=prefs.getString(key(account,snapshot.matchId),null)?:return null
        return runCatching{
            val j=JSONObject(raw);val o=j.getJSONObject("org");val d=j.getJSONObject("detail")
            require(o.getString("id")==snapshot.organizationId && d.getString("id")==snapshot.matchId)
            val org=Organization(o.getString("id"),o.getString("name"),o.getString("role"),o.getString("kind"))
            val card=JSONObject(snapshot.scorecard)
            d.put("revision",snapshot.revision).put("status",card.getString("status"))
            val m=MatchWorkspace(teams=jsonRows(j.getJSONArray("teams").toString()),lineups=jsonRows(j.getJSONArray("lineups").toString()),
                officials=jsonRows(j.getJSONArray("officials").toString()),detail=d,scorecard=card,scoringOpen=true,recovered=true)
            RecoverableMatch(snapshot,org,m,pending)
        }.getOrNull()
    }
}
