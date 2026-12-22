package com.gullycricket.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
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

internal fun androidx.compose.foundation.lazy.LazyListScope.matchReportItems(vm:CricketViewModel,s:CricketState,
    selectedInning:MutableState<Int>,tab:MutableState<String>,selection:MutableState<String>,colors:ColorScheme){
    val m=s.matchWorkspace
    val report=m.report?:return
    val innings=report.reportRows("innings")
    val names=m.playerLabels()
    fun open(id:String){if(id in names)vm.openInsights("PLAYER",id,playerLabel(names,id))}
    val teams=m.teams.associate{it.optString("id") to it.optString("name")}
    fun player(id:String)=names[id]?.takeIf{it.isNotBlank()}?:"Player"
    fun team(id:String)=teams[id]?.takeIf{it.isNotBlank()}?:"Team"
    var inning by selectedInning
    var page by tab
    var filter by selection
    val selected=innings.firstOrNull{it.optInt("number")==inning}?:innings.lastOrNull()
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
                    if(line!=null)Column(verticalArrangement=Arrangement.spacedBy(4.dp)){InningsLeaders(line,names);PlayerFigures(line,names,report=selected,onPlayer=::open)}
                    else Text("Pull down to update the player figures.")
                }
                val outs=selected.reportRows("fallOfWickets")
                item{ReportLine("Fall of wickets","Score","Over",true)}
                if(outs.isEmpty())item{Text("No wickets lost.",style=MaterialTheme.typography.bodySmall)}
                items(outs){w->ReportLine(player(w.optString("batterId")),"${w.optInt("score")}/${w.optInt("number")}",oversText(w.optInt("legalBalls")),leftTap={open(w.optString("batterId"))})}
                item{ReportLine("Partnerships","Runs (B)","",true)}
                items(selected.reportRows("partnerships")){p->
                    fun contribution(key:String)=p.optInt(key+"Runs").toString()+" ("+p.optInt(key+"Balls")+")"
                    ReportLine(player(p.optString("batterOne"))+" "+contribution("one"),"${p.optInt("runs")} (${p.optInt("legalBalls")})",if(p.optString("batterOne")==p.optString("batterTwo"))"Solo" else player(p.optString("batterTwo"))+" "+contribution("two"),leftTap={open(p.optString("batterOne"))},rightTap={open(p.optString("batterTwo"))})
                }

            }
            "Overs"->{
                val rows=selected.reportRows("overs")
                val grouped=selected.reportRows("recentDeliveries").filterNot{it.optString("dismissal").startsWith("RETIRED_")}.groupBy{it.optInt("over")}
                val peak=(rows.maxOfOrNull{it.optInt("runs")}?:0).coerceAtLeast(1)
                item{SectionLabel("Over by over",R.drawable.gc_chart)}
                if(rows.isEmpty())item{Text("No deliveries yet.")}
                items(rows.asReversed(),key={"over-"+it.optInt("number")}){row->
                    val runs=row.optInt("runs")
                    val outs=row.optInt("wickets")
                    val balls=row.optJSONArray("balls")
                    val plays=row.reportRows("plays").ifEmpty{grouped[row.optInt("number")].orEmpty()}
                    val bowler=if(!row.isNull("bowlerId"))row.optString("bowlerId") else plays.firstOrNull()?.optString("bowlerId").orEmpty()
                    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=colors.surfaceContainerLow)){
                        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                            Row(verticalAlignment=Alignment.CenterVertically){
                                Text("Over "+row.optInt("number"),style=MaterialTheme.typography.titleSmall)
                                Text(if(bowler.isBlank())"" else player(bowler),Modifier.weight(1f).clickable(enabled=bowler.isNotBlank()){open(bowler)}.padding(horizontal=8.dp),style=MaterialTheme.typography.bodySmall)
                                Text(row.optString("cumulativeRuns")+if(row.has("cumulativeWickets"))"/"+row.optInt("cumulativeWickets") else "",style=MaterialTheme.typography.titleMedium)
                            }
                            if(balls!=null && plays.isEmpty())Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                var legal=0
                                repeat(balls.length()){index->
                                    val token=balls.optString(index)
                                    Column(horizontalAlignment=Alignment.CenterHorizontally){
                                        Text("${row.optInt("number")-1}.${legal+1}",style=MaterialTheme.typography.labelSmall)
                                        BallChip(token)
                                    }
                                    if("wd" !in token && "nb" !in token)legal++
                                }
                            }
                            DeliveryRows(row,plays,::player,::open)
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
                            Text(player(row.optString("batterId"))+if(row.has("batterRuns"))"  ${row.optInt("batterRuns")} (${row.optInt("batterBalls")})" else "",modifier=Modifier.clickable{open(row.optString("batterId"))},style=MaterialTheme.typography.titleSmall)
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
                                Text(player(row.optString("batterOne")),Modifier.weight(1f).clickable{open(row.optString("batterOne"))},style=MaterialTheme.typography.bodyMedium)
                                Text(if(row.optString("batterOne")==row.optString("batterTwo"))"Solo" else player(row.optString("batterTwo")),Modifier.weight(1f).clickable{open(row.optString("batterTwo"))},textAlign=androidx.compose.ui.text.style.TextAlign.End,style=MaterialTheme.typography.bodyMedium)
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
                            Row{
                                Text(player(row.optString("bowlerId")),Modifier.weight(1f).clickable{open(row.optString("bowlerId"))},style=MaterialTheme.typography.bodyMedium)
                                Text(" to ")
                                Text(player(row.optString("strikerId")),Modifier.weight(1f).clickable{open(row.optString("strikerId"))},style=MaterialTheme.typography.bodyMedium)
                            }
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

