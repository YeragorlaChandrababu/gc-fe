package com.gullycricket.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId
import java.time.Duration

private fun options(rows:List<JSONObject>,key:String="id",name:String="name")=rows.map{it.getString(key) to it.optString(name)}
private fun teamName(m:MatchWorkspace,id:String)=m.teams.firstOrNull{it.optString("id")==id}?.optString("name")?:id.take(8)
@Composable internal fun MatchManagementScreen(vm:CricketViewModel,s:CricketState,scheduling:MutableState<Boolean>){
    val w=s.workspace?:return
    val m=s.matchWorkspace
    val matchListState=androidx.compose.foundation.lazy.rememberLazyListState()
    val admin=w.org.role in setOf("OWNER","ADMIN")
    val d=m.detail
    var create by scheduling
    var filter by remember(w.org.id){mutableStateOf("")}
    BackHandler(enabled=!s.busy){if(create)create=false else vm.matchBack()}
    if(create){
        ScheduleMatchForm(vm,s){create=false};return
    }

    if(m.scoringOpen && d!=null){ScoringScreen(vm,s);return}
    if(m.lineupTeam!=null && d!=null){
        LineupForm(vm,s);return
    }
    if(d!=null){MatchDetailScreen(vm,s,admin){
        vm.matchTeams(true,d.getString("home_team_id"))
        vm.matchTeams(false,d.getString("away_team_id"))
        create=true
    };return}
    RefreshList(s.refreshing,{vm.refreshWorkspace()},Modifier.fillMaxSize(),state=matchListState,contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{Heading(w.org.name,human(w.org.role)){
            if(admin)FilledTonalButton(onClick={create=true},enabled=!s.busy && w.loaded){Text("Schedule match")}
        }}
        item{ClubTabs(vm,w,s.busy)}
        item{DirectoryFilter(m.matches,"status",filter){filter=it}}
        val queued=s.drafts.filter{it.kind=="matches" && it.organizationId==w.org.id}
        items(queued,key={"queued-"+it.id}){draft->
            OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                Text(draft.title,style=MaterialTheme.typography.titleSmall)
                Text(draft.problem.ifBlank{"Saved on device · Waiting to sync"},
                    color=if(draft.problem.isEmpty())MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    style=MaterialTheme.typography.bodySmall)
            }}
        }
        if(m.matches.isEmpty() && queued.isEmpty())item{if(!w.loaded && s.refreshing)ListPlaceholder() else if(w.loaded)Text("No scheduled matches.")}
        items(m.matches.filter{filter.isEmpty() || it.optString("status")==filter},key={it.getString("id")}){row->
            val finished=row.optString("status") in setOf("COMPLETED","CORRECTED_FINALIZED","AWAITING_RESULT_APPROVAL")
            if((finished && (row.isNull("outcome") || row.isNull("home_score") || row.isNull("away_score"))) ||
                (row.optString("status") in setOf("IN_PROGRESS","INNINGS_BREAK","SUSPENDED") && row.isNull("home_score") && row.isNull("away_score")))
                LaunchedEffect(row.optString("id"),row.optLong("revision"),s.offline){vm.recoverClubScore(w,row)}
            Card(onClick={vm.openMatch(row.getString("id"))},enabled=!s.busy,modifier=Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceContainerLow)){
                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Text(formatLabel(row.optString("format"))+" · "+row.optInt("overs")+" overs",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                        StatusTag(row.optString("status"))
                        IconButton(enabled=!s.busy,onClick={vm.openAwards("matches",row.getString("id"))}){Mark(R.drawable.gc_trophy,"Match awards")}
                    }
                    ClubScores(vm,s,row)
                    val ground=m.venues.firstOrNull{it.optString("id")==row.optString("venue_id")}
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        Mark(R.drawable.gc_club)
                        Text(listOf(ground?.optString("name")?:row.optString("venue_name"),activityTime(row.optString("scheduled_start"))).filter{it.isNotBlank()}.joinToString(" · "),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if(m.more)item{OutlinedButton(onClick={vm.refreshWorkspace(true)},enabled=!s.busy){Text("Load more")}}
    }
}
@Composable private fun ScheduleMatchForm(vm:CricketViewModel,s:CricketState,back:()->Unit){
    val m=s.matchWorkspace
    val original=m.detail
    val fixed=original!=null && m.lineups.isNotEmpty()
    fun initialSquad(home:Boolean):String{
        val side=if(home)"home" else "away"
        val team=if(home)m.homeChoice else m.awayChoice
        return original?.takeIf{it.optString(side+"_team_id")==team && !it.isNull(side+"_squad_id")}?.optString(side+"_squad_id").orEmpty()
    }
    var homeSquad by androidx.compose.runtime.saveable.rememberSaveable(m.homeChoice){mutableStateOf(initialSquad(true))}
    var awaySquad by androidx.compose.runtime.saveable.rememberSaveable(m.awayChoice){mutableStateOf(initialSquad(false))}
    var venue by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf(original?.optString("venue_id").orEmpty())}
    var format by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf(original?.optString("format")?:"T20")}
    var kind by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf(original?.optString("kind")?:"FRIENDLY")}
    val pitch=rememberPitchOptions(original)
    val accountId=s.account?.id.orEmpty()
    var sharing by androidx.compose.runtime.saveable.rememberSaveable(accountId){mutableIntStateOf(s.account?.sharing ?: 0)}
    var overs by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf(original?.optString("overs")?:"20")}
    var size by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf(original?.optString("team_size")?:"11")}
    var start by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf(localSchedule(original?.optString("scheduled_start").orEmpty()))}
    var end by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf(localSchedule(original?.optString("scheduled_end").orEmpty()))}
    val from=runCatching{matchInstant(start)}.getOrNull()
    val to=runCatching{matchInstant(end)}.getOrNull()
    val valid=pitch.validLimits(format,overs,size) && m.homeChoice.isNotBlank() && m.awayChoice.isNotBlank() && m.homeChoice!=m.awayChoice && venue.isNotBlank() &&
        (overs.toIntOrNull()?.let{it in 1..50}==true) && (size.toIntOrNull()?.let{it in teamSizes(format)}==true) &&
        from!=null && to!=null && to.isAfter(from) && Duration.between(from,to)<=Duration.ofDays(1)
    // Leave form after successful scheduling, not on a rejected request.
    val editing=androidx.compose.runtime.saveable.rememberSaveable{original!=null}
    LaunchedEffect(m.detail?.optString("id")){if(!editing && m.detail!=null)back()}
    if(editing && original==null)return
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        if(s.offline)Text(if(m.teams.size<2 || m.venues.isEmpty())"Connect once to load two teams and a venue for offline scheduling." else "This match will sync when you reconnect.",style=MaterialTheme.typography.bodySmall)
        if(fixed)Text("Lineups saved · Teams, squads and player count are locked.",style=MaterialTheme.typography.bodySmall)
        else {
        Choice("Home team",m.homeChoice,options(m.teams)){if(!s.busy)vm.matchTeams(true,it)}
        Choice("Away team",m.awayChoice,options(m.teams).filter{it.first!=m.homeChoice}){if(!s.busy)vm.matchTeams(false,it)}
        if(m.homeChoice.isNotEmpty())Choice("Home squad (optional)",homeSquad,listOf("" to "Any active roster player")+options(m.homeSquads)){homeSquad=it}
        if(m.awayChoice.isNotEmpty())Choice("Away squad (optional)",awaySquad,listOf("" to "Any active roster player")+options(m.awaySquads)){awaySquad=it}
        }
        if(s.pendingTeams.isNotEmpty())SmallProgress()
        Choice("Venue",venue,options(m.venues)){venue=it}
        Choice("Match type",kind,listOf("FRIENDLY" to "Friendly","PRACTICE" to "Practice")){kind=it}
        Choice("Format",format,gameFormats){format=it;formatOvers(it)?.let{n->overs=n.toString()}}
        if(format=="CUSTOM" || format==SHORT_PITCH)CompactField(overs,{overs=it},"Overs") else Text("Overs: "+overs)
        if(format==SHORT_PITCH)PitchEditor(pitch)
        if(!fixed)Choice("Players per team",size,teamSizes(format).map{it.toString() to it.toString()}){size=it}
        LimitEditor(format,overs,size,pitch)
        if(teamSizes(format).first==5)Text("At least 5 players per side. For smaller teams choose Custom or Short pitch.",
            style=MaterialTheme.typography.bodySmall,color=if(size.toInt() !in teamSizes(format))MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Local time zone: "+ZoneId.systemDefault().id,style=MaterialTheme.typography.labelMedium)
        SchedulePicker("Start",start){start=it}
        SchedulePicker("End",end,start){end=it};if(end.isNotEmpty() && from!=null && to!=null && (!to.isAfter(from) || java.time.Duration.between(from,to)>java.time.Duration.ofDays(1)))Text("Choose an end within 24 hours after the start.",color=MaterialTheme.colorScheme.error)
        if(!editing)SharingControl(sharing,schedule=true){sharing=it}
        if(!editing && sharing==2)Text("Scheduling publishes player names and stats. Check player permissions first.",style=MaterialTheme.typography.bodySmall)
        if(listOf(m.teams,m.venues).any{it.size>=500})Text("Selection limited to first 500 records.")
        Button(enabled=valid && !s.busy && s.pendingTeams.isEmpty(),onClick={
            val b=JSONObject().put("homeTeamId",m.homeChoice).put("awayTeamId",m.awayChoice).put("venueId",venue)
                .put("homeSquadId",homeSquad.takeIf{it.isNotBlank()}?:JSONObject.NULL).put("awaySquadId",awaySquad.takeIf{it.isNotBlank()}?:JSONObject.NULL)
                .put("kind",kind).put("format",format).put("overs",overs.toInt()).put("teamSize",size.toInt()).withPitchOptions(format,pitch)
                .put("scheduledStart",requireNotNull(from).toString()).put("scheduledEnd",requireNotNull(to).toString())
            if(editing)vm.updateMatch(requireNotNull(original),b,back)
            else{
                if(sharing>0)b.put("publishMatch",true).put("publicPlayerNames",sharing==2)
                vm.scheduleMatch(b,back)
            }
        },modifier=Modifier.fillMaxWidth()){if(s.saving=="schedule")SmallProgress();Text(if(s.offline)"Save on device" else if(editing)"Save match" else "Schedule match")}
    }
}
@Composable private fun MatchDetailScreen(vm:CricketViewModel,s:CricketState,admin:Boolean,edit:()->Unit){
    val m=s.matchWorkspace;val d=m.detail?:return
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val account=s.account?.id
    val org=s.workspace?.org?.id
    val match=d.getString("id")
    val drafts=s.drafts.filter{it.kind=="lineup" && it.target==match}
    val reportTab=androidx.compose.runtime.saveable.rememberSaveable(match){mutableStateOf("Scorecard")}
    val reportInning=androidx.compose.runtime.saveable.rememberSaveable(match){mutableStateOf(0)}
    val reportFilter=androidx.compose.runtime.saveable.rememberSaveable(match){mutableStateOf("All")}
    val palette=MaterialTheme.colorScheme
    LaunchedEffect(lifecycle,account,org,match,d.optString("status")){if(account!=null && org!=null && !m.recovered && d.optString("status") in setOf("IN_PROGRESS","INNINGS_BREAK","TOSS_COMPLETED","AWAITING_RESULT_APPROVAL"))lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){vm.watchPrivateScore(account,org,match)}}
    val status=d.getString("status");val home=d.getString("home_team_id");val away=d.getString("away_team_id")
    val teams=listOf(home to teamName(m,home),away to teamName(m,away))
    val scorer=m.officials.any{it.optString("user_id")==s.account?.id && it.optString("role")=="SCORER"}
    val approver=admin || m.officials.any{it.optString("user_id")==s.account?.id && it.optString("role") in setOf("REFEREE","UMPIRE")}
    val isUmpire=m.officials.any{it.optString("user_id")==s.account?.id && it.optString("role")=="UMPIRE"}
    var moving by remember(match){mutableStateOf(false)}
    if(moving)MoveMatchDialog(vm,d,m.venues,s.busy){moving=false}
    var action by remember(d.getString("id")){mutableStateOf<String?>(null)}
    var official by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf("")}
    var officialRole by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf("SCORER")}
    var tossTeam by remember{mutableStateOf(home)}
    var decision by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf("BAT")}
    var reason by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf("")}
    var remove by remember{mutableStateOf<Pair<String,String>?>(null)}
    RefreshList(s.refreshing,{vm.openMatch(d.getString("id"))},Modifier.fillMaxSize(),contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{
            Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceContainerLow)){
                Column(Modifier.padding(horizontal=12.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text(formatLabel(d.optString("format"))+" · "+d.optInt("overs")+" overs · "+d.optInt("team_size")+" a side",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                        StatusTag(status)
                        IconButton(enabled=!s.busy,onClick={vm.openAwards("matches",match)}){Mark(R.drawable.gc_trophy,"Match awards")}
                    }
                    if(admin)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        val level=when{
                            d.optString("visibility")!="PUBLIC"->0
                            d.optBoolean("public_player_names")->2
                            else->1
                        }
                        Box(Modifier.weight(1f)){
                            key(match,d.optLong("revision")){
                                SharingControl(level,enabled=!s.busy && !m.recovered){next->
                                    vm.matchWrite("visibility",JSONObject().put("public",next>0)
                                        .put("publicPlayerNames",next==2).put("expectedRevision",d.getLong("revision")))
                                }
                            }
                        }
                        if(status in setOf("SCHEDULED","READY","TOSS_COMPLETED"))
                            TextButton(enabled=!s.busy,onClick={action="Cancel match"}){Text("Cancel match",color=MaterialTheme.colorScheme.error)}
                    }
                    if(admin && !m.recovered && status in setOf("SCHEDULED","READY")){
                        val draft=s.drafts.firstOrNull{it.kind in setOf("reschedule","editMatch") && it.target==match}
                        if(draft==null)Actions{
                            if(status=="SCHEDULED" && d.optString("kind")!="TOURNAMENT")
                                OutlinedButton(enabled=!s.busy && drafts.isEmpty(),onClick=edit){Text("Edit match")}
                            TextButton(enabled=!s.busy,onClick={moving=true}){Text("Edit schedule")}
                        }
                        else Text(if(draft.problem.isBlank())"Schedule waiting to sync" else draft.problem+" Open Club changes.",style=MaterialTheme.typography.bodySmall)
                    }
                    ClubScores(vm,s,d,m.scorecard)
                    PitchSummary(d)
                    val venue=m.venues.firstOrNull{it.optString("id")==d.optString("venue_id")}
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        if(venue!=null && !venue.isNull("photo_version"))DirectoryPhoto(vm,s.account?.id.orEmpty(),org.orEmpty(), "VENUE",venue,venue.optString("name"))
                        Column(Modifier.weight(1f)){
                            Text(listOfNotNull(venue?.optString("name"),human(d.optString("kind")),human(d.optString("visibility"))).filter{it.isNotBlank()}.joinToString(" · "),style=MaterialTheme.typography.labelMedium)
                            Text(activityTime(d.optString("scheduled_start"))+" – "+activityTime(d.optString("scheduled_end")),style=MaterialTheme.typography.bodySmall)
                        }
                    }

                }
            }
        }
        val readySides=teams.count{(id,_)->m.lineups.count{it.optString("team_id")==id && it.optString("selection")=="PLAYING"}==d.getInt("team_size")}
        val hasScorer=m.officials.any{it.optString("role")=="SCORER"}
        if(status=="SCHEDULED")item{
            if(drafts.isNotEmpty())Text("Resolve saved lineups before marking ready.",color=MaterialTheme.colorScheme.tertiary)
            Text("$readySides of 2 lineups ready · "+if(hasScorer)"Scorer assigned" else "Assign a scorer",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
        }
        if(scorer && status in setOf("TOSS_COMPLETED","IN_PROGRESS","INNINGS_BREAK","AWAITING_RESULT_APPROVAL"))item{Button(onClick=vm::enterScoring,enabled=!s.busy){Text("Open scoring")}}
        if(approver && m.scorecard?.optString("status")=="AWAITING_RESULT_APPROVAL")item{Button(onClick={action="Approve result"},enabled=!s.busy){Text("Approve result")}}
        if(status=="SCHEDULED" && d.optInt("team_size") !in teamSizes(d.optString("format")))item{Text("This format requires at least 5 players per side. Cancel and reschedule with Custom or Short pitch.",color=MaterialTheme.colorScheme.error)}
        else if(admin && status=="SCHEDULED")item{Button(onClick={action="Mark ready"},enabled=!s.busy && readySides==2 && hasScorer && drafts.isEmpty()){Text("Mark ready")}}
        if((admin || isUmpire) && status=="READY")item{Button(onClick={action="Record toss"},enabled=!s.busy){Text("Record toss")}}

        val innings=m.scorecard?.optJSONArray("innings")
        if(innings!=null && innings.length()>0){
            item{HorizontalDivider();Heading("Scorecard",m.liveStatus){}}
            if(m.report!=null && m.report.optLong("revision")==m.scorecard?.optLong("revision")){
                matchReportItems(vm,s,reportInning,reportTab,reportFilter,palette)
            }else{
                items(innings.length()){i->
                    val row=innings.getJSONObject(innings.length()-1-i)
                    InningsScorecard(row,teamName(m,row.optString("battingTeam")),d.optInt("overs"),m.playerLabels(),
                        onPlayer={id->vm.openInsights("PLAYER",id,playerLabel(m.playerLabels(),id))})
                }
                if(!m.recovered)item{TextButton(onClick=vm::openMatchReport,enabled=!s.busy){Text("Load overs, wickets and partnerships")}}
            }
        }
        item{HorizontalDivider();Heading("Match officials"){
            if(admin && status=="SCHEDULED")TextButton(onClick={action="Assign official"},enabled=!s.busy){Text("Assign")}
        }}
        items(m.officials){o->
            val user=o.getString("user_id");val role=o.getString("role")
            Row(verticalAlignment=Alignment.CenterVertically){
                Text((m.members.firstOrNull{it.optString("user_id")==user}?.optString("display_name")?:user.take(8))+" · "+human(role),Modifier.weight(1f))
                if(admin && status=="SCHEDULED")TextButton(onClick={remove=user to role;action="Remove official"},enabled=!s.busy){Text("Remove")}
            }
        }
        item{HorizontalDivider();Heading("Lineups",emblem=R.drawable.gc_club)}
        teams.forEach{(id,name)->
            val draft=drafts.firstOrNull{it.team==id}
            val side=draft?.takeIf{it.problem.isBlank() && status=="SCHEDULED"}?.preview?:m.lineups.filter{it.optString("team_id")==id}
            if(draft!=null)item{
                Text(if(draft.problem.isBlank())"Saved lineup · Waiting to sync" else "Lineup rejected · Showing last confirmed selection",
                    style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.tertiary)
            }
            val starters=side.count{it.optString("selection")=="PLAYING"}
            item{HorizontalDivider();Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(name,style=MaterialTheme.typography.titleMedium);Text("$starters playing · ${side.size-starters} substitutes",style=MaterialTheme.typography.labelMedium)}
                if(status=="SCHEDULED")TextButton(onClick={vm.editLineup(id)},enabled=!s.busy && draft==null){Text("Edit lineup")}}}
            if(side.isNotEmpty())item{var show by remember(id){mutableStateOf(false)}
                TextButton(onClick={show=!show}){Text(if(show)"Hide lineup" else "View lineup")}
                if(show)side.forEach{p->
                Row(Modifier.fillMaxWidth().padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
                    Text(p.optString("display_name"),Modifier.weight(1f).clickable{vm.openInsights("PLAYER",p.getString("player_id"),p.optString("display_name"))},style=MaterialTheme.typography.bodyMedium)
                    Text(when{p.optBoolean("captain")->"Captain";p.optBoolean("vice_captain")->"Vice-captain";else->human(p.optString("selection"))},style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                }
                }
            }
        }

    }
    action?.let{a->

        val valid=when(a){"Assign official"->official.isNotBlank();"Cancel match"->reason.isNotBlank() && reason.length<=500;else->true}
        AlertDialog(onDismissRequest={action=null},title={Text(a)},text={
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                when(a){
                    "Assign official"->{Choice("Member",official,options(m.members,"user_id","display_name")){official=it};Choice("Role",officialRole,listOf("SCORER","UMPIRE","REFEREE","COMMENTATOR").map{it to human(it)}){officialRole=it}}
                    "Record toss"->{Choice("Winner",tossTeam,teams){tossTeam=it};Choice("Decision",decision,listOf("BAT" to "Bat","FIELD" to "Field")){decision=it}}
                    "Cancel match"->CompactField(reason,{reason=it},"Reason")
                    "Approve result"->Text("Confirm the server scorecard is correct. Approval finalizes this match.")
                    "Mark ready"->Text("Both lineups and an active scorer are required. Lineups and officials will be locked.")
                    else->Text("Remove this official?")
                }
            }
        },confirmButton={Button(enabled=valid && !s.busy,onClick={
            when(a){
                "Assign official"->vm.matchWrite("officials",JSONObject().put("userId",official).put("role",officialRole))
                "Remove official"->remove?.let{vm.matchWrite("removeOfficial",id=it.first,role=it.second)}
                "Approve result"->vm.approveResult()
                "Mark ready"->vm.matchWrite("ready")
                "Record toss"->vm.matchWrite("toss",JSONObject().put("winnerTeamId",tossTeam).put("decision",decision))
                "Cancel match"->vm.matchWrite("cancel",JSONObject().put("reason",reason))
            };action=null
        }){Text("Confirm")}},dismissButton={TextButton(onClick={action=null}){Text("Back")}})
    }
}
@Composable private fun LineupForm(vm:CricketViewModel,s:CricketState){
    val m=s.matchWorkspace;val d=m.detail?:return;val team=m.lineupTeam?:return
    val initial=m.lineups.filter{it.optString("team_id")==team}
    var playing by remember(team,d.optLong("revision")){mutableStateOf(initial.filter{it.optString("selection")=="PLAYING"}.map{it.getString("player_id")}.toSet())}
    var subs by remember(team,d.optLong("revision")){mutableStateOf(initial.filter{it.optString("selection")=="SUBSTITUTE"}.map{it.getString("player_id")}.toSet())}
    var captain by remember(team,d.optLong("revision")){mutableStateOf(initial.firstOrNull{it.optBoolean("captain")}?.getString("player_id")?:"")}
    var vice by remember(team,d.optLong("revision")){mutableStateOf(initial.firstOrNull{it.optBoolean("vice_captain")}?.getString("player_id")?:"")}
    val players=options(m.roster,"player_id","display_name").distinctBy{it.first}
    val allowed=players.map{it.first}.toSet()
    val size=d.getInt("team_size")
    var search by remember(team){mutableStateOf("")}
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{Heading(teamName(m,team),"Playing "+playing.size+"/"+size+" · Substitutes "+subs.size)}
        if((playing+subs).any{it !in allowed})item{TextButton(onClick={playing=playing.intersect(allowed);subs=subs.intersect(allowed);if(captain !in playing)captain="";if(vice !in playing)vice=""}){Text("Remove unavailable selections")}}
        item{
            LinearProgressIndicator(progress={ (playing.size.toFloat()/size).coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth())
            if(players.size<size)Text("Only "+players.size+" eligible players. Check the active roster and squad.",color=MaterialTheme.colorScheme.error)
            if(players.size>5)CompactField(search,{search=it},"Find player")
            Actions{
                if(players.size==size)TextButton(onClick={playing=allowed;subs=emptySet()}){Text("Select all")}
                TextButton(onClick={playing=emptySet();subs=emptySet();captain="";vice=""}){Text("Clear")}
            }
        }
        items(players.filter{it.second.contains(search.trim(),true)},key={it.first}){(id,name)->
            Row(verticalAlignment=Alignment.CenterVertically){
                val row=m.roster.firstOrNull{it.optString("player_id")==id}
                Text((if(row!=null && !row.isNull("jersey_number"))"#"+row.optString("jersey_number")+"  " else "")+name+when(id){captain->" (C)";vice->" (VC)";else->""},Modifier.weight(1f));FilterChip(enabled=id in playing || playing.size<size,selected=id in playing,onClick={playing=if(id in playing)playing-id else playing+id;subs=subs-id;if(captain !in playing)captain="";if(vice !in playing)vice=""},label={Text("Play")})
                Spacer(Modifier.width(4.dp));FilterChip(enabled=id in subs || subs.size<20,selected=id in subs,onClick={subs=if(id in subs)subs-id else subs+id;playing=playing-id;if(captain !in playing)captain="";if(vice !in playing)vice=""},label={Text("Sub")})
            }
        }
        item{Choice("Captain",captain,players.filter{it.first in playing}){captain=it;if(vice==it)vice=""}}
        item{Choice("Vice-captain",vice,listOf("" to "None")+players.filter{it.first in playing && it.first!=captain}){vice=it}}
        item{Button(enabled=!s.busy && lineupValid(playing,subs,captain,vice,size) && (playing+subs).all{it in allowed},onClick={
            vm.matchWrite("lineup",JSONObject().put("playing",JSONArray(playing.toList())).put("substitutes",JSONArray(subs.toList()))
                .put("captainId",captain).put("viceCaptainId",vice.takeIf{it.isNotBlank()}?:JSONObject.NULL))
        },modifier=Modifier.fillMaxWidth()){Text("Save lineup")}}
    }
}
