package com.gullycricket.app

import org.json.JSONObject
import com.gullycricket.app.offline.LocalScore
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

data class MatchWorkspace(
    val teams:List<JSONObject> = emptyList(),val venues:List<JSONObject> = emptyList(),
    val members:List<JSONObject> = emptyList(),val matches:List<JSONObject> = emptyList(),
    val homeSquads:List<JSONObject> = emptyList(),val awaySquads:List<JSONObject> = emptyList(),
    val homeChoice:String="",val awayChoice:String="",
    val detail:JSONObject?=null,val lineups:List<JSONObject> = emptyList(),
    val officials:List<JSONObject> = emptyList(),val roster:List<JSONObject> = emptyList(),
    val lineupTeam:String?=null,val scorecard:JSONObject?=null,val offset:Int=0,val more:Boolean=false,
    val scoringOpen:Boolean=false,val localScore:LocalScore?=null,val lease:JSONObject?=null,val recovered:Boolean=false,val liveStatus:String="Last received score",val report:JSONObject?=null
)
private val scheduleFormat=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT)
fun matchInstant(value:String,zone:ZoneId=ZoneId.systemDefault()):Instant {
    val local=LocalDateTime.parse(value.trim(),scheduleFormat)
    val offsets=zone.rules.getValidOffsets(local)
    require(offsets.size==1){"Local time is ambiguous or does not exist"}
    return local.toInstant(offsets.single())
}
fun formatOvers(format:String):Int?=when(format){"T5"->5;"T10"->10;"T20"->20;"ODI"->50;else->null}
fun lineupValid(playing:Set<String>,substitutes:Set<String>,captain:String,vice:String,size:Int):Boolean =
    playing.size==size && substitutes.size<=20 && playing.intersect(substitutes).isEmpty() &&
    captain in playing && (vice.isEmpty() || (vice in playing && vice!=captain))

internal fun teamSizes(format:String)=if(format=="T20" || format=="ODI")5..11 else 2..11
