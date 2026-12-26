package com.gullycricket.app

import org.json.JSONArray
import org.json.JSONObject

enum class WorkspacePage(val title:String,val path:String) {
    PLAYERS("Players","players"), TEAMS("Teams","teams"), VENUES("Venues","venues"),
    MEMBERS("Members","members"), CLAIMS("Claims","player-claims"), MATCHES("Matches","matches"), TOURNAMENTS("Tournaments","tournaments"), STAFF("Team roles","roles"), ROSTER("Roster","roster"), SQUADS("Squads","squads"), SQUAD_PLAYERS("Squad players","players")
}
data class Workspace(val org:Organization,val page:WorkspacePage=WorkspacePage.PLAYERS,
    val rows:List<JSONObject> = emptyList(),val teamId:String?=null,val teamName:String?=null,
    val squadId:String?=null,val squadName:String?=null,val choices:List<JSONObject> = emptyList(),
    val offset:Int=0,val more:Boolean=false,val loaded:Boolean=false,val fromTournament:String?=null)
fun jsonRows(raw:String):List<JSONObject> {
    val a=JSONArray(raw)
    return (0 until a.length()).map{a.getJSONObject(it)}
}
fun safeId(id:String):String=java.util.UUID.fromString(id).toString()
fun workspacePath(w:Workspace):String {
    val base="organizations/"+safeId(w.org.id)
    return when(w.page){
        WorkspacePage.STAFF,WorkspacePage.ROSTER,WorkspacePage.SQUADS->base+"/teams/"+safeId(requireNotNull(w.teamId))+"/"+w.page.path
        WorkspacePage.SQUAD_PLAYERS->base+"/teams/"+safeId(requireNotNull(w.teamId))+"/squads/"+safeId(requireNotNull(w.squadId))+"/players"
        else->base+"/"+w.page.path
    }
}
