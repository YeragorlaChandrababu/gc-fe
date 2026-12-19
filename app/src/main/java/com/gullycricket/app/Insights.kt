package com.gullycricket.app

import org.json.JSONObject

data class Insights(val org:String,val title:String,val kind:String,val id:String?=null,
    val format:String="",val metric:String="RUNS",val query:String="",val tournament:String?=null,
    val stats:JSONObject?=null,val rows:List<JSONObject> = emptyList(),val history:List<JSONObject> = emptyList(),
    val teams:List<JSONObject> = emptyList(),val offset:Int=0,val more:Boolean=false,
    val comparisonQuery:String="",val comparisonCandidates:List<JSONObject> = emptyList(),val comparisonId:String?=null,val comparison:JSONObject?=null)
data class AwardPanel(val org:String,val kind:String,val id:String,val admin:Boolean,
    val rows:List<JSONObject>,val players:List<JSONObject>)
