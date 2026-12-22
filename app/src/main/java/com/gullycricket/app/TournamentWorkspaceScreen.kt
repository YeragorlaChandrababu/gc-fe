package com.gullycricket.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.time.ZoneId

private fun choices(rows:List<JSONObject>)=rows.map{it.getString("id") to it.optString("name")}
@Composable internal fun TournamentWorkspaceScreen(vm:CricketViewModel,s:CricketState){
    val w=s.workspace?:return;val t=s.tournamentWorkspace;val d=t.detail
    val admin=w.org.role in setOf("OWNER","ADMIN")
    var filter by remember(w.org.id){mutableStateOf("")}
    var action by remember(w.org.id,d?.optString("id")){mutableStateOf<String?>(null)}
    var target by remember{mutableStateOf<JSONObject?>(null)}
    var page by androidx.compose.runtime.saveable.rememberSaveable(d?.optString("id")){mutableStateOf("Overview")}
    BackHandler(enabled=!s.busy){vm.tournamentBack()}
    RefreshList(s.refreshing,{vm.tournamentRefresh()},Modifier.fillMaxSize(),contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{Heading(d?.getString("name")?:w.org.name,
            if(d==null)null else human(d.optString("competition_type"))+" · "+human(d.optString("status")),
            enabled=!s.busy){
                if(d==null && admin)FilledTonalButton(onClick={action="Create"},enabled=!s.busy){Text("New tournament")}
                if(d!=null && t.attempts==null)Options("Tournament options",!s.busy,buildList<Pair<String,()->Unit>>{
                    add("Leaders" to {vm.openInsights("LEADERS",title="Tournament leaders",tournament=d.getString("id"))})
                    add("Awards" to {vm.openAwards("tournaments",d.getString("id"))})
                    if(admin)add((if(d.optString("visibility")=="PUBLIC")"Make private" else "Publish tournament") to {action="Visibility"})
                })
            }
        }
        if(d==null){
            item{ClubTabs(vm,w,s.busy)}
            item{DirectoryFilter(t.tournaments,"status",filter){filter=it}}
            if(w.loaded && t.tournaments.isEmpty())item{EmptyNotice("No tournaments yet.",R.drawable.gc_trophy)}
            if(t.tournaments.isEmpty() && !w.loaded && s.refreshing)item{ListPlaceholder()}
            items(t.tournaments.filter{filter.isEmpty() || it.optString("status")==filter},key={it.getString("id")}){r->OutlinedCard(onClick={vm.tournamentOpen(r.getString("id"))},enabled=!s.busy,modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                Heading(r.getString("name"),listOf(r.optString("season"),formatLabel(r.optString("format")),human(r.optString("competition_type"))).filter{it.isNotBlank()}.joinToString(" · ")){
                    StatusTag(r.optString("status"))
                    Options("Tournament actions",!s.busy,listOf(
                        "Leaders" to {vm.openInsights("LEADERS",title="Tournament leaders",tournament=r.getString("id"))},
                        "Awards" to {vm.openAwards("tournaments",r.getString("id"))}
                    ))
                }
                Text(r.optInt("overs").toString()+" overs · "+r.optInt("team_size")+" a side · "+human(r.optString("visibility")),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
            }}}
            if(t.more)item{TextButton(onClick={vm.tournamentRefresh(true)},enabled=!s.busy){Text("Load more")}}
        }else if(t.attempts!=null){
            items(t.attempts){r->OutlinedCard(onClick={vm.tournamentMatch(r.getString("match_id"))},enabled=!s.busy,modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                StatusTag(r.optString("status"));Text(activityTime(r.optString("scheduled_start")));ResultStrip(resultLabel(r,t.teams))
            }}}
        }else{
            val pending=s.drafts.filter{it.target==d.optString("id") && (it.kind=="entry" || it.kind in tournamentChanges)}
            val progressing=pending.any{it.kind in progressChanges}
            items(pending){change->Text(change.title+if(change.problem.isBlank())" · Waiting to sync" else " · Check saved changes",color=MaterialTheme.colorScheme.tertiary)}
            val status=d.getString("status");val type=d.getString("competition_type")
            item{PitchSummary(d);Text(formatLabel(d.optString("format"))+" · "+d.optInt("overs")+" overs",style=MaterialTheme.typography.labelLarge)}
            val pages=listOf("Overview","Entries","Fixtures")+(if(type!="KNOCKOUT")listOf("Standings")else emptyList())+
                (if(type in setOf("KNOCKOUT","GROUP_KNOCKOUT"))listOf("Bracket")else emptyList())
            item{androidx.compose.foundation.lazy.LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                items(pages){section->FilterChip(selected=page==section,onClick={page=section},label={Text(section)})}
            }}
            if(status=="REGISTRATION")item{Actions{
                Button(onClick={action="Register"},enabled=!s.busy && !progressing){Text("Register team")}
                if(admin)OutlinedButton(onClick={action="Generate"},enabled=!s.busy && pending.isEmpty()){Text("Generate fixtures")}
            }}
            if(admin && status=="IN_PROGRESS")item{Button(onClick={action=if(type in setOf("KNOCKOUT","GROUP_KNOCKOUT"))"Advance" else "Finish"},enabled=!s.busy && pending.isEmpty()){Text(if(type in setOf("KNOCKOUT","GROUP_KNOCKOUT"))"Advance competition" else "Finish league")}}
            when(page){
                "Overview"->item{Column(verticalArrangement=Arrangement.spacedBy(8.dp)){TournamentOverview(d,t.entries,t.standings,t.teams)}}
                "Bracket"->item{Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                    if(!d.has("bracket"))Text("Bracket requires the updated backend.")
                    else TournamentBracket(jsonRows(d.getJSONArray("bracket").toString()),false,vm::tournamentMatch,!s.busy)
                }}
                "Entries"->items(t.entries){r->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){
                    Text(r.optString("name"),style=MaterialTheme.typography.titleMedium);Text("Seed "+r.optInt("seed")+" · Group "+r.optInt("group_number")+" · "+human(r.optString("status")))
                    if(admin && status=="REGISTRATION" && r.optString("status")=="PENDING")Actions{
                        TextButton(onClick={target=r;action="Approve"},enabled=!s.busy && !progressing && pending.none{it.team==r.optString("team_id")}){Text("Approve")}
                        TextButton(onClick={target=r;action="Reject"},enabled=!s.busy && !progressing && pending.none{it.team==r.optString("team_id")}){Text("Reject")}
                    }
                }}}
                "Fixtures"->{
                    items(t.fixtures,key={it.getString("id")}){r->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                        Text(human(r.optString("phase"))+" · Round "+r.optInt("round_number")+" · Match "+r.optInt("slot"),style=MaterialTheme.typography.labelMedium)
                        Text(r.optString("home_name")+" vs "+r.optString("away_name"),style=MaterialTheme.typography.titleMedium)
                        val state=if(r.isNull("match_status"))"Unscheduled" else human(r.optString("match_status"))
                        StatusTag(state)
                        ResultStrip(resultLabel(r,t.teams))
                        Actions{
                            if(!r.isNull("current_match_id"))TextButton(onClick={vm.tournamentMatch(r.getString("current_match_id"))},enabled=!s.busy){Text("Open match")}
                            TextButton(onClick={vm.tournamentAttempts(r.getString("id"))},enabled=!s.busy){Text("History")}
                        val replay=r.optString("match_status") in setOf("CANCELLED","ABANDONED") || (r.optString("phase")=="KNOCKOUT" && r.optString("outcome")=="TIE")
                        if(admin && status=="IN_PROGRESS" && (r.isNull("current_match_id") || replay))TextButton(onClick={target=r;action="Schedule"},enabled=!s.busy && !progressing && pending.none{it.team==r.optString("id")}){Text(if(replay)"Replay fixture" else "Schedule fixture")}
                    }
                    }}}
                    if(t.moreFixtures)item{TextButton(onClick={vm.tournamentRefresh(true)},enabled=!s.busy){Text("Load more fixtures")}}
                }
                "Standings"->{
                    item{Text("Points and net run rate",style=MaterialTheme.typography.titleMedium)}
                    items(t.standings){r->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){
                        Row{Text("#"+r.optInt("rank")+" "+r.optString("teamName"),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium);Text(r.optInt("points").toString()+" pts")}
                        Text("Group "+r.optInt("group")+" · P "+r.optInt("played")+" · W "+r.optInt("won")+" · L "+r.optInt("lost")+" · T "+r.optInt("tied"))
                        Text("NRR "+if(r.isNull("netRunRate"))"—" else r.optString("netRunRate"))
                    }}}
                }
            }
        }
    }
    action?.let{TournamentDialog(it,t,target,s.busy,vm,s.drafts){action=null;target=null}}
}
@Composable private fun TournamentDialog(action:String,t:TournamentWorkspace,target:JSONObject?,busy:Boolean,vm:CricketViewModel,drafts:List<ClubDraft>,dismiss:()->Unit){
    var name by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("")};var season by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("")}
    var type by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("ROUND_ROBIN")};var format by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("T20")}
    val pitch=rememberPitchOptions()
    var overs by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("20")};var size by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("11")}
    var groups by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("1")};var win by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("2")};var tie by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("1")}
    var squad by androidx.compose.runtime.saveable.rememberSaveable(t.selectedTeam){mutableStateOf("")};var seed by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("1")};var group by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("1")}
    var venue by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("")};var start by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("")};var end by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("")}
    val from=runCatching{matchInstant(start)}.getOrNull();val to=runCatching{matchInstant(end)}.getOrNull()
    val valid=when(action){
        "Create"->pitch.validLimits(format,overs,size) && name.isNotBlank() && name.length<=120 && season.length<=80 && overs.toIntOrNull()?.let{it in 1..50}==true &&
            size.toIntOrNull()?.let{it in (if(format in setOf("T20","ODI"))5 else 2)..11}==true &&
            win.toIntOrNull()?.let{it in 1..10}==true && tie.toIntOrNull()?.let{it in 0..(win.toIntOrNull()?:0)}==true
        "Register"->drafts.none{it.kind=="entry" && it.target==t.detail?.optString("id") && it.team==t.selectedTeam} && t.selectedTeam.isNotBlank() && t.squads.any{it.optString("id")==squad}
        "Schedule"->target!=null && venue.isNotEmpty() && from!=null && to!=null && to.isAfter(from) && java.time.Duration.between(from,to)<=java.time.Duration.ofDays(1)
        "Approve","Reject"->target!=null
        else->true
    }
    AlertDialog(onDismissRequest=dismiss,title={Text(action+" tournament")},text={
        LazyColumn(Modifier.heightIn(max=460.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            when(action){
                "Create"->{
                    item{CompactField(name,{name=it},"Name")};item{CompactField(season,{season=it},"Season")}
                    item{Choice("Competition",type,listOf("ROUND_ROBIN","GROUP_LEAGUE","KNOCKOUT","GROUP_KNOCKOUT").map{it to human(it)}){type=it;groups=if(it.startsWith("GROUP"))"2" else "1"}}
                    if(type=="GROUP_LEAGUE")item{Choice("Groups",groups,(2..8).map{it.toString() to it.toString()}){groups=it}}
                    item{Choice("Format",format,gameFormats){format=it;formatOvers(it)?.let{n->overs=n.toString()}}}
                    if(format=="CUSTOM" || format==SHORT_PITCH)item{CompactField(overs,{overs=it},"Overs")}
                if(format==SHORT_PITCH)item{PitchEditor(pitch)}
                    item{Choice("Team size",size,(2..11).map{it.toString() to it.toString()}){size=it}}
                    item{LimitEditor(format,overs,size,pitch)}
                    item{Choice("Win points",win,(1..10).map{it.toString() to it.toString()}){win=it;if(tie.toInt()>it.toInt())tie=it}}
                    item{Choice("Tie points",tie,(0..win.toInt()).map{it.toString() to it.toString()}){tie=it}}
                }
                "Register"->{
                    item{Choice("Team",t.selectedTeam,choices(t.teams)){if(!busy)vm.tournamentTeam(it)}}
                    item{Choice("Squad",squad,choices(t.squads)){squad=it}}
                    item{Choice("Seed",seed,(1..32).map{it.toString() to it.toString()}){seed=it}}
                    item{Choice("Group",group,(1..(t.detail?.optInt("group_count",1)?:1)).map{it.toString() to it.toString()}){group=it}}
                }
                "Schedule"->{
                    item{Choice("Venue",venue,choices(t.venues)){venue=it}}
                    item{Text("Time zone: "+ZoneId.systemDefault().id)}
                    item{SchedulePicker("Start",start){start=it}}
                    item{SchedulePicker("End",end,start){end=it};if(end.isNotEmpty() && from!=null && to!=null && (!to.isAfter(from) || java.time.Duration.between(from,to)>java.time.Duration.ofDays(1)))Text("Choose an end within 24 hours after the start.",color=MaterialTheme.colorScheme.error)}
                }
                "Generate"->item{Text("Approved squads will be frozen and registration closed. All pending entries must be reviewed first.")}
                "Advance"->item{Text("All required results must be approved. Ambiguous qualification ties will prevent advancement.")}
                "Finish"->item{Text("Finish this league once all fixtures have approved results?")}
                "Visibility"->item{Text("Change tournament public visibility? Individual match visibility remains separate.")}
                else->item{Text("Confirm this registration decision.")}
            }
        }
    },confirmButton={Button(enabled=valid && !busy,onClick={
        val b=JSONObject()
        when(action){
            "Create"->vm.tournamentWrite("create",b.put("name",name.trim()).put("season",season.trim()).put("competitionType",type).put("format",format).put("overs",overs.toInt()).put("teamSize",size.toInt()).withPitchOptions(format,pitch).put("groupCount",groups.toInt()).put("winPoints",win.toInt()).put("tiePoints",tie.toInt()))
            "Register"->vm.tournamentWrite("entries",b.put("teamId",t.selectedTeam).put("squadId",squad).put("seed",seed.toInt()).put("groupNumber",group.toInt()))
            "Approve","Reject"->vm.tournamentWrite("review",b.put("approve",action=="Approve"),requireNotNull(target).getString("team_id"))
            "Schedule"->vm.tournamentWrite("schedule",b.put("venueId",venue).put("scheduledStart",requireNotNull(from).toString()).put("scheduledEnd",requireNotNull(to).toString()),requireNotNull(target).getString("id"))
            "Visibility"->vm.tournamentWrite("visibility",b.put("public",t.detail?.optString("visibility")!="PUBLIC"))
            else->vm.tournamentWrite(action.lowercase())
        };dismiss()
    }){Text("Confirm")}},dismissButton={TextButton(onClick=dismiss){Text("Cancel")}})
}
