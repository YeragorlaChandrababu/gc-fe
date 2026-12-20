package com.gullycricket.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.json.JSONArray

private val rootPages=listOf(WorkspacePage.PLAYERS,WorkspacePage.TEAMS,WorkspacePage.VENUES,WorkspacePage.MEMBERS,WorkspacePage.CLAIMS,WorkspacePage.MATCHES,WorkspacePage.TOURNAMENTS)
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
    val admin=w.org.role in setOf("OWNER","ADMIN")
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
        if(w.page in rootPages)item{Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            rootPages.forEach{p->FilterChip(selected=w.page==p,onClick={vm.workspacePage(p)},enabled=!s.busy,label={Text(p.title)})}
        }}
        item{
            val action=when(w.page){
                WorkspacePage.PLAYERS->if(admin)"New player" else null
                WorkspacePage.TEAMS->if(admin)"New team" else null
                WorkspacePage.VENUES->if(admin)"New venue" else null
                WorkspacePage.MEMBERS->if(admin)"Invite member" else null
                WorkspacePage.ROSTER->if(admin)"Add player" else null
                WorkspacePage.SQUADS->"New squad"
                WorkspacePage.SQUAD_PLAYERS->"Edit selection"
                else->null
            }
            if(action!=null)Actions{Button(onClick={dialog=action},enabled=!s.busy && w.loaded){
                Icon(androidx.compose.material.icons.Icons.Default.Add,null,Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp));Text(action)
            }}
        }
        if(w.rows.isEmpty() && w.loaded)item{EmptyNotice("No records yet.",R.drawable.gc_club)}
        items(w.rows){r->
            val name=if(w.page==WorkspacePage.CLAIMS)"Claim "+r.optString("id").take(8) else r.optString("display_name",r.optString("name",r.optString("id")))
            OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Text(name,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    if(w.page in setOf(WorkspacePage.PLAYERS,WorkspacePage.TEAMS,WorkspacePage.VENUES)){
                        val type=when(w.page){WorkspacePage.PLAYERS->"PLAYER";WorkspacePage.TEAMS->"TEAM";else->"VENUE"}
                        val id=r.getString("id")
                        Options("Options for "+name,!s.busy,buildList<Pair<String,()->Unit>>{
                            if(type!="VENUE")add("Statistics" to {vm.openInsights(type,id,name)})
                            add("Photo" to {vm.openPhoto(type,id,name)})
                            if(type=="PLAYER" && !r.optBoolean("claimed"))add("Claim profile" to {target=r;dialog="Claim player"})
                        })
                    }
                }
                when(w.page){
                    WorkspacePage.PLAYERS,WorkspacePage.TEAMS,WorkspacePage.VENUES->{
                        val type=when(w.page){WorkspacePage.PLAYERS->"PLAYER";WorkspacePage.TEAMS->"TEAM";else->"VENUE"}
                        val id=r.getString("id")
                        when(type){
                            "PLAYER"->{
                                Text(human(r.optString("playing_role"))+" · "+(if(r.optBoolean("claimed"))"Claimed" else "Unclaimed"),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                                Text("Batting · "+human(r.optString("batting_style")),style=MaterialTheme.typography.bodySmall)
                                Text("Bowling · "+human(r.optString("bowling_style")),style=MaterialTheme.typography.bodySmall)
                            }
                            "TEAM"->if(r.optString("description").isNotBlank())Text(r.optString("description"),style=MaterialTheme.typography.bodySmall)
                            else->{
                                Text("Surface · "+human(r.optString("surface")),style=MaterialTheme.typography.labelMedium)
                                if(r.optString("address").isNotBlank())androidx.compose.foundation.text.selection.SelectionContainer{Text(r.optString("address"),style=MaterialTheme.typography.bodySmall)}
                            }
                        }
                        if(type=="TEAM")Actions{
                            TextButton(onClick={vm.workspaceTeam(id,name,WorkspacePage.ROSTER)},enabled=!s.busy){Text("Roster")}
                            TextButton(onClick={vm.workspaceTeam(id,name,WorkspacePage.SQUADS)},enabled=!s.busy){Text("Squads")}
                        }
                    }
                    WorkspacePage.MEMBERS->Text(human(r.optString("role")))
                    WorkspacePage.CLAIMS->{
                        Text(human(r.optString("status")));Text("Player: "+r.optString("player_id"),style=MaterialTheme.typography.bodySmall)
                        if(admin && r.optString("status")=="PENDING")Actions{
                            TextButton(onClick={target=r;dialog="Approve claim"},enabled=!s.busy){Text("Approve")}
                            TextButton(onClick={target=r;dialog="Reject claim"},enabled=!s.busy){Text("Reject")}
                        }
                    }
                    WorkspacePage.ROSTER->{
                        val active=r.isNull("left_at")
                        Text("Jersey "+if(r.isNull("jersey_number"))"—" else r.optString("jersey_number"))
                        StatusTag(if(active)"Active" else "Former member")
                        if(active && admin)TextButton(onClick={target=r;dialog="Remove player"},enabled=!s.busy){Text("End membership")}
                    }
                    WorkspacePage.SQUADS->{Text(r.optString("season"));TextButton(onClick={vm.workspaceSquad(r.getString("id"),name)},enabled=!s.busy){Text("View players")}}
                    WorkspacePage.SQUAD_PLAYERS,WorkspacePage.MATCHES,WorkspacePage.TOURNAMENTS->Unit
                }
            }}
        }
        if(!w.loaded && s.refreshing)item{ListPlaceholder()}
        if(w.more)item{OutlinedButton(onClick={vm.refreshWorkspace(true)},enabled=!s.busy){Text("Load more")}}
    }
    dialog?.let{action->WorkspaceDialog(action,w,target,{dialog=null;target=null},vm)}
}
@Composable private fun WorkspaceDialog(action:String,w:Workspace,target:JSONObject?,dismiss:()->Unit,vm:CricketViewModel){
    var name by remember(action){mutableStateOf("")}
    var desc by remember(action){mutableStateOf("")}
    var bat by remember(action){mutableStateOf("UNSPECIFIED")}
    var bowl by remember(action){mutableStateOf("UNSPECIFIED")}
    var role by remember(action){mutableStateOf(if(action=="Invite member")"MEMBER" else "UNSPECIFIED")}
    var surface by remember(action){mutableStateOf("UNSPECIFIED")}
    var player by remember(action){mutableStateOf("")}
    var jersey by remember(action){mutableStateOf("")}
    var selected by remember(action){mutableStateOf(w.rows.map{it.optString("id")}.toSet())}
    val selectable=if(w.page==WorkspacePage.SQUAD_PLAYERS)w.choices.filter{it.isNull("left_at")}.map{it.getString("player_id") to it.optString("display_name")} else w.choices.map{it.getString("id") to it.optString("display_name")}
    val valid=when(action){
        "New player","New team","New venue","New squad"->name.isNotBlank() && name.length<=120 && desc.length<=(if(action=="New squad")80 else if(action=="New venue")500 else 1000)
        "Invite member"->runCatching{safeId(name.trim())}.isSuccess
        "Add player"->player.isNotBlank() && (jersey.isBlank() || jersey.toIntOrNull()?.let{it in 0..999}==true)
        "Approve claim","Reject claim"->desc.isNotBlank() && desc.length<=500
        "Edit selection"->selected.size<=40 && selected.all{id->selectable.any{it.first==id}}
        else->target!=null
    }
    AlertDialog(onDismissRequest=dismiss,title={Text(action)},text={
        Column(Modifier.heightIn(max=420.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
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
                "Invite member"->{CompactField(name,{name=it},"Account UUID");EnumChoice("Role",role,if(w.org.role=="OWNER")listOf("MEMBER","ADMIN") else listOf("MEMBER")){role=it}}
                "Add player"->{Choice("Player",player,selectable){player=it};CompactField(jersey,{jersey=it},"Jersey number (optional)")}
                "Edit selection"->{
                    Text("Choose up to 40 active roster players. "+selected.size+" selected.")
                    if(selected.any{id->selectable.none{it.first==id}})TextButton(onClick={selected=selected.intersect(selectable.map{it.first}.toSet())}){Text("Remove unavailable selections")}
                    LazyColumn(Modifier.heightIn(max=260.dp)){items(selectable){(id,n)->Row(verticalAlignment=Alignment.CenterVertically){
                        Checkbox(id in selected,{checked->selected=if(checked)selected+id else selected-id});Text(n)
                    }}}
                }
                "Approve claim","Reject claim"->CompactField(desc,{desc=it},"Review reason")
                "Claim player"->Text("Submit a profile claim for administrator review?")
                "Remove player"->Text("End this player's membership? History is retained.")
            }
            if(w.choices.size>=500)Text("Selection limited to first 500 records.")
        }
    },confirmButton={Button(enabled=valid,onClick={
        val body=JSONObject()
        when(action){
            "New player"->vm.workspaceWrite("create",body.put("displayName",name.trim()).put("battingStyle",bat).put("bowlingStyle",bowl).put("playingRole",role))
            "New team"->vm.workspaceWrite("create",body.put("name",name.trim()).put("description",desc))
            "New venue"->vm.workspaceWrite("create",body.put("name",name.trim()).put("address",desc).put("surface",surface))
            "New squad"->vm.workspaceWrite("create",body.put("name",name.trim()).put("season",desc))
            "Invite member"->vm.workspaceWrite("invite",body.put("userId",safeId(name.trim())).put("role",role))
            "Add player"->vm.workspaceWrite("create",body.put("playerId",player).put("jerseyNumber",jersey.toIntOrNull()?:JSONObject.NULL))
            "Edit selection"->vm.workspaceWrite("selection",body.put("playerIds",JSONArray(selected.toList())))
            "Approve claim","Reject claim"->vm.workspaceWrite("review",body.put("approve",action=="Approve claim").put("note",desc),requireNotNull(target).getString("id"))
            "Claim player"->vm.workspaceWrite("claim",body,requireNotNull(target).getString("id"))
            "Remove player"->vm.workspaceWrite("remove",body,requireNotNull(target).getString("id"))
        };dismiss()
    }){Text("Confirm")}},dismissButton={TextButton(onClick=dismiss){Text("Cancel")}})
}
