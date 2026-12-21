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

internal fun JSONObject.reportRows(key:String):List<JSONObject> {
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
    var page by rememberSaveable(match){mutableStateOf("Scorecard")}
    var filter by rememberSaveable(match,inning){mutableStateOf("All")}
    val selected=innings.firstOrNull{it.optInt("number")==inning}?:innings.lastOrNull()
    val colors=MaterialTheme.colorScheme
    val result=if(report.has("result"))report.optJSONObject("result") else m.scorecard?.optJSONObject("result")
    val final=report.optBoolean("finalized",report.optString("status")=="COMPLETED")
    val state=androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(page,inning){state.scrollToItem(0)}
    RefreshList(s.refreshing,vm::openMatchReport,Modifier.fillMaxSize(),state=state,contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{
            val d=m.detail
            if(d!=null)MatchMessage(report.optString("status"),resultLabel(result,m.teams),clubToss(m,d),d.optString("scheduled_start"))
            else ResultStrip(resultLabel(result,m.teams),!final)
        }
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
                    listOf("Scorecard","Overs","Wickets","Partnerships","Commentary").forEach{label->
                        FilterChip(selected=page==label,onClick={page=label},label={Text(label)})
                    }
                }
            }
            when(page){
                "Scorecard"->{
                    val snapshot=report.optJSONObject("scorecard")?:m.scorecard?.takeIf{it.optLong("revision")==report.optLong("revision")}
                    val line=snapshot?.reportRows("innings")?.firstOrNull{it.optInt("number")==selected.optInt("number")}
                    item{
                        Surface(color=androidx.compose.ui.graphics.Color(0xFF00695C),contentColor=androidx.compose.ui.graphics.Color.White,shape=MaterialTheme.shapes.small){
                            Row(Modifier.fillMaxWidth().padding(10.dp)){
                                Text(team(selected.optString("battingTeam")),Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                                Text("${selected.optInt("runs")}/${selected.optInt("wickets")}  ("+oversText(selected.optInt("legalBalls"))+" ov)",style=MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                    item{
                        val stand=selected.reportRows("partnerships").lastOrNull()?.takeUnless{it.optBoolean("endedByWicket")}
                        val last=selected.reportRows("fallOfWickets").lastOrNull()
                        if(stand!=null)Text((if(selected.optBoolean("complete"))"Unbroken stand" else "Partnership")+"  ${stand.optInt("runs")} (${stand.optInt("legalBalls")})",style=MaterialTheme.typography.labelLarge)
                        if(last!=null)Text("Last wicket  "+player(last.optString("batterId"))+" · ${last.optInt("score")}/${last.optInt("number")} in "+oversText(last.optInt("legalBalls"))+" ov",style=MaterialTheme.typography.bodySmall)
                        val recent=selected.reportRows("overs").lastOrNull()?.optJSONArray("balls")
                        if(recent!=null)Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                            Text("Recent",style=MaterialTheme.typography.labelMedium)
                            (0 until recent.length()).forEach{BallChip(recent.optString(it))}
                        }
                    }
                    item{
                        if(line!=null)Column(verticalArrangement=Arrangement.spacedBy(4.dp)){PlayerFigures(line,names,report=selected)}
                        else Text("Pull down to update the player figures.")
                    }
                    val outs=selected.reportRows("fallOfWickets")
                    item{ReportLine("Fall of wickets","Score","Over",true)}
                    if(outs.isEmpty())item{Text("No wickets lost.",style=MaterialTheme.typography.bodySmall)}
                    items(outs){w->ReportLine(player(w.optString("batterId")),"${w.optInt("score")}/${w.optInt("number")}",oversText(w.optInt("legalBalls")))}
                    item{ReportLine("Partnerships","Runs (B)","",true)}
                    items(selected.reportRows("partnerships")){p->
                        fun contribution(key:String)=p.optInt(key+"Runs").toString()+" ("+p.optInt(key+"Balls")+")"
                        ReportLine(player(p.optString("batterOne"))+" "+contribution("one"),"${p.optInt("runs")} (${p.optInt("legalBalls")})",if(p.optString("batterOne")==p.optString("batterTwo"))"Solo" else player(p.optString("batterTwo"))+" "+contribution("two"))
                    }
                    item{ReportInfo(m,teams)}
                }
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
                                Text(human(how)+fieldingNote(row,::player),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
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
                                    Text(if(row.optBoolean("endedByWicket"))"Wicket" else if(row!==rows.lastOrNull())"Retirement" else if(selected.optBoolean("complete"))"Unbroken" else "Current",style=MaterialTheme.typography.labelLarge,color=colors.primary)
                                }
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    Text(player(row.optString("batterOne")),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                                    Text(if(row.optString("batterOne")==row.optString("batterTwo"))"Solo" else player(row.optString("batterTwo")),Modifier.weight(1f),textAlign=androidx.compose.ui.text.style.TextAlign.End,style=MaterialTheme.typography.bodyMedium)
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
                                        if(row.optString("batterOne")!=row.optString("batterTwo"))Text("$two (${row.optInt("twoBalls")})",color=colors.tertiary)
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
                        "Wickets"->!it.isNull("dismissal") && it.optString("dismissal")!="RETIRED_HURT"
                        "Extras"->it.optString("type")!="LEGAL" || it.optString("runKind")!="BAT"
                        else->true
                    }}
                    if(visible.isEmpty())item{Text("No matching deliveries.")}
                    items(visible){row->
                        val runs=row.optInt("runsAdded")
                        val type=row.optString("type")
                        if(row.optString("dismissal").startsWith("RETIRED_")){
                            Row(Modifier.fillMaxWidth().padding(vertical=8.dp)){
                                Text(player(row.optString("dismissed"))+" · "+human(row.optString("dismissal")),Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                                Text("${row.optInt("score")}/${row.optInt("wickets")}")
                            }
                            HorizontalDivider()
                            return@items
                        }
                        val wicket=!row.isNull("dismissal")
                        val token=when{row.optString("dismissal")=="SIX_OUT"->"6W";wicket->"W";type=="WIDE"->"${runs}wd";type=="NO_BALL"->"${runs}nb";runs==0->"·";else->runs.toString()}
                        val text=when{
                            type=="WIDE"->"Wide · $runs total"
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
                                if(row.optBoolean("retiredAtLimit"))Text("Retired at run limit · No wicket",style=MaterialTheme.typography.labelMedium,color=colors.primary)
                                Text(if(wicket)"OUT · "+player(row.optString("dismissed"))+" · "+human(row.optString("dismissal"))+(if(row.isNull("fielderId"))"" else " · "+player(row.optString("fielderId")))+if(runs>0)" · $text" else "" else text,style=MaterialTheme.typography.titleSmall,color=if(wicket)colors.error else colors.primary)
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

@Composable private fun ReportLine(left:String,center:String,right:String,header:Boolean=false){
    val c=MaterialTheme.colorScheme
    Surface(color=if(header)c.surfaceContainerHighest else c.surface){
        Column{
            Row(Modifier.fillMaxWidth().padding(horizontal=6.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
                Text(left,Modifier.weight(2f),style=MaterialTheme.typography.bodySmall)
                Text(center,Modifier.weight(1.2f),style=MaterialTheme.typography.labelLarge,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                Text(right,Modifier.weight(2f),style=MaterialTheme.typography.bodySmall,textAlign=androidx.compose.ui.text.style.TextAlign.End)
            }
            HorizontalDivider(color=c.outlineVariant.copy(alpha=.55f))
        }
    }
}

@Composable private fun ReportInfo(m:MatchWorkspace,teams:Map<String,String>){
    val d=m.detail?:return
    val rows=buildList<Pair<String,String>>{
        add("Format" to (formatLabel(d.optString("format"))+" · "+d.optInt("overs")+" overs"))
        pitchSummary(d)?.let{add("Rules" to it)}
        add("Start" to activityTime(d.optString("scheduled_start")))
        m.venues.firstOrNull{it.optString("id")==d.optString("venue_id")}?.let{add("Venue" to it.optString("name"))}
        clubToss(m,d)?.let{add("Toss" to it)}
        m.officials.forEach{o->
            m.members.firstOrNull{it.optString("user_id")==o.optString("user_id")}?.let{add(human(o.optString("role")) to it.optString("display_name"))}
        }
        m.lineups.groupBy{it.optString("team_id")}.forEach{(id,side)->
            side.groupBy{it.optString("selection")}.forEach{(role,players)->
                add((teams[id]?:"Team")+" · "+human(role) to players.joinToString(", "){it.optString("display_name")+when{it.optBoolean("captain")->" (C)";it.optBoolean("vice_captain")->" (VC)";else->""}})
            }
        }
    }
    Column{
        ReportLine("Match info","","",true)
        rows.forEach{(label,value)->
            Row(Modifier.fillMaxWidth().padding(vertical=7.dp)){
                Text(label,Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
                Text(value,Modifier.weight(2f),style=MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.55f))
        }
    }
}

internal fun fieldingNote(row:JSONObject,player:(String)->String):String {
    val how=row.optString("dismissal")
    val fielder=if(row.isNull("fielderId"))"" else " · "+player(row.optString("fielderId"))
    val bowler=if(how in setOf("RUN_OUT","RETIRED_OUT","RETIRED_HURT") || row.isNull("bowlerId"))"" else " · b "+player(row.optString("bowlerId"))
    return fielder+bowler
}
