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
    var action by remember(w.org.id,d?.optString("id")){mutableStateOf<String?>(null)}
    var target by remember{mutableStateOf<JSONObject?>(null)}
    var page by androidx.compose.runtime.saveable.rememberSaveable(d?.optString("id")){mutableStateOf("Overview")}
    BackHandler(enabled=!s.busy){vm.tournamentBack()}
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{Row{TextButton(onClick=vm::tournamentBack,enabled=!s.busy){Text("Back")};TextButton(onClick={vm.tournamentRefresh()},enabled=!s.busy){Text("Refresh")}}}
        if(d==null){
            item{Text("Tournaments",style=MaterialTheme.typography.headlineSmall);Text(w.org.name)}
            if(admin)item{Button(onClick={action="Create"},enabled=!s.busy){Text("New tournament")}}
            if(t.tournaments.isEmpty() && !w.loaded && s.refreshing)item{ListPlaceholder()}
            items(t.tournaments,key={it.getString("id")}){r->OutlinedCard(onClick={vm.tournamentOpen(r.getString("id"))},enabled=!s.busy,modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                Text(r.getString("name"),style=MaterialTheme.typography.titleMedium);Text(human(r.optString("competition_type"))+" · "+human(r.optString("status")));Text(r.optString("season")+" · "+r.optString("format"))
            }}}
            if(t.more)item{TextButton(onClick={vm.tournamentRefresh(true)},enabled=!s.busy){Text("Load more")}}
        }else if(t.attempts!=null){
            item{Text("Fixture match history",style=MaterialTheme.typography.headlineSmall)}
            items(t.attempts){r->OutlinedCard(onClick={vm.tournamentMatch(r.getString("match_id"))},enabled=!s.busy,modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                Text(human(r.optString("status")));Text(r.optString("scheduled_start"))
            }}}
        }else{
            val status=d.getString("status");val type=d.getString("competition_type")
            item{Text(d.getString("name"),style=MaterialTheme.typography.headlineSmall);Text(human(type)+" · "+human(status));Text(d.optString("format")+" · "+d.optInt("overs")+" overs")}
            val pages=listOf("Overview","Entries","Fixtures")+(if(type!="KNOCKOUT")listOf("Standings")else emptyList())+
                (if(type in setOf("KNOCKOUT","GROUP_KNOCKOUT"))listOf("Bracket")else emptyList())
            item{Choice("Tournament section",page,pages.map{it to it}){page=it}}
            item{Row{TextButton(onClick={vm.openInsights("LEADERS",title="Tournament leaders",tournament=d.getString("id"))},enabled=!s.busy){Text("Leaders")};TextButton(onClick={vm.openAwards("tournaments",d.getString("id"))},enabled=!s.busy){Text("Awards")}}}
            if(admin)item{OutlinedButton(onClick={action="Visibility"},enabled=!s.busy){Text(if(d.optString("visibility")=="PUBLIC")"Make private" else "Publish tournament")}}
            if(status=="REGISTRATION"){
                item{Button(onClick={action="Register"},enabled=!s.busy){Text("Register team")}}
                if(admin)item{OutlinedButton(onClick={action="Generate"},enabled=!s.busy){Text("Generate fixtures")}}
            }
            if(admin && status=="IN_PROGRESS")item{Button(onClick={action=if(type in setOf("KNOCKOUT","GROUP_KNOCKOUT"))"Advance" else "Finish"},enabled=!s.busy){Text(if(type in setOf("KNOCKOUT","GROUP_KNOCKOUT"))"Advance competition" else "Finish league")}}
            when(page){
                "Overview"->item{Column(verticalArrangement=Arrangement.spacedBy(8.dp)){TournamentOverview(d,t.entries,t.standings,t.teams)}}
                "Bracket"->item{Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                    if(!d.has("bracket"))Text("Bracket requires the updated backend.")
                    else TournamentBracket(jsonRows(d.getJSONArray("bracket").toString()),false,vm::tournamentMatch,!s.busy)
                }}
                "Entries"->items(t.entries){r->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){
                    Text(r.optString("name"),style=MaterialTheme.typography.titleMedium);Text("Seed "+r.optInt("seed")+" · Group "+r.optInt("group_number")+" · "+human(r.optString("status")))
                    if(admin && status=="REGISTRATION" && r.optString("status")=="PENDING")Row{
                        TextButton(onClick={target=r;action="Approve"},enabled=!s.busy){Text("Approve")}
                        TextButton(onClick={target=r;action="Reject"},enabled=!s.busy){Text("Reject")}
                    }
                }}}
                "Fixtures"->{
                    items(t.fixtures,key={it.getString("id")}){r->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                        Text(human(r.optString("phase"))+" · Round "+r.optInt("round_number")+" · Match "+r.optInt("slot"),style=MaterialTheme.typography.labelMedium)
                        Text(r.optString("home_name")+" vs "+r.optString("away_name"),style=MaterialTheme.typography.titleMedium)
                        val state=if(r.isNull("match_status"))"Unscheduled" else human(r.optString("match_status"))
                        Text(state)
                        Row{
                            if(!r.isNull("current_match_id"))TextButton(onClick={vm.tournamentMatch(r.getString("current_match_id"))},enabled=!s.busy){Text("Open match")}
                            TextButton(onClick={vm.tournamentAttempts(r.getString("id"))},enabled=!s.busy){Text("History")}
                        }
                        val replay=r.optString("match_status") in setOf("CANCELLED","ABANDONED") || (r.optString("phase")=="KNOCKOUT" && r.optString("outcome")=="TIE")
                        if(admin && status=="IN_PROGRESS" && (r.isNull("current_match_id") || replay))TextButton(onClick={target=r;action="Schedule"},enabled=!s.busy){Text(if(replay)"Replay fixture" else "Schedule fixture")}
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
    action?.let{TournamentDialog(it,t,target,s.busy,vm){action=null;target=null}}
}
@Composable private fun TournamentDialog(action:String,t:TournamentWorkspace,target:JSONObject?,busy:Boolean,vm:CricketViewModel,dismiss:()->Unit){
    var name by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("")};var season by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("")}
    var type by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("ROUND_ROBIN")};var format by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("T20")}
    var overs by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("20")};var size by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("11")}
    var groups by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("1")};var win by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("2")};var tie by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("1")}
    var squad by androidx.compose.runtime.saveable.rememberSaveable(t.selectedTeam){mutableStateOf("")};var seed by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("1")};var group by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("1")}
    var venue by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("")};var start by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("")};var end by androidx.compose.runtime.saveable.rememberSaveable(action){mutableStateOf("")}
    val from=runCatching{matchInstant(start)}.getOrNull();val to=runCatching{matchInstant(end)}.getOrNull()
    val valid=when(action){
        "Create"->name.isNotBlank() && name.length<=120 && season.length<=80 && overs.toIntOrNull()?.let{it in 1..50}==true &&
            size.toIntOrNull()?.let{it in (if(format in setOf("T20","ODI"))5 else 2)..11}==true &&
            win.toIntOrNull()?.let{it in 1..10}==true && tie.toIntOrNull()?.let{it in 0..(win.toIntOrNull()?:0)}==true
        "Register"->t.selectedTeam.isNotBlank() && t.squads.any{it.optString("id")==squad}
        "Schedule"->target!=null && venue.isNotEmpty() && from!=null && to!=null && to.isAfter(from)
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
                    item{Choice("Format",format,listOf("T5","T10","T20","ODI","CUSTOM").map{it to it}){format=it;formatOvers(it)?.let{n->overs=n.toString()}}}
                    if(format=="CUSTOM")item{CompactField(overs,{overs=it},"Overs")}
                    item{Choice("Team size",size,(2..11).map{it.toString() to it.toString()}){size=it}}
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
                    item{CompactField(start,{start=it},"Start (YYYY-MM-DD HH:mm)")}
                    item{CompactField(end,{end=it},"End (YYYY-MM-DD HH:mm)")}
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
            "Create"->vm.tournamentWrite("create",b.put("name",name.trim()).put("season",season.trim()).put("competitionType",type).put("format",format).put("overs",overs.toInt()).put("teamSize",size.toInt()).put("groupCount",groups.toInt()).put("winPoints",win.toInt()).put("tiePoints",tie.toInt()))
            "Register"->vm.tournamentWrite("entries",b.put("teamId",t.selectedTeam).put("squadId",squad).put("seed",seed.toInt()).put("groupNumber",group.toInt()))
            "Approve","Reject"->vm.tournamentWrite("review",b.put("approve",action=="Approve"),requireNotNull(target).getString("team_id"))
            "Schedule"->vm.tournamentWrite("schedule",b.put("venueId",venue).put("scheduledStart",requireNotNull(from).toString()).put("scheduledEnd",requireNotNull(to).toString()),requireNotNull(target).getString("id"))
            "Visibility"->vm.tournamentWrite("visibility",b.put("public",t.detail?.optString("visibility")!="PUBLIC"))
            else->vm.tournamentWrite(action.lowercase())
        };dismiss()
    }){Text("Confirm")}},dismissButton={TextButton(onClick=dismiss){Text("Cancel")}})
}
