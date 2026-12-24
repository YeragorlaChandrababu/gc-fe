package com.gullycricket.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gullycricket.app.offline.*
import org.json.JSONObject
import java.util.UUID

private fun overs(balls:Int)="${balls/6}.${balls%6}"
@Composable internal fun ScoringScreen(vm:CricketViewModel,s:CricketState){
    val m=s.matchWorkspace;val d=m.detail?:return;val a=s.account?:return
    val match=d.getString("id")
    val local=m.localScore
    val innings=local?.innings
    val names=m.lineups.associate{it.optString("player_id") to it.optString("display_name")}
    val teams=m.teams.associate{it.optString("id") to it.optString("name")}
    fun name(id:UUID?)=id?.let{names[it.toString()]?:it.toString().take(8)}?:"—"
    fun team(id:String)=teams[id]?:id.take(8)
    LaunchedEffect(a.id,match){vm.observeLocalScoring(a.id,match)}
    var handover by remember(match){mutableStateOf("")}
    var undoReason by remember(match){mutableStateOf("")}
    var review by remember(match){mutableStateOf<ScoreReview?>(null)}
    var archiveOpen by remember(match){mutableStateOf(false)}
    var undoPending by remember(match){mutableStateOf<JournalDelivery?>(null)}
    fun eventText(raw:String):String{
        val body=JSONObject(raw)
        if(body.has("reason"))return "Undo confirmed delivery · "+body.optString("reason")
        if(!body.has("delivery"))return "Start chase · "+name(UUID.fromString(body.getString("striker")))+" and "+name(UUID.fromString(body.getString("nonStriker")))
        val ball=decodeDelivery(body.getJSONObject("delivery"))
        if(ball.retirement())return human(requireNotNull(ball.dismissal).name)+" · "+name(ball.dismissed)
        return name(ball.bowler)+" · "+human(ball.type.name)+" · "+human(ball.runKind.name)+" "+ball.runs+
            (if(ball.boundary)" boundary" else "")+(ball.dismissal?.let{" · "+human(it.name)+" · "+name(ball.dismissed)}?:"")+(ball.fielder?.let{" · "+name(it)}?:"")+
            (if(ball.dismissal==null && ball.nextBatter!=null)" · Retirement → "+name(ball.nextBatter) else "")
    }
    var undoDialog by remember(match,local?.snapshot?.revision){mutableStateOf(false)}
    var showDevice by remember(match){mutableStateOf(false)}
    var sixDialog by remember(match,innings?.number,innings?.legalBalls,innings?.striker){mutableStateOf(false)}
    var limitBall by remember(match,innings){mutableStateOf<Delivery?>(null)}
    var advanced by remember(match){mutableStateOf(false)}
    var bowler by remember(match,innings?.number,innings?.legalBalls?.div(6),innings?.currentBowler){mutableStateOf(innings?.currentBowler?.toString()?:"")}
    val availableBowlers=innings?.bowlingPlayers?.filter{p->(innings.currentBowler==null && (innings.rules.consecutiveOvers || p!=innings.previousBowler) || p==innings.currentBowler) &&
        (innings.bowling[p]?.balls?:0)<innings.rules.maxBowlerOvers*6}?.sortedBy{names[it.toString()]}?:emptyList()
    val eligible=availableBowlers.filter{innings?.canFinishRotation(it)==true}
    val selected=eligible.firstOrNull{it.toString()==bowler}
    val usable=local!=null && !local.snapshot.blocked && m.lease?.optBoolean("currentDevice")!=false
    val canBall=usable && local?.status=="IN_PROGRESS" && innings?.complete==false && selected!=null && !s.busy
    Column(Modifier.fillMaxSize()){
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp).heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
            Text(team(d.getString("home_team_id"))+" vs "+team(d.getString("away_team_id")),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            if(usable)TextButton(onClick={showDevice=!showDevice}){
                Text(when{
                    showDevice->"Hide details"
                    s.syncingMatch==match->"Syncing…"
                    local?.status=="CORRECTION_PENDING"->"Undo queued"
                    local?.pending?.isNotEmpty()==true->"Pending · "+local.pending.size
                    else->"Synced"
                })
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f),contentPadding=PaddingValues(horizontal=12.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        if(pitchSummary(d)!=null)item{PitchSummary(d)}
        if(!usable || showDevice)item{OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(when{local?.snapshot?.blocked==true->"Sync conflict — scoring blocked";m.lease?.optBoolean("currentDevice")==false->"Another device is authorized";local==null->"Authorization required";local.status=="CORRECTION_PENDING"->"Undo waiting for sync · Scoring paused";local.pending.isNotEmpty()->"Provisional score · ${local.pending.size} pending";else->"Last confirmed score"},style=MaterialTheme.typography.titleMedium,color=if(local?.snapshot?.blocked==true)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            if(BuildConfig.DEBUG && local!=null)Text("Revision ${local.snapshot.revision} · Device ${local.snapshot.generation}",style=MaterialTheme.typography.labelSmall)
            if(local?.snapshot?.blocked==true){
                if(local.pending.isNotEmpty()){
                    Text("Your original events are saved here. Check the server before resolving the conflict.")
                    OutlinedButton(onClick={vm.reconcileBalls{review=it}},enabled=!s.busy){Text("Check server event history")}
                }else Text("Refresh scoring authorization to continue.")
            }
            TextButton(onClick={archiveOpen=true}){Text("Archived events")}
            if(local==null || local.pending.isEmpty())OutlinedButton(onClick={vm.authorizeScoring()},enabled=!s.busy){Text(if(local==null)"Authorize scoring device" else "Refresh authorization")}
            if(local!=null && local.pending.isNotEmpty())OutlinedButton(onClick=vm::syncBalls,enabled=!s.busy && !local.snapshot.blocked && s.syncingMatch==null){Text(if(s.syncingMatch==match)"Syncing deliveries…" else "Sync pending events")}
            if(m.lease?.optBoolean("currentDevice")==false && (local==null || local.pending.isEmpty())){
                Text("Takeover may strand unsynchronized events on the previous device. Confirm with the other scorer first.")
                CompactField(handover,{handover=it},"Handover reason")
                Button(onClick={vm.authorizeScoring(handover)},enabled=!s.busy && handover.isNotBlank() && handover.length<=500){Text("Take over scoring")}
            }
        }}}
        if(m.scorecard?.optJSONObject("result")!=null)item{ResultStrip(resultLabel(m.scorecard?.optJSONObject("result"),m.teams),m.scorecard?.optBoolean("finalized")!=true)}
        if(innings!=null)item{
            Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.primaryContainer)){
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Text(team(innings.battingTeam.toString())+" · Innings "+innings.number,style=MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.weight(1f)){ScoreNumber("${innings.runs}/${innings.wickets}",true)}
                    Text("${overs(innings.legalBalls)} / ${innings.rules.overs} overs",style=MaterialTheme.typography.titleSmall)
                }
                    Text("Run rate "+rateText(innings.runs,innings.legalBalls)+" · "+(innings.rules.overs*6-innings.legalBalls).coerceAtLeast(0)+" balls left",style=MaterialTheme.typography.labelLarge)
                    innings.target?.let{Text("Target $it")}
                    chaseProgress(innings.target,innings.runs,innings.legalBalls,innings.rules.overs,innings.complete)?.let{chase->
                        Text("${chase.runsNeeded} from ${chase.ballsRemaining} balls · Required rate ${chase.requiredRate}")
                    }
                    if(innings.freeHit && !innings.complete)StatusTag("Free hit")
                    Text("Extras ${innings.wides+innings.noBalls+innings.byes+innings.legByes}  ·  Wd ${innings.wides}  Nb ${innings.noBalls}  B ${innings.byes}  Lb ${innings.legByes}")
                }
            }
        }
        if(innings!=null && !innings.complete){
            item{OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                Row{Text("Batters",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall);Text("R (B)    4s / 6s    SR",style=MaterialTheme.typography.labelMedium)}
                if(innings.striker==innings.nonStriker)Text("Last batter standing",color=MaterialTheme.colorScheme.primary)
                listOf(innings.striker,innings.nonStriker).distinct().forEachIndexed{i,id->
                    val b=innings.batting.getValue(id)
                    Row{Text(name(id)+if(i==0)" *" else "",Modifier.weight(1f));Text("${b.runs} (${b.balls})    ${b.fours} / ${b.sixes}    "+rateText(b.runs,b.balls,100))}
                }
            }}}
            if(eligible.size<availableBowlers.size)item{
                Text("Some bowlers are unavailable to keep a legal rotation for the remaining overs.",style=MaterialTheme.typography.bodySmall)
            }
            item{Choice("Bowler",selected?.toString()?:"",eligible.map{it.toString() to (name(it)+" · "+overs(innings.bowling[it]?.balls?:0)+"/"+innings.rules.maxBowlerOvers+" ov")}){bowler=it}}
            if(selected!=null)item{val b=innings.bowling[selected]?:Bowling();Text("Bowling: ${overs(b.balls)} overs · ${b.runs} runs · ${b.wickets} wickets · Econ "+rateText(b.runs,b.balls)+"")}
            item{Text("Runs off the bat",style=MaterialTheme.typography.titleMedium)}
            item{Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                listOf(0,1,2,3,4,6).chunked(3).forEach{runs->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        runs.forEach{r->
                            val out=r==6 && innings.rules.sixOut && !innings.freeHit
                            Button(onClick={if(out)sixDialog=true else selected?.let{val ball=Delivery(it,runs=r,boundary=r>=4);if(innings.needsRetirement(ball))limitBall=ball else vm.recordBall(ball)}},
                                enabled=canBall,modifier=Modifier.weight(1f).heightIn(min=52.dp),
                                shape=MaterialTheme.shapes.medium,contentPadding=PaddingValues(8.dp),
                                colors=if(out)ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.error,contentColor=MaterialTheme.colorScheme.onError) else if(r>=4)ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors()){
                                Text(if(out)"6 OUT" else r.toString(),style=if(out)MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                            }
                        }
                    }
                }
            }}
            item{Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                OutlinedButton(onClick={selected?.let{vm.recordBall(Delivery(it,DeliveryType.WIDE,RunKind.WIDE))}},enabled=canBall,modifier=Modifier.weight(1f)){Text(if(innings.rules.wideRun)"Wide +1" else "Wide +0")}
                OutlinedButton(onClick={selected?.let{vm.recordBall(Delivery(it,DeliveryType.NO_BALL))}},enabled=canBall,modifier=Modifier.weight(1f)){Text(if(innings.rules.noBallRun)"No ball +1" else "No ball +0")}
            }}
            item{Button(onClick={advanced=true},enabled=canBall,modifier=Modifier.fillMaxWidth(),
                colors=ButtonDefaults.buttonColors(containerColor=MaterialTheme.colorScheme.tertiary,contentColor=MaterialTheme.colorScheme.onTertiary)){
                Text("Extras, wickets or retirement")
            }}
        }
        if(usable && local!=null && local.status in setOf("TOSS_COMPLETED","INNINGS_BREAK")){
            item{OpeningForm(m,local,vm,s.busy,names)}
        }
        if(usable && local!=null && local.pending.isEmpty() && local.status in setOf("IN_PROGRESS","INNINGS_BREAK","AWAITING_RESULT_APPROVAL"))item{
            OutlinedButton(onClick={undoDialog=true},enabled=!s.busy){Text("Undo last confirmed ball")}
        }
        val last=local?.pending?.lastOrNull()
        if(usable && last!=null && !last.dispatched)item{
            OutlinedButton(onClick={undoPending=last},enabled=!s.busy){
                Text(if(JSONObject(last.body).has("delivery"))"Undo unsent ball" else if(JSONObject(last.body).has("reason"))"Cancel undo request" else "Undo chase start")
            }
        }
        if(local?.status=="AWAITING_RESULT_APPROVAL")item{Text(if(local.pending.isEmpty())"Return to match details for official result approval." else "Synchronize all deliveries before result approval.")}
        if((showDevice || !usable) && local!=null && local.pending.isNotEmpty()){
            item{HorizontalDivider();Text("Pending events",style=MaterialTheme.typography.titleMedium)}
            items(local.pending.asReversed(),key={it.eventId}){row->
                Text("#${row.expectedRevision+1} · "+eventText(row.body),style=MaterialTheme.typography.bodySmall)
            }
        }
    }
    }
    undoPending?.let{row->
        AlertDialog(onDismissRequest={undoPending=null},title={Text("Undo unsent event?")},
            text={Text(eventText(row.body)+"\nThis event will move to the local archive.")},
            confirmButton={Button(onClick={undoPending=null;vm.undoLocal(row.eventId)},enabled=!s.busy){Text("Undo")}},
            dismissButton={TextButton(onClick={undoPending=null}){Text("Cancel")}})
    }
    if(archiveOpen){
        val rows by produceState<List<ArchivedScore>?>(null,a.id,match){value=vm.archivedScores(a.id,match)}
        AlertDialog(onDismissRequest={archiveOpen=false},title={Text("Archived events")},
            text={LazyColumn(Modifier.heightIn(max=390.dp)){
                if(rows==null)item{SmallProgress()}
                else if(rows?.isEmpty()==true)item{Text("No archived events on this device.")}
                items(rows.orEmpty()){row->
                    Text(row.reason+" · #"+(JSONObject(row.body).optLong("expectedRevision")+1),style=MaterialTheme.typography.labelMedium)
                    Text(eventText(row.body),style=MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                }
            }},confirmButton={TextButton(onClick={archiveOpen=false}){Text("Close")}})
    }
    review?.let{r->
        var confirmed by remember(r){mutableStateOf(false)}
        val server=remember(r){project(r.snapshot,emptyList())}
        fun summary(score:LocalScore?)=score?.innings?.let{team(it.battingTeam.toString())+" "+it.runs+"/"+it.wickets+" ("+overs(it.legalBalls)+")"}?:"No innings"
        AlertDialog(onDismissRequest={review=null},title={Text("Review scoring conflict")},
            text={LazyColumn(Modifier.heightIn(max=410.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                item{Text("Server · "+summary(server));Text("Device · "+summary(local))}
                item{Text("${r.matched} of ${r.ids.size} events match. Accepting the server score archives this queue on this device. Unmatched events will not be sent.")}
                items(local?.pending.orEmpty().drop(r.matched)){row->Text(eventText(row.body),style=MaterialTheme.typography.bodySmall)}
                item{Row(verticalAlignment=Alignment.CenterVertically){
                    Checkbox(confirmed,{confirmed=it});Text("I checked this score with the match officials.")
                }}
            }},confirmButton={Button(enabled=confirmed && !s.busy,onClick={review=null;vm.acceptServer(r)}){Text("Use server score")}},
            dismissButton={TextButton(onClick={review=null}){Text("Keep pending")}})
    }
    if(undoDialog)AlertDialog(onDismissRequest={undoDialog=false},title={Text("Undo confirmed delivery")},text={
        Column{Text("The reason is recorded. Scoring pauses until the server confirms the undo.");CompactField(undoReason,{undoReason=it},"Reason")}
    },confirmButton={Button(enabled=!s.busy && undoReason.isNotBlank() && undoReason.length<=500,onClick={local?.let{vm.queueUndo(it.snapshot.revision,undoReason)};undoDialog=false;undoReason=""}){Text("Undo")}},dismissButton={TextButton(onClick={undoDialog=false}){Text("Cancel")}})
    val pendingLimit=limitBall
    if(pendingLimit!=null && innings!=null && canBall){
        val choices=innings.battingPlayers.filter{it !in innings.batting}.map{it.toString() to name(it)}.sortedBy{it.second}
        var incoming by remember(pendingLimit){mutableStateOf("")}
        AlertDialog(onDismissRequest={limitBall=null},title={Text("Retirement at "+innings.rules.retireAt+" runs")},
            text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text(name(innings.striker)+" reaches "+(innings.batting.getValue(innings.striker).runs+pendingLimit.runs)+". No wicket is charged. This batter can return later.")
                Choice("Incoming batter",incoming,choices){incoming=it}
            }},
            confirmButton={Button(enabled=choices.any{it.first==incoming},onClick={
                limitBall=null
                vm.recordBall(pendingLimit.copy(nextBatter=UUID.fromString(incoming)))
            }){Text("Record and retire")}},
            dismissButton={TextButton(onClick={limitBall=null}){Text("Cancel")}})
    }
    if(sixDialog && innings!=null && selected!=null && canBall){
        val last=innings.wickets+1>=innings.rules.wicketLimit() || innings.legalBalls+1>=innings.rules.overs*6
        val solo=!last && innings.rules.lastBatter && innings.wickets+1==innings.rules.teamSize-1
        var next by remember(innings.striker){mutableStateOf("")}
        val options=innings.replacements().map{it.toString() to name(it)}.sortedBy{it.second}
        AlertDialog(onDismissRequest={sixDialog=false},title={Text("Six out")},
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text(name(innings.striker)+" is out. No runs added. The bowler gets the wicket.")
                if(last)Text("This ends the innings.")
                else if(solo)Text("The last batter continues alone.")
                else Choice("Incoming batter",next,options){next=it}
            }},
            confirmButton={Button(enabled=last || solo || options.any{it.first==next},onClick={
                sixDialog=false
                vm.recordBall(Delivery(selected,dismissal=Dismissal.SIX_OUT,dismissed=innings.striker,
                    nextBatter=if(last || solo)null else UUID.fromString(next)))
            }){Text("Record wicket")}},
            dismissButton={TextButton(onClick={sixDialog=false}){Text("Cancel")}})
    }
    if(advanced && innings!=null && selected!=null)AdvancedDelivery(innings,selected,names,{advanced=false}){delivery->vm.recordBall(delivery);advanced=false}
}
@Composable private fun OpeningForm(m:MatchWorkspace,local:LocalScore,vm:CricketViewModel,busy:Boolean,names:Map<String,String>){
    val d=m.detail?:return
    val home=d.getString("home_team_id");val away=d.getString("away_team_id")
    val first=if(d.getString("toss_decision")=="BAT")d.getString("toss_winner_id") else if(d.getString("toss_winner_id")==home)away else home
    val side=if(local.status=="INNINGS_BREAK"){if(first==home)away else home}else first
    val options=m.lineups.filter{it.optString("team_id")==side && it.optString("selection")=="PLAYING"}.map{it.getString("player_id") to (names[it.getString("player_id")]?:it.getString("player_id"))}
    var striker by remember(local.status,local.snapshot.matchId){mutableStateOf("")}
    var non by remember(local.status,local.snapshot.matchId){mutableStateOf("")}
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
        Text(if(local.status=="INNINGS_BREAK")"Start second innings" else "Start first innings",style=MaterialTheme.typography.titleMedium)
        Choice("Striker",striker,options.filter{it.first!=non}){striker=it}
        Choice("Non-striker",non,options.filter{it.first!=striker}){non=it}
        Button(onClick={if(local.status=="INNINGS_BREAK")vm.startChaseOffline(striker,non) else vm.scoreCommand("innings/start",JSONObject().put("striker",striker).put("nonStriker",non))},enabled=!busy && striker.isNotEmpty() && non.isNotEmpty() && striker!=non,modifier=Modifier.fillMaxWidth()){Text(if(local.status=="INNINGS_BREAK")"Start chase" else "Start innings (online)")}
    }
}
@Composable private fun AdvancedDelivery(s:InningsState,bowler:UUID,names:Map<String,String>,dismiss:()->Unit,save:(Delivery)->Unit){
    var type by remember{mutableStateOf("LEGAL")}
    var kind by remember{mutableStateOf("BAT")}
    var runs by remember{mutableStateOf("0")}
    var boundary by remember{mutableStateOf(false)}
    var wicket by remember{mutableStateOf("")}
    var out by remember{mutableStateOf(s.striker.toString())}
    var next by remember{mutableStateOf("")}
    var fielder by remember{mutableStateOf("")}
    var crossed by remember{mutableStateOf(false)}
    val offBall=wicket=="RETIRED_HURT" || wicket=="RETIRED_OUT"
    val running=wicket=="RUN_OUT"
    val fielding=wicket in setOf("CAUGHT","STUMPED","RUN_OUT","ONE_TIP")
    fun label(id:UUID)=names[id.toString()]?:"Player"
    val available=s.replacements().map{it.toString() to (label(it)+if(it in s.batting)" · returning" else "")}.sortedBy{it.second}
    val allowed=Dismissal.entries.filter{how->when{
        how in setOf(Dismissal.RETIRED_HURT,Dismissal.RETIRED_OUT)->type=="LEGAL"
        how==Dismissal.RUN_OUT->true
        s.freeHit || type=="NO_BALL"->false
        type=="WIDE"->how==Dismissal.STUMPED || how==Dismissal.HIT_WICKET
        how==Dismissal.SIX_OUT->s.rules.sixOut
        how==Dismissal.ONE_TIP->s.rules.oneTip
        else->true
    }}
    val draft=Delivery(bowler,DeliveryType.valueOf(type),RunKind.valueOf(kind),runs.toInt(),boundary,
        wicket.takeIf{it.isNotEmpty()}?.let{Dismissal.valueOf(it)},if(wicket.isEmpty())null else UUID.fromString(out),
        if(wicket.isEmpty() || next.isEmpty())null else UUID.fromString(next),
        if(fielding && fielder.isNotBlank())UUID.fromString(fielder) else null,running && crossed)
    val retire=s.needsRetirement(draft)
    val fresh=available.filter{UUID.fromString(it.first) !in s.batting}
    val delivery=if(retire && fresh.any{it.first==next})draft.copy(nextBatter=UUID.fromString(next)) else draft
    val checked=runCatching{ScoringEngine.apply(s,delivery)}
    AlertDialog(onDismissRequest=dismiss,title={Text(if(offBall)"Record retirement" else "Record delivery")},text={
        LazyColumn(Modifier.heightIn(max=440.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            item{Choice("Delivery",type,DeliveryType.entries.map{it.name to human(it.name)}){
                type=it;runs="0";kind=if(it=="WIDE")"WIDE" else "BAT";wicket="";next="";boundary=false
            }}
            item{Choice("Wicket or retirement",wicket,listOf("" to "None")+allowed.map{it.name to if(it==Dismissal.ONE_TIP)"One-tip, one-hand catch" else human(it.name)}){
                wicket=it;out=s.striker.toString();next="";fielder="";crossed=false
                if(it!="RUN_OUT"){runs="0";kind=if(type=="WIDE")"WIDE" else "BAT"}
                boundary=false
            }}
            if(running || wicket.isEmpty()){
                item{Choice("Run type",kind,(if(type=="WIDE")listOf("WIDE")else listOf("BAT","BYE","LEG_BYE")).map{it to human(it)}){kind=it;runs="0";boundary=false}}
                val max=if(running || kind!="BAT" || (s.rules.sixOut && type=="LEGAL" && !s.freeHit))5 else 6
                item{Choice(if(running)"Completed runs before run-out" else "Runs excluding automatic penalty",runs,(0..max).map{it.toString() to it.toString()}){runs=it;boundary=it=="6"}}
                if(!running && runs=="4")item{Row(verticalAlignment=Alignment.CenterVertically){Checkbox(boundary,{boundary=it});Text("Boundary")}}
            }
            if(wicket.isNotEmpty()){
                if(running || offBall)item{Choice(if(offBall)"Retiring batter" else "Dismissed batter",out,listOf(s.striker,s.nonStriker).distinct().map{it.toString() to label(it)}){out=it}}
                if(offBall)item{Text(if(wicket=="RETIRED_HURT")"No ball or wicket charged. This batter can return at a later wicket or retirement." else "Counts as a wicket without a ball or bowler credit.")}
                if(running && s.striker!=s.nonStriker)item{Row(verticalAlignment=Alignment.CenterVertically){
                    Checkbox(crossed,{crossed=it});Text("Batters crossed on the unfinished run")
                }}
                if(fielding)item{
                    val choices=s.bowlingPlayers.filter{wicket!="STUMPED" || it!=bowler}.map{it.toString() to label(it)}.sortedBy{it.second}
                    Choice(if(wicket=="STUMPED")"Wicketkeeper" else "Fielder",fielder,listOf("" to "Not recorded")+choices){fielder=it}
                }
                if(available.isNotEmpty())item{Choice("Incoming batter",next,listOf("" to "None")+available){next=it}}
            }
            if(retire)item{
                Text("Run limit reached · "+label(s.striker)+" retires without a wicket.")
                Choice("Incoming batter",next,fresh){next=it}
            }
            checked.getOrNull()?.let{after->item{
                Text(if(after.complete)"Innings complete · ${after.runs}/${after.wickets}" else "Next on strike · "+label(after.striker),color=MaterialTheme.colorScheme.primary)
            }}
            if(checked.isFailure)item{Text(checked.exceptionOrNull()?.message?:"Invalid delivery",color=MaterialTheme.colorScheme.error)}
        }
    },confirmButton={Button(enabled=checked.isSuccess,onClick={save(delivery)}){Text(if(offBall)"Retire batter" else "Record ball")}},dismissButton={TextButton(onClick=dismiss){Text("Cancel")}})
}
