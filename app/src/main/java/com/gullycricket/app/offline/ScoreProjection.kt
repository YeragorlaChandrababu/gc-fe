package com.gullycricket.app.offline

import org.json.JSONObject
import java.util.UUID

private fun JSONObject.uuid(key:String)=UUID.fromString(getString(key))
private fun JSONObject.optionalUuid(key:String)=if(isNull(key))null else uuid(key)
private fun JSONObject.ids(key:String):Set<UUID> = getJSONArray(key).let{a->(0 until a.length()).map{UUID.fromString(a.getString(it))}.toSet()}
private fun JSONObject.dismissal(key:String)=if(isNull(key))null else Dismissal.valueOf(getString(key))
fun decodeInnings(o:JSONObject):InningsState {
    val r=o.getJSONObject("rules")
    val batting=o.getJSONObject("batting")
    val bowling=o.getJSONObject("bowling")
    return InningsState(o.getInt("number"),o.uuid("battingTeam"),o.uuid("bowlingTeam"),o.ids("battingPlayers"),o.ids("bowlingPlayers"),
        Rules(r.getInt("overs"),r.getInt("teamSize"),r.getInt("maxBowlerOvers"),r.getBoolean("freeHitEnabled"),
            r.optBoolean("sixOut",false),r.optBoolean("wideRun",true),r.optBoolean("noBallRun",true),
            r.optBoolean("lastBatter"),r.optBoolean("consecutiveOvers"),r.optBoolean("oneTip"),r.optInt("retireAt"),r.optBoolean("guardRotation")),
        o.uuid("striker"),o.uuid("nonStriker"),if(o.isNull("target"))null else o.getInt("target"),
        o.getInt("runs"),o.getInt("wickets"),o.getInt("legalBalls"),o.getInt("wides"),o.getInt("noBalls"),o.getInt("byes"),o.getInt("legByes"),
        o.getBoolean("freeHit"),o.optionalUuid("currentBowler"),o.optionalUuid("previousBowler"),
        batting.keys().asSequence().associate{key->val b=batting.getJSONObject(key);UUID.fromString(key) to Batting(b.getInt("runs"),b.getInt("balls"),b.getInt("fours"),b.getInt("sixes"),b.dismissal("dismissal"),b.optBoolean("retiredAtLimit"))},
        bowling.keys().asSequence().associate{key->val b=bowling.getJSONObject(key);UUID.fromString(key) to Bowling(b.getInt("balls"),b.getInt("runs"),b.getInt("wickets"),b.getInt("wides"),b.getInt("noBalls"))},
        o.getBoolean("complete"))
}
fun Delivery.encode():JSONObject=JSONObject().put("bowler",bowler.toString()).put("type",type.name).put("runKind",runKind.name)
    .put("runs",runs).put("boundary",boundary).put("dismissal",dismissal?.name?:JSONObject.NULL)
    .put("dismissed",dismissed?.toString()?:JSONObject.NULL).put("nextBatter",nextBatter?.toString()?:JSONObject.NULL)
    .put("fielder",fielder?.toString()?:JSONObject.NULL).put("crossed",crossed)
fun decodeDelivery(o:JSONObject):Delivery=Delivery(o.uuid("bowler"),DeliveryType.valueOf(o.getString("type")),
    RunKind.valueOf(o.getString("runKind")),o.getInt("runs"),o.getBoolean("boundary"),o.dismissal("dismissal"),o.optionalUuid("dismissed"),o.optionalUuid("nextBatter"),o.optionalUuid("fielder"),o.optBoolean("crossed"))
data class LocalScore(val snapshot:MatchSnapshot,val pending:List<JournalDelivery>,val innings:InningsState?,val status:String)
fun project(snapshot:MatchSnapshot,pending:List<JournalDelivery>):LocalScore {
    val card=JSONObject(snapshot.scorecard)
    val innings=card.getJSONArray("innings")
    var current=if(innings.length()==0)null else decodeInnings(innings.getJSONObject(innings.length()-1))
    if(pending.size==1 && JSONObject(pending.single().body).has("reason"))
        return LocalScore(snapshot,pending,current,"CORRECTION_PENDING")
    for(row in pending){
        val body=JSONObject(row.body)
        val prior=requireNotNull(current)
        current=if(body.has("delivery"))ScoringEngine.apply(prior,decodeDelivery(body.getJSONObject("delivery")))
            else startChase(prior,body.uuid("striker"),body.uuid("nonStriker"))
    }
    val status=when {
        pending.isEmpty()->card.getString("status")
        current?.complete!=true->"IN_PROGRESS"
        current.number==1->"INNINGS_BREAK"
        else->"AWAITING_RESULT_APPROVAL"
    }
    return LocalScore(snapshot,pending,current,status)
}

internal fun startChase(first:InningsState,striker:UUID,nonStriker:UUID):InningsState {
    require(first.number==1 && first.complete)
    return ScoringEngine.start(2,first.bowlingTeam,first.battingTeam,first.bowlingPlayers,
        first.battingPlayers,first.rules,striker,nonStriker,first.runs+1)
}