@Composable private fun ReportLine(left:String,center:String,right:String,header:Boolean=false,leftTap:(()->Unit)?=null,rightTap:(()->Unit)?=null){
    val c=MaterialTheme.colorScheme
    Surface(color=if(header)c.surfaceContainerHighest else c.surface){
        Column{
            Row(Modifier.fillMaxWidth().padding(horizontal=6.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
                Text(left,Modifier.weight(2f).clickable(enabled=leftTap!=null){leftTap?.invoke()},style=MaterialTheme.typography.bodySmall)
                Text(center,Modifier.weight(1.2f),style=MaterialTheme.typography.labelLarge,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                Text(right,Modifier.weight(2f).clickable(enabled=rightTap!=null){rightTap?.invoke()},style=MaterialTheme.typography.bodySmall,textAlign=androidx.compose.ui.text.style.TextAlign.End)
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

internal fun playerLabel(names:Map<String,String>,id:String)=names[id]?:"Player"
internal fun MatchWorkspace.playerLabels()=lineups.associate{row->
    row.optString("player_id") to (row.optString("display_name")+when{
        row.optBoolean("captain")->" (C)"
        row.optBoolean("vice_captain")->" (VC)"
        else->""
    })
}

@Composable internal fun PublicBreakdown(summary:JSONObject){
    var page by rememberSaveable(summary.optInt("number")){mutableStateOf("Overs")}
    OutlinedCard(Modifier.fillMaxWidth()){
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                listOf("Overs","Wickets","Partnerships").forEach{title->
                    FilterChip(selected=page==title,onClick={page=title},label={Text(title)})
                }
            }
            val rows=summary.reportRows(page.lowercase())
            if(rows.isEmpty())Text("No "+page.lowercase()+" yet.")
            for(row in rows.asReversed()){
                HorizontalDivider()
                when(page){
                    "Overs"->{
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            Text("Over "+row.optInt("number")+" · "+row.optString("bowler"),style=MaterialTheme.typography.titleSmall)
                            Text(row.optString("total"),color=MaterialTheme.colorScheme.primary)
                        }
                        val balls=row.optJSONArray("balls")
                        val plays=row.reportRows("plays")
                        Text("${row.optInt("runs")} runs · ${row.optInt("wickets")} wickets",style=MaterialTheme.typography.labelMedium)
                        DeliveryRows(row,plays)
                        if(plays.isEmpty())Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            var legal=0
                            repeat(balls?.length()?:0){index->
                                val token=balls!!.optString(index)
                                Column(horizontalAlignment=Alignment.CenterHorizontally){
                                    Text("${row.optInt("number")-1}.${legal+1}",style=MaterialTheme.typography.labelSmall)
                                    BallChip(token)
                                }
                                if("wd" !in token && "nb" !in token)legal++
                            }
                        }
                    }
                    "Wickets"->ReportLine(row.optString("name"),row.optString("score"),human(row.optString("how"))+" · "+oversText(row.optInt("balls")))
                    else->ReportLine(row.optString("first"),"${row.optInt("runs")} (${row.optInt("balls")})",row.optString("second"))
                }
            }
        }
    }
}

@Composable internal fun PendingClubs(vm:CricketViewModel,s:CricketState){
    var show by remember{mutableStateOf(false)}
    var discard by remember{mutableStateOf<String?>(null)}
    TextButton(onClick={show=true}){
        Text("Club changes · "+s.drafts.size+if(s.drafts.any{it.problem.isNotEmpty()})" need review" else " waiting to sync")
    }
    if(show)AlertDialog(onDismissRequest={show=false},title={Text("Saved on this device")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Sync now sends pending changes. Retry a rejected edit separately to check it against the latest club data.")
            for(row in s.drafts){
                HorizontalDivider()
                Text(row.club+" · "+human(row.kind),style=MaterialTheme.typography.labelMedium)
                Text(row.title)
                if(row.preview.isNotEmpty())Text(row.preview.joinToString(", "){player->
                    player.optString("display_name")+when{
                        player.optBoolean("captain")->" (C)"
                        player.optBoolean("vice_captain")->" (VC)"
                        player.optString("selection")=="SUBSTITUTE"->" (sub)"
                        else->""
                    }
                },style=MaterialTheme.typography.bodySmall)
                if(row.problem.isNotEmpty()){
                    Text(row.problem,color=MaterialTheme.colorScheme.error)
                    if(row.isDirectoryEdit())TextButton(enabled=!s.busy,onClick={vm.syncClubs(retryEdit=row.id);show=false}){Text("Retry saved edit")}
                    TextButton(onClick={if(discard==row.id){vm.syncClubs(row.id);discard=null}else discard=row.id}){
                        Text(if(discard==row.id)"Confirm discard" else "Discard rejected change")
                    }
                }
            }
        }},
        confirmButton={TextButton(onClick={vm.syncClubs();show=false},enabled=!s.busy){Text("Sync now")}},
        dismissButton={TextButton(onClick={show=false}){Text("Close")}})
}

@Composable private fun DeliveryRows(over:JSONObject,plays:List<JSONObject>,name:((String)->String)?=null,open:((String)->Unit)?=null){
    if(plays.isEmpty())return
    var expanded by rememberSaveable(over.optInt("number")){mutableStateOf(false)}
    if(plays.size<over.optInt("deliveries"))Text("Latest deliveries in this over",style=MaterialTheme.typography.labelSmall)
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        plays.forEach{p->
            val n=p.optInt("runsAdded")
            val chip=when{
                !p.isNull("dismissal")->"W"
                p.optString("type")=="WIDE"->"${n}wd"
                p.optString("type")=="NO_BALL"->"${n}nb"
                n==0->"·"
                else->n.toString()
            }
            BallChip(chip)
        }
    }
    TextButton(onClick={expanded=!expanded}){Text(if(expanded)"Hide deliveries" else "Ball by ball · "+plays.size)}
    if(expanded)for(p in plays){
        fun label(key:String,alias:String)=if(!p.isNull(key) && name!=null)name(p.optString(key)) else p.optString(alias,"")
        val n=p.optInt("runsAdded")
        val wicket=!p.isNull("dismissal")
        val call=when{
            p.optString("type")=="WIDE"->"Wide · $n total"
            p.optString("type")=="NO_BALL"->"No ball · $n total"
            p.optString("runKind")=="LEG_BYE"->"$n leg bye"+if(n==1)"" else "s"
            p.optString("runKind")=="BYE"->"$n bye"+if(n==1)"" else "s"
            p.optBoolean("boundary") && n==4->"FOUR"
            p.optBoolean("boundary") && n==6->"SIX"
            n==0 && wicket->""
            n==0->"Dot ball"
            n==1->"1 run"
            else->"$n runs"
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Text("${over.optInt("number")-1}.${p.optInt("ball")}",style=MaterialTheme.typography.labelLarge)
            Column(Modifier.weight(1f)){
                Text(label("bowlerId","bowler")+" to "+label("strikerId","striker"),Modifier.clickable(enabled=open!=null){open?.invoke(p.optString("strikerId"))},style=MaterialTheme.typography.bodySmall)
                val out=if(wicket)listOf("OUT",label("dismissed","out"),human(p.optString("dismissal")),label("fielderId","fielder")).filter{it.isNotBlank() && it!="null"}.joinToString(" · ") else ""
                Text(listOf(call,out,if(p.optBoolean("retiredAtLimit"))"Retired at limit" else "").filter{it.isNotBlank()}.joinToString(" · "),style=MaterialTheme.typography.labelLarge,color=if(wicket)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
            Text("${p.optInt("score")}/${p.optInt("wickets")}",style=MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable internal fun InningsLeaders(row:JSONObject,names:Map<String,String>){
    val bat=row.optJSONObject("batting")?:return
    val bowl=row.optJSONObject("bowling")?:JSONObject()
    val best=bat.keys().asSequence().maxByOrNull{bat.getJSONObject(it).optInt("runs")}
    val lead=bowl.keys().asSequence().sortedWith(compareByDescending<String>{bowl.getJSONObject(it).optInt("wickets")}.thenBy{bowl.getJSONObject(it).optInt("runs")}).firstOrNull()
    if(best!=null || lead!=null)Surface(shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.primaryContainer){
        Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            if(best!=null){
                val b=bat.getJSONObject(best)
                Text("Top scorer · "+(names[best]?:best.takeIf{it.startsWith("Batter ")}?:"Batter")+"   ${b.optInt("runs")} (${b.optInt("balls")})",style=MaterialTheme.typography.labelLarge)
            }
            if(lead!=null){
                val b=bowl.getJSONObject(lead)
                Text("Bowling · "+(names[lead]?:lead.takeIf{it.startsWith("Bowler ")}?:"Bowler")+"   ${b.optInt("wickets")}/${b.optInt("runs")} in "+oversText(b.optInt("balls"))+" ov",style=MaterialTheme.typography.labelLarge)
            }
        }
    }
}
