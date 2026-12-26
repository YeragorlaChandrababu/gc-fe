package com.gullycricket.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.json.JSONArray

internal val rootPages=listOf(WorkspacePage.PLAYERS,WorkspacePage.TEAMS,WorkspacePage.VENUES,WorkspacePage.MEMBERS,WorkspacePage.CLAIMS,WorkspacePage.MATCHES,WorkspacePage.TOURNAMENTS)
internal fun human(value:String)=value.replace('_',' ').lowercase().replaceFirstChar{it.uppercase()}
@Composable internal fun Choice(title:String,value:String,choices:List<Pair<String,String>>,onSelect:(String)->Unit){
    var open by remember{mutableStateOf(false)}
    Box {
        OutlinedButton(onClick={open=true},modifier=Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.medium,
            contentPadding=PaddingValues(horizontal=14.dp,vertical=8.dp)){
            Column(Modifier.weight(1f)){
                Text(title,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Text(choices.firstOrNull{it.first==value}?.second ?: "Select",style=MaterialTheme.typography.bodyLarge)
            }
            Icon(androidx.compose.material.icons.Icons.Default.ArrowDropDown,null)
        }
            DropdownMenu(open,{open=false},modifier=Modifier.heightIn(max=320.dp)){
                choices.forEach{(id,name)->DropdownMenuItem(text={Text(name)},onClick={onSelect(id);open=false})}
            }
    }
}
@Composable private fun EnumChoice(title:String,value:String,choices:List<String>,onSelect:(String)->Unit)=
    Choice(title,value,choices.map{it to human(it)},onSelect)
@Composable internal fun CompactField(value:String,onChange:(String)->Unit,title:String){
    OutlinedTextField(value,onChange,label={Text(title)},singleLine=true,modifier=Modifier.fillMaxWidth())
}
@Composable internal fun WorkspaceScreen(vm:CricketViewModel,s:CricketState,scheduling:MutableState<Boolean>) {
    val w=s.workspace?:return
    if(w.page==WorkspacePage.MATCHES){MatchManagementScreen(vm,s,scheduling);return}
    if(w.page==WorkspacePage.TOURNAMENTS){TournamentWorkspaceScreen(vm,s);return}
    var report by remember(w.org.id,w.page){mutableStateOf<Pair<String,String>?>(null)}
    var successor by remember(w.org.id,w.page){mutableStateOf<Pair<String,String>?>(null)}
    successor?.let{(member,label)->
        AlertDialog(onDismissRequest={successor=null},title={Text("Transfer ownership?")},
            text={Text("Make "+label+" the owner of "+w.org.name+"? You will become an admin. Only the new owner can transfer ownership back.")},
            confirmButton={TextButton(enabled=!s.busy,onClick={successor=null;vm.transferClub(w.org.id,member)}){Text("Transfer ownership",color=MaterialTheme.colorScheme.error)}},
            dismissButton={TextButton(onClick={successor=null}){Text("Cancel")}})
    }
    var block by remember(w.org.id,w.page){mutableStateOf<String?>(null)}
    block?.let{sender->BlockInvitationsDialog({block=null},{block=null;vm.invitationBlock(sender,true)})}
    report?.let{(kind,id)->
        AlertDialog(onDismissRequest={report=null},title={Text("Report "+kind.lowercase())},
            text={Column(Modifier.verticalScroll(rememberScrollState())){
                Text("Choose a reason to send this record to the server operator for review.")
                listOf("PHOTO" to "Inappropriate photo","ABUSE" to "Abuse or harassment","PRIVACY" to "Personal information","SPAM" to "Spam","OTHER" to "Other concern").forEach{(reason,label)->
                    TextButton(onClick={report=null;vm.reportClubRecord(w.org.id,kind,id,reason)},enabled=!s.busy){Text(label)}
                }
            }},confirmButton={TextButton(onClick={report=null}){Text("Cancel")}})
    }
    val admin=w.org.role in setOf("OWNER","ADMIN")
    var filter by rememberSaveable(w.org.id,w.page){mutableStateOf("")}
    val field=when(w.page){
        WorkspacePage.STAFF,WorkspacePage.MEMBERS->"role"
        WorkspacePage.CLAIMS->"status"
        WorkspacePage.PLAYERS->"playing_role"
        WorkspacePage.VENUES->"surface"
        else->null
    }
    var former by rememberSaveable(w.org.id,w.teamId,w.page){mutableStateOf(false)}
    val roster=w.page==WorkspacePage.ROSTER
    val squadChange=s.drafts.firstOrNull{it.kind=="selection" && it.target==w.squadId && w.page==WorkspacePage.SQUAD_PLAYERS}
    val visibleRows=if(squadChange!=null && squadChange.problem.isEmpty())squadChange.preview else if(roster)w.rows.filter{it.isNull("left_at")!=former} else w.rows
    var expanded by rememberSaveable(w.org.id,w.page){mutableStateOf("")}
    var search by rememberSaveable(w.org.id,w.page){mutableStateOf("")}
    var dialog by remember(w.org.id,w.page,w.teamId,w.squadId){mutableStateOf<String?>(null)}
    var target by remember{mutableStateOf<JSONObject?>(null)}
    BackHandler(enabled=!s.busy){vm.workspaceBack()}
    RefreshList(s.refreshing,{vm.refreshWorkspace()},Modifier.fillMaxSize(),contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{
            Heading(w.teamName?:w.org.name,(w.squadName?.let{it+" · "}?:"")+human(w.org.role),
                enabled=!s.busy){
                if(w.page in rootPages)Options("Organization options",!s.busy,buildList<Pair<String,()->Unit>>{
                    add("Search" to {vm.openInsights("SEARCH",title="Search")})
                    add("Leaderboards" to {vm.openInsights("LEADERS",title="Leaderboards")})
                    if(admin)add("Audit log" to {vm.openInsights("AUDIT",title="Organization activity")})
                })
            }
        }
        if(w.page in rootPages)item{ClubTabs(vm,w,s.busy)}
        if(BuildConfig.DEBUG && w.page in setOf(WorkspacePage.VENUES,WorkspacePage.PLAYERS,WorkspacePage.TEAMS) && vm.serverSupport().startsWith("Legacy"))item{
            Text(vm.serverSupport(),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.tertiary)
        }
        if(squadChange!=null)item{Text(if(squadChange.problem.isEmpty())"Saved selection · Waiting to sync" else "Selection needs review · Showing confirmed players",color=MaterialTheme.colorScheme.tertiary)}
        if(roster)item{
            val active=w.rows.count{it.isNull("left_at")}
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                FilterChip(selected=!former,onClick={former=false},label={Text("Active · $active")})
                FilterChip(selected=former,onClick={former=true},label={Text("Former · ${w.rows.size-active}")})
            }
        }
        if(w.page==WorkspacePage.CLAIMS)item{
            Text(if(admin)"Verify the account before approving. Another owner or admin must review your own claim."
                else "To link a profile, open Players and choose Claim profile. An owner or admin will review it.",
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val action=when(w.page){
                WorkspacePage.PLAYERS->if(admin)"New player" else null
                WorkspacePage.TEAMS->if(admin)"New team" else null
                WorkspacePage.VENUES->if(admin)"New venue" else null
                WorkspacePage.MEMBERS->if(admin)"Invite member" else null
                WorkspacePage.STAFF->if(admin)"Assign team role" else null
                WorkspacePage.ROSTER->if(admin && !former)"Add player" else null
                WorkspacePage.SQUADS->"New squad"
                WorkspacePage.SQUAD_PLAYERS->"Edit selection"
                else->null
            }
        item{Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            if(field!=null && w.rows.map{it.optString(field)}.distinct().size>1 || filter.isNotBlank()){
                Box(Modifier.weight(1f)){DirectoryFilter(w.rows,field.orEmpty(),filter){filter=it}}
            }else if(roster)Text(if(former)"Membership history" else "Current players",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
            else Text(if(w.page==WorkspacePage.VENUES && visibleRows.size==1)"1 venue" else visibleRows.size.toString()+(if(w.more)"+" else "")+" "+w.page.title.lowercase(),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
            if(action!=null)FilledTonalButton(onClick={target=null;dialog=action},enabled=!s.busy && w.loaded && squadChange==null){
                Icon(androidx.compose.material.icons.Icons.Default.Add,null,Modifier.size(18.dp));Text(action)
            }
        }}
        if(roster && visibleRows.isEmpty() && w.loaded)item{Text(if(w.more)"Load more to check for additional members." else if(former)"No former members." else "No active players yet.")}
        if(!roster && visibleRows.isEmpty() && w.loaded)item{EmptyNotice("No "+w.page.title.lowercase()+" yet.",R.drawable.gc_club)}
        if(w.rows.size>5 || search.isNotEmpty())item{LocalSearch(search,"Search loaded "+w.page.title.lowercase()){search=it}}
        val fields = listOf("display_name","name","address","player_name","claimant_name",
            "claimant_username","username","jersey_number","playing_role","bowling_style","surface")
        val filtered = visibleRows.filter { row ->
            (filter.isEmpty() || row.optString(field.orEmpty()) == filter) &&
                (search.isBlank() || matchesQuery(search, *fields.map {
                    if (row.isNull(it)) "" else row.optString(it).replace('_',' ')
                }.toTypedArray()))
        }
        if(filtered.isEmpty() && visibleRows.isNotEmpty())item{ClearSearch{filter="";search=""}}
        items(filtered){r->
            val type=when(w.page){WorkspacePage.PLAYERS->"PLAYER";WorkspacePage.TEAMS->"TEAM";WorkspacePage.VENUES->"VENUE";else->""}
            val id=r.optString("id")
            val directoryDraft=if(type.isEmpty())null else s.drafts.firstOrNull{it.kind==w.page.path && (it.target==id || it.id==id)}
            val pending=directoryDraft!=null && directoryDraft.problem.isEmpty()
            val rosterDraft=if(roster)s.drafts.firstOrNull{it.target==id && it.team==w.teamId && it.kind in rosterChanges} else null
            val claimDraft=s.drafts.firstOrNull{it.target==id && ((it.kind=="claim" && type=="PLAYER") || (it.kind=="withdraw" && w.page==WorkspacePage.CLAIMS))}
            val name=if(w.page==WorkspacePage.STAFF)w.choices.firstOrNull{it.optString("user_id")==r.optString("user_id")}?.optString("display_name")?:"Member"
                else if(w.page==WorkspacePage.CLAIMS)r.optString("player_name","Player "+r.optString("player_id").take(8))
                else r.optString("display_name",r.optString("name","Member"))
            Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceContainerLow)){
                Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
                    if(type.isNotEmpty())DirectoryPhoto(vm,s.account?.id.orEmpty(),w.org.id,type,r,name)
                    if(w.page in setOf(WorkspacePage.ROSTER,WorkspacePage.SQUAD_PLAYERS))DirectoryPhoto(vm,s.account?.id.orEmpty(),w.org.id,"PLAYER",r,name)
                    Column(Modifier.weight(1f).clickable(enabled=type.isNotEmpty()){expanded=if(expanded==id)"" else id},verticalArrangement=Arrangement.spacedBy(2.dp)){
                        val profileId=if(roster)r.optString("player_id") else id
                        Text(name,Modifier.clickable(enabled=(type=="PLAYER" || roster || w.page==WorkspacePage.SQUAD_PLAYERS) && !pending && profileId.isNotBlank()){
                            vm.openInsights("PLAYER",profileId,name)
                        },style=MaterialTheme.typography.titleMedium)
                        if(claimDraft!=null)Text(if(claimDraft.problem.isNotBlank())"Check saved changes" else if(claimDraft.kind=="claim")"Claim waiting to sync" else "Withdrawal waiting to sync",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.tertiary)
                        if(directoryDraft!=null && directoryDraft.problem.isNotEmpty())Text("Edit needs review · Open Club changes",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.labelSmall)
                        else if(pending)Text("Saved on device · Pending sync",color=MaterialTheme.colorScheme.tertiary,style=MaterialTheme.typography.labelSmall)
                        val info=when(w.page){
                            WorkspacePage.PLAYERS->listOf(human(r.optString("playing_role")),if(r.optBoolean("mine"))"Your profile" else if(r.optBoolean("claimed"))"Claimed" else if(!r.isNull("pending_claim"))"Claim pending" else "Unclaimed").joinToString(" · ")
                            WorkspacePage.TEAMS->if(r.has("roster_count"))r.optInt("roster_count").toString()+" active players"+(if(r.has("squads"))" · "+r.optInt("squads")+" squads" else "") else "Team"
                            WorkspacePage.VENUES->human(r.optString("surface"))+" pitch"+(if(!r.isNull("match_count"))" · "+r.optInt("match_count")+(if(r.optInt("match_count")==1)" match" else " matches") else "")
                            WorkspacePage.MEMBERS->listOfNotNull(r.optString("username").takeIf{it.isNotBlank()}?.let{"@"+it},"Joined "+activityTime(r.optString("joined_at"))).joinToString(" · ")
                            WorkspacePage.CLAIMS->"Requested by "+r.optString("claimant_name","Member")+(if(r.isNull("claimant_username"))"" else " @"+r.optString("claimant_username"))+" · "+activityTime(r.optString("requested_at"))
                            WorkspacePage.STAFF->human(r.optString("role"))
                            WorkspacePage.ROSTER->listOfNotNull(if(r.isNull("jersey_number"))null else "#"+r.optString("jersey_number"),human(r.optString("playing_role"))).filter{it.isNotBlank()}.joinToString(" · ")
                            WorkspacePage.SQUADS->listOfNotNull(r.optString("season").takeIf{it.isNotBlank()},if(r.has("player_count"))r.optInt("player_count").toString()+" players" else null).joinToString(" · ")
                            WorkspacePage.SQUAD_PLAYERS->human(r.optString("playing_role","Selected"))
                            else->"Selected"
                        }
                        Text(info,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                        if(rosterDraft!=null)Text(when{
                            rosterDraft.problem.isNotEmpty()->"Check saved changes"
                            rosterDraft.kind=="endRoster"->"Departure waiting to sync"
                            else->rosterDraft.title.substringBefore(" · ")+" · Waiting to sync"
                        },style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.tertiary)
                        val detail=if(roster){
                            if(former)"Left "+activityTime(r.optString("left_at")) else "Joined "+activityTime(r.optString("joined_at"))
                        }else if(w.page==WorkspacePage.CLAIMS && r.optString("status")=="PENDING" && r.optString("claimant_id")==s.account?.id)
                            "Waiting for another owner or admin to review"
                        else when(type){
                            "PLAYER"->listOf("batting_style","bowling_style").map{r.optString(it)}.filter{it.isNotBlank() && it!="UNSPECIFIED"}.joinToString(" · "){human(it)}
                            "TEAM"->r.optString("description")
                            "VENUE"->r.optString("address")
                            else->if(!r.isNull("reviewed_at"))"Reviewed "+activityTime(r.optString("reviewed_at")) else ""
                        }
                        if(detail.isNotBlank())androidx.compose.foundation.text.selection.SelectionContainer{
                            Text(detail,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if(admin && type.isNotEmpty() && !pending)IconButton(enabled=!s.busy && directoryDraft==null,onClick={target=r;dialog="Edit "+type.lowercase()}){Icon(Icons.Default.Edit,"Edit "+name)}
                    if(type.isNotEmpty() && !pending)Options("Options for "+name,!s.busy,buildList<Pair<String,()->Unit>>{
                        add("Details" to {expanded=if(expanded==id)"" else id})

                        if(type!="VENUE")add("Statistics" to {vm.openInsights(type,id,name)})
                        add("Photo" to {vm.openPhoto(type,id,name)})
                        add("Report "+type.lowercase()+" or photo" to {report=type to id})
                        if(type=="PLAYER" && claimDraft==null && !r.optBoolean("claimed") && !r.optBoolean("account_linked") && r.isNull("pending_claim"))add("Claim profile" to {target=r;dialog="Claim player"})
                    })
                    if(w.page==WorkspacePage.MEMBERS){
                        StatusTag(r.optString("role"))
                        val member=r.getString("user_id")
                        if(member!=s.account?.id)Options("Member options",!s.busy,buildList<Pair<String,()->Unit>>{
                            if(w.org.role=="OWNER" && r.optString("role")!="OWNER"){
                                add("Change role" to {target=r;dialog="Change role"})
                                add("Transfer ownership" to {successor=member to (name+" (@"+r.optString("username")+")")})
                            }
                            add("Report member" to {report="MEMBER" to member})
                            add("Block invitations" to {block=member})
                        })
                    }
                    if(w.page==WorkspacePage.CLAIMS)StatusTag(r.optString("status"))
                    if(w.page==WorkspacePage.STAFF && admin)TextButton(onClick={target=r;dialog="Revoke team role"},enabled=!s.busy){Text("Revoke")}
                    if(w.page==WorkspacePage.ROSTER && r.isNull("left_at") && admin)
                        Options("Roster options",!s.busy && rosterDraft==null,listOf("Change jersey" to {target=r;dialog="Change jersey"},"End membership" to {target=r;dialog="Remove player"}))
                    if(w.page==WorkspacePage.SQUADS)IconButton(enabled=!s.busy,onClick={target=r;dialog="Edit squad"}){Icon(Icons.Default.Edit,"Edit squad "+name)}
                    if(w.page==WorkspacePage.SQUADS)TextButton(onClick={vm.workspaceSquad(id,name)},enabled=!s.busy){Text("Players")}
                }
                if(type.isNotEmpty() && expanded==id)Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                    HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.55f))
                    fun fieldValue(key:String)=when{
                        !r.has(key)->"Unavailable"
                        r.isNull(key) || r.optString(key).isBlank()->if(key=="active_teams")"No active teams" else "—"
                        else->r.optString(key)
                    }
                    val details=when(type){
                        "PLAYER"->listOf("Playing role" to human(fieldValue("playing_role")),"Batting" to human(fieldValue("batting_style")),"Bowling" to human(fieldValue("bowling_style")),"Active teams" to fieldValue("active_teams"))
                        "TEAM"->listOf("Active roster" to fieldValue("roster_count"),"Squads" to fieldValue("squads"),"Organization" to w.org.name)
                        else->buildList{
                            add("Club" to w.org.name)
                            if(!r.isNull("completed_count"))add("Completed" to fieldValue("completed_count"))
                            if(!r.isNull("last_match"))add("Last match" to activityTime(r.optString("last_match")))
                            if(r.has("next_match"))add("Next match" to if(r.isNull("next_match"))"None scheduled" else activityTime(r.optString("next_match")))
                        }
                    }
                    val created=if(r.isNull("created_at"))emptyList() else listOf("Created" to activityTime(r.optString("created_at")))
                    for((label,value) in (details+created).filter{it.second!="Unavailable"}){
                        Row(Modifier.fillMaxWidth()){Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall);Text(value,Modifier.weight(1.3f),style=MaterialTheme.typography.labelLarge,textAlign=androidx.compose.ui.text.style.TextAlign.End)}
                    }
                }
                if(type=="TEAM")Actions{
                    TextButton(onClick={vm.workspaceTeam(id,name,WorkspacePage.STAFF)},enabled=!s.busy){Text("Roles")}
                    TextButton(onClick={vm.workspaceTeam(id,name,WorkspacePage.ROSTER)},enabled=!s.busy){Text("Roster")}
                    TextButton(onClick={vm.workspaceTeam(id,name,WorkspacePage.SQUADS)},enabled=!s.busy){Text("Squads")}
                }
                if(w.page==WorkspacePage.CLAIMS && r.optString("status")=="PENDING" && r.optString("claimant_id")==s.account?.id)Actions{
                    TextButton(onClick={target=r;dialog="Withdraw claim"},enabled=!s.busy && claimDraft==null){Text("Withdraw claim")}
                }
                if(w.page==WorkspacePage.CLAIMS && admin && r.optString("status")=="PENDING" && r.optString("claimant_id")!=s.account?.id)Actions{
                    TextButton(onClick={target=r;dialog="Reject claim"},enabled=!s.busy){Text("Reject")}
                    FilledTonalButton(onClick={target=r;dialog="Approve claim"},enabled=!s.busy){Text("Approve")}
                }
            }
        }
        if(!w.loaded && s.refreshing)item{ListPlaceholder()}
        if(w.more)item{OutlinedButton(onClick={vm.refreshWorkspace(true)},enabled=!s.busy){Text("Load more")}}
    }
    dialog?.let{action->WorkspaceDialog(action,w,target,{dialog=null;target=null},vm)}
}
@Composable private fun WorkspaceDialog(title:String,w:Workspace,target:JSONObject?,dismiss:()->Unit,vm:CricketViewModel){
    val editing=title in listOf("Edit player","Edit team","Edit venue","Edit squad")
    val action=if(editing)title.replaceFirst("Edit","New") else title
    val source=target.takeIf{editing || title=="Change role"}
    var name by remember(action){mutableStateOf(source?.let{it.optString("display_name",it.optString("name"))}.orEmpty())}
    var desc by remember(action){mutableStateOf(source?.optString(when(action){"New venue"->"address";"New squad"->"season";else->"description"}).orEmpty())}
    var bat by remember(action){mutableStateOf(source?.optString("batting_style")?:"UNSPECIFIED")}
    var bowl by remember(action){mutableStateOf(source?.optString("bowling_style")?:"UNSPECIFIED")}
    var role by remember(action){mutableStateOf(if(action=="Assign team role")"MANAGER" else if(action=="Invite member")"MEMBER" else source?.optString(if(action=="Change role")"role" else "playing_role")?:"UNSPECIFIED")}
    var surface by remember(action){mutableStateOf(source?.optString("surface")?:"UNSPECIFIED")}
    var player by remember(action){mutableStateOf("")}
    var jersey by remember(action){mutableStateOf(if(target!=null && !target.isNull("jersey_number"))target.optString("jersey_number") else "")}
    var query by remember(action){mutableStateOf("")}
    var selected by remember(action){mutableStateOf(w.rows.map{it.optString("id")}.toSet())}
    val selectable=if(w.page==WorkspacePage.STAFF)w.choices.map{it.getString("user_id") to it.optString("display_name")} else if(w.page==WorkspacePage.SQUAD_PLAYERS)w.choices.filter{it.isNull("left_at")}.map{it.getString("player_id") to it.optString("display_name")} else w.choices.filterNot{candidate->w.rows.any{it.isNull("left_at") && it.optString("player_id")==candidate.optString("id")}}.map{it.getString("id") to it.optString("display_name")}
    val valid=when(action){
        "New player","New team","New venue","New squad"->name.isNotBlank() && name.length<=120 && desc.length<=(if(action=="New squad")80 else if(action=="New venue")500 else 1000)
        "Invite member"->runCatching{safeId(name.trim())}.isSuccess
        "Assign team role"->player.isNotBlank()
        "Add player","Change jersey"->(player.isNotBlank() || action=="Change jersey") && (jersey.isBlank() || jersey.toIntOrNull()?.let{it in 0..999}==true)
        "Approve claim","Reject claim"->desc.isNotBlank() && desc.length<=500
        "Edit selection"->selected.size<=40 && selected.all{id->selectable.any{it.first==id}}
        else->target!=null
    }
    AlertDialog(onDismissRequest=dismiss,title={Text(title)},text={
        Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
            when(action){
                "New player"->{
                    CompactField(name,{name=it},"Player name")
                    EnumChoice("Playing role",role,listOf("BATTER","BOWLER","ALL_ROUNDER","WICKETKEEPER","UNSPECIFIED")){role=it}
                    EnumChoice("Batting",bat,listOf("RIGHT_HAND","LEFT_HAND","UNSPECIFIED")){bat=it}
                    EnumChoice("Bowling",bowl,listOf("RIGHT_FAST","LEFT_FAST","RIGHT_MEDIUM","LEFT_MEDIUM","OFF_SPIN","LEG_SPIN","LEFT_ORTHODOX","LEFT_WRIST_SPIN","NONE","UNSPECIFIED")){bowl=it}
                }
                "New team","New venue","New squad"->{
                    CompactField(name,{name=it},"Name")
                    CompactField(desc,{desc=it},when(action){"New venue"->"Address";"New squad"->"Season";else->"Description"})
                    if(action=="New venue")EnumChoice("Surface",surface,listOf("TURF","MATTING","CONCRETE","ARTIFICIAL","OTHER","UNSPECIFIED")){surface=it}
                }
                "Assign team role"->{
                    Choice("Member",player,selectable){player=it}
                    EnumChoice("Team role",role,listOf("MANAGER","COACH","CAPTAIN","VICE_CAPTAIN")){role=it}
                    if(role.endsWith("CAPTAIN"))Text("Captains must have a linked player on the active roster.")
                }
                "Revoke team role"->Text("Remove the "+human(target?.optString("role").orEmpty())+" role from "+(selectable.firstOrNull{it.first==target?.optString("user_id")}?.second?:"this member")+"?")
                "Change role"->{Text(name);EnumChoice("Role",role,listOf("MEMBER","ADMIN")){role=it}}
                "Invite member"->{CompactField(name,{name=it},"Account UUID");EnumChoice("Role",role,if(w.org.role=="OWNER")listOf("MEMBER","ADMIN") else listOf("MEMBER")){role=it}
                    Text(if(role=="MEMBER")"Can view club data and claim a player. Scoring and team management require separate assignments." else "Can manage club records, invite members and review other players’ claims.",style=MaterialTheme.typography.bodySmall)
                }
                "Change jersey"->{Text(target?.optString("display_name").orEmpty());CompactField(jersey,{jersey=it},"Jersey number (0–999 or blank)")}
                "Withdraw claim"->Text("Withdraw your request for "+target?.optString("player_name","this player")+"?")
                "Add player"->{Choice("Player",player,selectable){player=it};CompactField(jersey,{jersey=it},"Jersey number (optional)")}
                "Edit selection"->{
                    Text("Choose up to 40 active roster players. "+selected.size+" selected.")
                    if(selected.any{id->selectable.none{it.first==id}})TextButton(onClick={selected=selected.intersect(selectable.map{it.first}.toSet())}){Text("Remove unavailable selections")}
                    CompactField(query,{query=it},"Find roster player")
                    LazyColumn(Modifier.heightIn(max=260.dp)){items(selectable.filter{it.second.contains(query.trim(),true)}){(id,n)->Row(verticalAlignment=Alignment.CenterVertically){
                        Checkbox(id in selected,{checked->selected=if(checked)selected+id else selected-id},enabled=id in selected || selected.size<40);Text(n)
                    }}}
                }
                "Approve claim","Reject claim"->{
                    Text(target?.optString("player_name").orEmpty(),style=MaterialTheme.typography.titleMedium)
                    Text("Requested by "+target?.optString("claimant_name").orEmpty()+
                        (if(target==null || target.isNull("claimant_username"))"" else " @"+target.optString("claimant_username")))
                    if(action=="Approve claim")Text("This links the player to this account and rejects other pending claims on the same player.",style=MaterialTheme.typography.bodySmall)
                    CompactField(desc,{desc=it},"Review reason (required)")
                }
                "Claim player"->Text("Claim "+target?.optString("display_name").orEmpty()+" as your profile? A different owner or admin must approve. Each account can link to one player across all clubs.")
                "Remove player"->Text("End membership for "+target?.optString("display_name").orEmpty()+"? History is retained. Offline changes apply when synced.")
            }
            if(w.choices.size>=500)Text("Selection limited to first 500 records.")
        }
    },confirmButton={Button(enabled=valid,onClick={
        val body=JSONObject()
        fun saveRecord(data:JSONObject)=vm.workspaceWrite(if(editing)"edit" else "create",data,source?.optString("id"),original=source)
        when(action){
            "New player"->saveRecord(body.put("displayName",name.trim()).put("battingStyle",bat).put("bowlingStyle",bowl).put("playingRole",role))
            "New team"->saveRecord(body.put("name",name.trim()).put("description",desc))
            "New venue"->saveRecord(body.put("name",name.trim()).put("address",desc).put("surface",surface))
            "New squad"->saveRecord(body.put("name",name.trim()).put("season",desc))
            "Assign team role"->vm.workspaceWrite("create",body.put("userId",player).put("role",role))
            "Revoke team role"->vm.workspaceWrite("revokeStaff",body.put("role",requireNotNull(target).getString("role")),requireNotNull(target).getString("user_id"))
            "Change role"->vm.workspaceWrite("role",body.put("role",role),requireNotNull(target).getString("user_id"))
            "Invite member"->vm.workspaceWrite("invite",body.put("userId",safeId(name.trim())).put("role",role))
            "Add player"->vm.workspaceWrite("create",body.put("playerId",player).put("jerseyNumber",jersey.toIntOrNull()?:JSONObject.NULL))
            "Edit selection"->vm.workspaceWrite("selection",body.put("playerIds",JSONArray(selected.toList())))
            "Approve claim","Reject claim"->vm.workspaceWrite("review",body.put("approve",action=="Approve claim").put("note",desc),requireNotNull(target).getString("id"))
            "Claim player"->vm.workspaceWrite("claim",body,requireNotNull(target).getString("id"))
            "Withdraw claim"->vm.workspaceWrite("withdraw",body,requireNotNull(target).getString("id"))
            "Change jersey"->vm.workspaceWrite("jersey",body.put("jerseyNumber",jersey.toIntOrNull()?:JSONObject.NULL).put("playerId",requireNotNull(target).getString("player_id")),requireNotNull(target).getString("id"))
            "Remove player"->vm.workspaceWrite("remove",body,requireNotNull(target).getString("id"))
        };dismiss()
    }){Text("Confirm")}},dismissButton={TextButton(onClick=dismiss){Text("Cancel")}})
}

@Composable internal fun ClubTabs(vm:CricketViewModel,w:Workspace,busy:Boolean){
    val scroll=rememberScrollState()
    LaunchedEffect(w.page,scroll.maxValue){
        if(scroll.maxValue!=Int.MAX_VALUE)scroll.scrollTo(scroll.maxValue*rootPages.indexOf(w.page).coerceAtLeast(0)/rootPages.lastIndex)
    }
    Row(Modifier.horizontalScroll(scroll),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        rootPages.forEach{p->FilterChip(selected=w.page==p,onClick={vm.workspacePage(p)},enabled=!busy,label={Text(p.title)})}
    }
}
