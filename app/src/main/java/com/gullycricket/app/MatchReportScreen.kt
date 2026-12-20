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
    val match=report.optString("matchId")
    var inning by rememberSaveable(match){mutableIntStateOf(innings.lastOrNull()?.optInt("number")?:1)}
    var page by rememberSaveable(match){mutableStateOf("Overs")}
    var filter by rememberSaveable(match,inning){mutableStateOf("All")}
    val selected=innings.firstOrNull{it.optInt("number")==inning}?:innings.lastOrNull()
    val colors=MaterialTheme.colorScheme
    val result=if(report.has("result"))report.optJSONObject("result") else m.scorecard?.optJSONObject("result")
    val final=report.optBoolean("finalized",report.optString("status")=="COMPLETED")
    val state=androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(page,inning){state.scrollToItem(0)}
    RefreshList(s.refreshing,vm::openMatchReport,Modifier.fillMaxSize(),state=state,contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{ResultStrip(resultLabel(result,m.teams),!final)}
        if(selected==null)item{EmptyNotice("No innings started.",R.drawable.gc_chart)}
        else{
            item{
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    innings.forEach{row->
                        val chosen=row==selected
                        Surface(onClick={inning=row.optInt("number")},modifier=Modifier.weight(1f),shape=MaterialTheme.shapes.medium,
                            color=if(chosen)colors.primaryContainer else colors.surfaceContainerHigh){
                            Column(Modifier.padding(10.dp)){
                                Text(team(row.optString("battingTeam")),style=MaterialTheme.typography.titleSmall)
                                Text("${row.optInt("runs")}/${row.optInt("wickets")}  ("+oversText(row.optInt("legalBalls"))+")",style=MaterialTheme.typography.titleMedium)
                                Text("RR "+rateText(row.optInt("runs"),row.optInt("legalBalls")),style=MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    listOf("Overs","Wickets","Partnerships","Commentary").forEach{label->
                        FilterChip(selected=page==label,onClick={page=label},label={Text(label)})
                    }
                }
            }
            when(page){
                "Overs"->{
                    val rows=selected.reportRows("overs")
                    val peak=(rows.maxOfOrNull{it.optInt("runs")}?:0).coerceAtLeast(1)
                    item{SectionLabel("Over by over",R.drawable.gc_chart)}
                    if(rows.isEmpty())item{Text("No deliveries yet.")}
                    items(rows.asReversed(),key={"over-"+it.optInt("number")}){row->
                        val runs=row.optInt("runs")
                        val outs=row.optInt("wickets")
                        val balls=row.optJSONArray("balls")
                        Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=colors.surfaceContainerLow)){
                            Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                Row(verticalAlignment=Alignment.CenterVertically){
                                    Text("Over "+row.optInt("number"),style=MaterialTheme.typography.titleSmall)
                                    Text(if(row.isNull("bowlerId"))"" else player(row.optString("bowlerId")),Modifier.weight(1f).padding(horizontal=8.dp),style=MaterialTheme.typography.bodySmall)
                                    Text(row.optString("cumulativeRuns")+if(row.has("cumulativeWickets"))"/"+row.optInt("cumulativeWickets") else "",style=MaterialTheme.typography.titleMedium)
                                }
                                if(balls!=null)Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                    repeat(balls.length()){BallChip(balls.optString(it))}
                                }
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    LinearProgressIndicator(progress={runs.toFloat()/peak},modifier=Modifier.weight(1f),color=if(outs>0)colors.error else colors.primary)
                                    Text((if(runs==1)"1 run" else "$runs runs")+(if(outs>0)" · $outs W" else "")+if(row.optInt("legalBalls")<6)" · Partial" else "",style=MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
                "Wickets"->{
                    val rows=selected.reportRows("fallOfWickets")
                    item{SectionLabel("Fall of wickets",R.drawable.gc_pulse)}
                    if(rows.isEmpty())item{Text("No wickets lost.")}
                    items(rows){row->
                        val how=row.optString("dismissal")
                        Row(Modifier.fillMaxWidth().padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            BallChip("W"+row.optInt("number"))
                            Column(Modifier.weight(1f)){
                                Text(player(row.optString("batterId"))+if(row.has("batterRuns"))"  ${row.optInt("batterRuns")} (${row.optInt("batterBalls")})" else "",style=MaterialTheme.typography.titleSmall)
                                Text(human(how)+if(how=="RUN_OUT" || row.isNull("bowlerId"))"" else " · "+player(row.optString("bowlerId")),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                            }
                            Column(horizontalAlignment=Alignment.End){
                                Text("${row.optInt("score")}/${row.optInt("number")}",style=MaterialTheme.typography.titleMedium)
                                Text(oversText(row.optInt("legalBalls"))+" ov",style=MaterialTheme.typography.labelMedium)
                            }
                        }
                        HorizontalDivider()
                    }
                }
                "Partnerships"->{
                    val rows=selected.reportRows("partnerships")
                    item{SectionLabel("Partnerships",R.drawable.gc_cricket)}
                    items(rows){row->
                        val runs=row.optInt("runs")
                        val balls=row.optInt("legalBalls")
                        val one=row.optInt("oneRuns");val two=row.optInt("twoRuns")
                        val extras=(runs-one-two).coerceAtLeast(0)
                        Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=colors.surfaceContainerLow)){
                            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                Row(verticalAlignment=Alignment.CenterVertically){
                                    Text("$runs runs · $balls balls",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                                    Text(if(row.optBoolean("endedByWicket"))"Wicket" else if(selected.optBoolean("complete"))"Unbroken" else "Current",style=MaterialTheme.typography.labelLarge,color=colors.primary)
                                }
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    Text(player(row.optString("batterOne")),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                                    Text(player(row.optString("batterTwo")),Modifier.weight(1f),textAlign=androidx.compose.ui.text.style.TextAlign.End,style=MaterialTheme.typography.bodyMedium)
                                }
                                if(row.has("oneRuns")){
                                    Row(Modifier.fillMaxWidth().height(7.dp)){
                                        if(one>0)Surface(Modifier.weight(one.toFloat()).fillMaxHeight(),color=colors.primary){}
                                        if(extras>0 || runs==0)Surface(Modifier.weight(extras.coerceAtLeast(1).toFloat()).fillMaxHeight(),color=colors.outlineVariant){}
                                        if(two>0)Surface(Modifier.weight(two.toFloat()).fillMaxHeight(),color=colors.tertiary){}
                                    }
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                                        Text("$one (${row.optInt("oneBalls")})",color=colors.primary)
                                        Text("Extras $extras",style=MaterialTheme.typography.labelMedium)
                                        Text("$two (${row.optInt("twoBalls")})",color=colors.tertiary)
                                    }
                                }
                            }
                        }
                    }
                }
                else->{
                    val recent=selected.reportRows("recentDeliveries").asReversed()
                    item{
                        Text("Latest ${recent.size} of ${selected.optInt("deliveryCount")} deliveries · newest first",style=MaterialTheme.typography.labelMedium)
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                            listOf("All","Boundaries","Wickets","Extras").forEach{label->FilterChip(selected=filter==label,onClick={filter=label},label={Text(label)})}
                        }
                    }
                    val visible=recent.filter{when(filter){
                        "Boundaries"->it.optBoolean("boundary")
                        "Wickets"->!it.isNull("dismissal")
                        "Extras"->it.optString("type")!="LEGAL" || it.optString("runKind")!="BAT"
                        else->true
                    }}
                    if(visible.isEmpty())item{Text("No matching deliveries.")}
                    items(visible){row->
                        val runs=row.optInt("runsAdded")
                        val type=row.optString("type")
                        val wicket=!row.isNull("dismissal")
                        val token=when{wicket->"W";type=="WIDE"->"${runs}wd";type=="NO_BALL"->"${runs}nb";runs==0->"·";else->runs.toString()}
                        val text=when{
                            type=="WIDE"->if(runs==1)"Wide" else "$runs wides"
                            type=="NO_BALL"->"No ball · $runs total"
                            row.optString("runKind")=="BYE"->if(runs==1)"1 bye" else "$runs byes"
                            row.optString("runKind")=="LEG_BYE"->if(runs==1)"1 leg bye" else "$runs leg byes"
                            row.optBoolean("boundary") && runs==4->"FOUR"
                            row.optBoolean("boundary") && runs==6->"SIX"
                            runs==0->"Dot ball"
                            runs==1->"1 run"
                            else->"$runs runs"
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                            Column(horizontalAlignment=Alignment.CenterHorizontally){
                                Text("${row.optInt("over")-1}.${row.optInt("ball")}",style=MaterialTheme.typography.labelMedium)
                                BallChip(token)
                            }
                            Column(Modifier.weight(1f)){
                                Text(player(row.optString("bowlerId"))+" to "+player(row.optString("strikerId")),style=MaterialTheme.typography.bodyMedium)
                                Text(if(wicket)"OUT · "+player(row.optString("dismissed"))+" · "+human(row.optString("dismissal"))+if(runs>0)" · $text" else "" else text,style=MaterialTheme.typography.titleSmall,color=if(wicket)colors.error else colors.primary)
                            }
                            Text("${row.optInt("score")}/${row.optInt("wickets")}",style=MaterialTheme.typography.labelLarge)
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable private fun BallChip(value:String){
    val c=MaterialTheme.colorScheme
    val color=when{
        "W" in value->c.error
        value=="6"->c.tertiary
        value=="4"->c.primary
        value.any{it.isLetter()}->c.secondaryContainer
        else->c.surfaceContainerHighest
    }
    Surface(color=color,shape=androidx.compose.foundation.shape.CircleShape){
        Box(Modifier.sizeIn(minWidth=30.dp,minHeight=30.dp).padding(horizontal=5.dp),contentAlignment=Alignment.Center){
            Text(value,style=MaterialTheme.typography.labelLarge)
        }
    }
}
