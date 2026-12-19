package com.gullycricket.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable internal fun TournamentBracket(
    fixtures:List<JSONObject>,publicView:Boolean,onMatch:((String)->Unit)?=null,enabled:Boolean=true
){
    if(fixtures.isEmpty()){
        Text("Knockout fixtures have not been generated yet.",style=MaterialTheme.typography.bodyMedium)
        return
    }
    val positions=fixtures.associateBy{BracketPosition(it.optInt("round_number"),it.optInt("slot"))}
    val rounds=knockoutRounds(fixtures.map{BracketPosition(it.optInt("round_number"),it.optInt("slot"))})
    if(rounds.isEmpty()){
        Text("Bracket layout unavailable. Use the fixture list.",style=MaterialTheme.typography.bodyMedium)
        return
    }
    val cardWidth=184.dp;val cardHeight=126.dp;val rowStride=140.dp;val columnStride=216.dp;val header=34.dp
    val contentWidth=columnStride*(rounds.size-1)+cardWidth
    val contentHeight=header+rowStride*rounds.first().size
    fun top(depth:Int,slot:Int):Float {
        val span=1 shl depth
        return (slot-1)*span+(span-1)/2f
    }
    val connector=MaterialTheme.colorScheme.outline
    Text("Knockout bracket",style=MaterialTheme.typography.titleMedium)
    Text("Swipe across rounds. Pending slots are not scheduled fixtures.",style=MaterialTheme.typography.bodySmall)
    Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())){
        Box(Modifier.width(contentWidth).height(contentHeight)){
            Canvas(Modifier.matchParentSize()){
                val column=columnStride.toPx();val width=cardWidth.toPx()
                fun center(depth:Int,slot:Int)=header.toPx()+top(depth,slot)*rowStride.toPx()+cardHeight.toPx()/2
                val strokeWidth=1.5.dp.toPx()
                for(depth in 0 until rounds.lastIndex){
                    for(slot in 1..rounds[depth].size){
                        val x=depth*column+width
                        val end=(depth+1)*column
                        val y=center(depth,slot)
                        val next=center(depth+1,(slot+1)/2)
                        val elbow=(x+end)/2
                        drawLine(connector,Offset(x,y),Offset(elbow,y),strokeWidth)
                        drawLine(connector,Offset(elbow,y),Offset(elbow,next),strokeWidth)
                        drawLine(connector,Offset(elbow,next),Offset(end,next),strokeWidth)
                    }
                }
            }
            rounds.forEachIndexed{depth,round->
                Text(bracketStage(round.size),Modifier.offset(x=columnStride*depth).width(cardWidth),
                    style=MaterialTheme.typography.titleSmall)
                for(slot in 1..round.size){
                    val row=positions[BracketPosition(round.round,slot)]
                    val matchId=row?.optString(if(publicView)"public_match_id" else "current_match_id")?.takeIf{it.isNotBlank() && it!="null"}
                    val position=Modifier.offset(x=columnStride*depth,y=header+rowStride*top(depth,slot)).width(cardWidth).height(cardHeight)
                    val contents:@Composable ColumnScope.()->Unit={
                        val status=when{
                            row==null->"Pending round"
                            row.isNull("match_status")->if(publicView)"Details not public" else "Unscheduled"
                            row.optString("match_status") in setOf("CANCELLED","ABANDONED") || row.optString("outcome")=="TIE"->"Replay required"
                            else->human(row.optString("match_status"))
                        }
                        Column(Modifier.padding(9.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Text("Match $slot",style=MaterialTheme.typography.labelSmall)
                            Text(status,style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                            val home=row?.optString(if(publicView)"home" else "home_name")?:"Winner of match ${slot*2-1}"
                            val away=row?.optString(if(publicView)"away" else "away_name")?:"Winner of match ${slot*2}"
                            BracketTeam(home,row?.optString("winner_side")=="HOME")
                            HorizontalDivider()
                            BracketTeam(away,row?.optString("winner_side")=="AWAY")
                        }
                    }
                    if(matchId!=null && onMatch!=null)OutlinedCard(onClick={onMatch(matchId)},enabled=enabled,modifier=position,content=contents)
                    else OutlinedCard(modifier=position,content=contents)
                }
            }
        }
    }
}
@Composable private fun BracketTeam(name:String,winner:Boolean){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text(name,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,
            color=if(winner)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,maxLines=1,overflow=TextOverflow.Ellipsis)
        if(winner)Text("W",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
    }
}

@Composable internal fun TournamentOverview(detail:JSONObject,entries:List<JSONObject>,standings:List<JSONObject>,teams:List<JSONObject>){
    val progress=detail.optJSONObject("fixtureProgress")
    val approved=entries.count{it.optString("status")=="APPROVED"}
    val pending=entries.count{it.optString("status")=="PENDING"}
    val rejected=entries.count{it.optString("status")=="REJECTED"}
    if(!detail.isNull("champion_team_id")){
        val name=teams.firstOrNull{it.optString("id")==detail.optString("champion_team_id")}?.optString("name")
            ?:entries.firstOrNull{it.optString("team_id")==detail.optString("champion_team_id")}?.optString("name")
        if(!name.isNullOrBlank())Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.primaryContainer)){
            Column(Modifier.padding(12.dp)){Text("Champion",style=MaterialTheme.typography.labelMedium);Text(name,style=MaterialTheme.typography.titleLarge)}
        }
    }
    OutlinedCard(Modifier.fillMaxWidth()){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Team registration",style=MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                DashboardNumber("Approved",approved,Modifier.weight(1f));DashboardNumber("Pending",pending,Modifier.weight(1f))
                DashboardNumber("Rejected",rejected,Modifier.weight(1f))
            }
        }
    }
    if(progress!=null){
        val total=progress.optInt("total")
        val resolved=progress.optInt("resolved")
        OutlinedCard(Modifier.fillMaxWidth()){
            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Generated fixture progress",style=MaterialTheme.typography.titleMedium)
                Text("$resolved of $total resolved",style=MaterialTheme.typography.headlineSmall)
                if(total>0)LinearProgressIndicator(progress={(resolved.toFloat()/total).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    DashboardNumber("Upcoming",progress.optInt("upcoming"),Modifier.weight(1f))
                    DashboardNumber("In progress",progress.optInt("inProgress"),Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    DashboardNumber("Unscheduled",progress.optInt("unscheduled"),Modifier.weight(1f))
                    DashboardNumber("Replay needed",progress.optInt("replayRequired"),Modifier.weight(1f))
                }
                if(progress.optInt("other")>0)Text("Other: ${progress.optInt("other")}")
                Text("Future knockout rounds are excluded until generated.",style=MaterialTheme.typography.labelSmall)
            }
        }
    }else Text("Fixture progress requires the updated backend.",style=MaterialTheme.typography.bodySmall)
    if(standings.isNotEmpty()){
        Text("Group standings leaders",style=MaterialTheme.typography.titleMedium)
        standings.groupBy{it.optInt("group")}.toSortedMap().forEach{(group,rows)->
            val leaders=if(rows.none{it.optInt("played")>0})emptyList() else rows.filter{it.optInt("rank")==1}
            OutlinedCard(Modifier.fillMaxWidth()){
                Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    Text("Group $group",style=MaterialTheme.typography.labelMedium)
                    if(leaders.isEmpty())Text("No approved results yet.",style=MaterialTheme.typography.bodySmall)
                    leaders.forEach{row->
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            Text(row.optString("teamName"),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                            Text("${row.optInt("points")} pts")
                        }
                        Text("Played ${row.optInt("played")} · NRR "+if(row.isNull("netRunRate"))"—" else row.optString("netRunRate"),style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
@Composable private fun DashboardNumber(label:String,value:Int,modifier:Modifier){
    Column(modifier){
        Text(value.toString(),style=MaterialTheme.typography.titleLarge)
        Text(label,style=MaterialTheme.typography.bodySmall)
    }
}
