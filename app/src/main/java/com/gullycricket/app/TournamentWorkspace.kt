package com.gullycricket.app
import org.json.JSONObject

data class TournamentWorkspace(val tournaments:List<JSONObject> = emptyList(),val offset:Int=0,val more:Boolean=false,
    val detail:JSONObject?=null,val entries:List<JSONObject> = emptyList(),val fixtures:List<JSONObject> = emptyList(),
    val standings:List<JSONObject> = emptyList(),val teams:List<JSONObject> = emptyList(),val venues:List<JSONObject> = emptyList(),
    val selectedTeam:String="",val squads:List<JSONObject> = emptyList(),val fixtureOffset:Int=0,val moreFixtures:Boolean=false,
    val attempts:List<JSONObject>?=null,val returnPage:String?=null)
