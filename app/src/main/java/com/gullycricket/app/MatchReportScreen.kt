package com.gullycricket.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject

private fun JSONObject.reportRows(key:String):List<JSONObject> {
    val a=optJSONArray(key)?:return emptyList()
    return (0 until a.length()).map{a.getJSONObject(it)}
}

@Composable internal fun MatchReportScreen(vm:CricketViewModel,s:CricketState){
    val m=s.matchWorkspace
    val report=m.report?:return
    val innings=report.reportRows("innings")
    val names=m.lineups.associate{it.optString("player_id") to it.optString("display_name")}
    val teams=m.teams.associate{it.optString("id") to it.optString("name")}
    fun player(id:String)=names[id]?.takeIf{it.isNotBlank()}?:"Player"
    fun team(id:String)=teams[id]?.takeIf{it.isNotBlank()}?:"Team"
    var inning by rememberSaveable(report.optString("matchId")){mutableIntStateOf(1)}
    var page by rememberSaveable(report.optString("matchId")){mutableStateOf("Overs")}
    val selected=innings.firstOrNull{it.optInt("number")==inning}?:innings.firstOrNull()
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                TextButton(onClick=vm::matchBack,enabled=!s.busy){Text("Back")}
                TextButton(onClick=vm::openMatchReport,enabled=!s.busy){Text("Refresh report")}
            }
            Text("Match report",style=MaterialTheme.typography.headlineSmall)
            Text("Server snapshot · revision ${report.optLong("revision")}",style=MaterialTheme.typography.labelMedium)
            Text(report.optString("status").replace('_',' '),style=MaterialTheme.typography.bodySmall)
        }
        if(selected==null)item{Text("No innings started.")}
        else{
            item{
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    innings.forEach{row->
                        FilterChip(selected=selected.optInt("number")==row.optInt("number"),onClick={inning=row.optInt("number")},
                            label={Text("Innings ${row.optInt("number")}")})
                    }
                }
                Card(Modifier.fillMaxWidth()){
                    Column(Modifier.padding(12.dp)){
                        Text(team(selected.optString("battingTeam")),style=MaterialTheme.typography.titleMedium)
                        Text("${selected.optInt("runs")}/${selected.optInt("wickets")}",style=MaterialTheme.typography.headlineLarge,color=MaterialTheme.colorScheme.primary)
                        Text(oversText(selected.optInt("legalBalls"))+" overs · "+(if(selected.optBoolean("complete"))"Complete" else "In progress"))
                    }
                }
            }
            item{
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    listOf("Overs","Wickets","Partnerships","Commentary").forEach{label->
                        FilterChip(selected=page==label,onClick={page=label},label={Text(label)})
                    }
                }
            }
            when(page){
                "Overs"->{
                    val rows=selected.reportRows("overs")
                    val maxRuns=(rows.maxOfOrNull{it.optInt("runs")}?:0).coerceAtLeast(1)
                    item{Text("Runs per over",style=MaterialTheme.typography.titleMedium);Text("Includes extras; incomplete overs show legal balls delivered.",style=MaterialTheme.typography.bodySmall)}
                    if(rows.isEmpty())item{Text("No deliveries yet.")}
                    items(rows,key={"over-"+it.optInt("number")}){row->
                        Card(Modifier.fillMaxWidth()){
                            Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                                    Text("Over ${row.optInt("number")}",style=MaterialTheme.typography.titleSmall)
                                    Text("${row.optInt("runs")} runs · ${row.optInt("wickets")} wkts",style=MaterialTheme.typography.titleSmall)
                                }
                                LinearProgressIndicator(progress={row.optInt("runs").toFloat()/maxRuns},modifier=Modifier.fillMaxWidth())
                                Text("${row.optInt("legalBalls")} legal balls · total ${row.optInt("cumulativeRuns")}",style=MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                "Wickets"->{
                    val rows=selected.reportRows("fallOfWickets")
                    item{Text("Fall of wickets",style=MaterialTheme.typography.titleMedium)}
                    if(rows.isEmpty())item{Text("No wickets yet.")}
                    items(rows,key={"wicket-"+it.optInt("number")}){row->
                        OutlinedCard(Modifier.fillMaxWidth()){
                            Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically){
                                Column(Modifier.weight(1f)){
                                    Text(player(row.optString("batterId")),style=MaterialTheme.typography.titleSmall)
                                    Text(row.optString("dismissal").replace('_',' ').lowercase()+" · "+oversText(row.optInt("legalBalls"))+" overs",style=MaterialTheme.typography.bodySmall)
                                }
                                Text("${row.optInt("score")}/${row.optInt("number")}",style=MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
                "Partnerships"->{
                    val rows=selected.reportRows("partnerships")
                    val maxRuns=(rows.maxOfOrNull{it.optInt("runs")}?:0).coerceAtLeast(1)
                    item{Text("Batting partnerships",style=MaterialTheme.typography.titleMedium);Text("Partnership runs include extras.",style=MaterialTheme.typography.bodySmall)}
                    items(rows){row->
                        Card(Modifier.fillMaxWidth()){
                            Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                                Text(player(row.optString("batterOne"))+" & "+player(row.optString("batterTwo")),style=MaterialTheme.typography.titleSmall)
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                                    Text("${row.optInt("runs")} runs · ${row.optInt("legalBalls")} legal balls")
                                    Text(if(row.optBoolean("endedByWicket"))"Wicket" else if(selected.optBoolean("complete"))"Innings ended" else "Unbroken",style=MaterialTheme.typography.labelSmall)
                                }
                                LinearProgressIndicator(progress={row.optInt("runs").toFloat()/maxRuns},modifier=Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
                else->{
                    val recent=selected.reportRows("recentDeliveries").asReversed()
                    item{
                        Text("Ball-by-ball",style=MaterialTheme.typography.titleMedium)
                        Text("Latest ${recent.size} of ${selected.optInt("deliveryCount")} effective deliveries · newest first",style=MaterialTheme.typography.labelMedium)
                        Text("Illegal deliveries do not consume a legal ball number.",style=MaterialTheme.typography.bodySmall)
                    }
                    if(recent.isEmpty())item{Text("No deliveries yet.")}
                    items(recent,key={"delivery-"+it.optInt("sequence")}){row->
                        val total=row.optInt("runsAdded")
                        val type=row.optString("type")
                        val kind=row.optString("runKind")
                        val wicket=!row.isNull("dismissal")
                        val description=when{
                            type=="WIDE"->"$total wide runs"
                            type=="NO_BALL"->"No ball · $total total runs"
                            kind=="BYE"->"$total byes"
                            kind=="LEG_BYE"->"$total leg byes"
                            row.optBoolean("boundary") && total==4->"FOUR"
                            row.optBoolean("boundary") && total==6->"SIX"
                            total==0->"Dot ball"
                            total==1->"1 run"
                            else->"$total runs"
                        }
                        OutlinedCard(Modifier.fillMaxWidth()){
                            Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                                    Text("Over ${row.optInt("over")} · ball ${row.optInt("ball")} · #${row.optInt("sequence")}",style=MaterialTheme.typography.labelMedium)
                                    Text("${row.optInt("score")}/${row.optInt("wickets")}",style=MaterialTheme.typography.labelLarge)
                                }
                                Text(player(row.optString("bowlerId"))+" to "+player(row.optString("strikerId")),style=MaterialTheme.typography.bodyMedium)
                                Text(if(wicket)"WICKET · "+player(row.optString("dismissed"))+" · "+row.optString("dismissal").replace('_',' ').lowercase()+(if(type!="LEGAL")" · $description" else "")else description,
                                    style=MaterialTheme.typography.titleSmall,color=if(wicket)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}
