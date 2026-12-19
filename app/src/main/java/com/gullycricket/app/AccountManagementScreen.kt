package com.gullycricket.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.activity.compose.BackHandler
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable internal fun AccountManagementScreen(vm:CricketViewModel,s:CricketState,showClub:()->Unit){
    val a=s.account?:return
    var name by remember(a.id,a.name){mutableStateOf(a.name)}
    var bio by remember(a.id,a.bio){mutableStateOf(a.bio)}
    var preferences by remember(a.id,s.extras.preferences){mutableStateOf(s.extras.preferences)}
    var page by remember(a.id){mutableStateOf("Profile")}
    var passwordDialog by remember{mutableStateOf(false)}
    var revoke by remember{mutableStateOf<Pair<String,Boolean>?>(null)}
    var initialLoad by remember(a.id){mutableStateOf(true)}
    LaunchedEffect(a.id,s.busy,s.restoring){if(initialLoad && !s.busy && !s.restoring){initialLoad=false;vm.refreshExtras()}}
    val match=s.detail
    if(match!=null){
        val id=match.getJSONObject("match").getString("id")
        val lifecycle=LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle,id){lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){vm.watchPublicScore(id)}}
        BackHandler(onBack=vm::closeDetail)
        ScoreDetail(match,vm::closeDetail)
        return
    }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{Text(a.name,style=MaterialTheme.typography.headlineSmall);Text(a.email);Text("@"+a.username,style=MaterialTheme.typography.bodySmall)}
        item{Choice("Account section",page,listOf("Profile","Inbox","Invitations","Devices","Following","Security activity").map{it to if(it=="Inbox")"Inbox ("+s.extras.unread+")" else it}){page=it}}
        item{Row(verticalAlignment=Alignment.CenterVertically){
            TextButton(onClick=vm::refreshExtras,enabled=!s.busy){Text("Refresh")}
            if(page!="Inbox")TextButton(onClick={page="Inbox"}){Text("${s.extras.unread} unread")}
        }}
        when(page){
            "Profile"->{
                item{OutlinedButton(onClick={vm.openPhoto("SELF")},enabled=!s.busy){Text("Manage profile photo")}}
                item{CompactField(name,{name=it},"Display name")}
                item{OutlinedTextField(bio,{bio=it},label={Text("Biography")},modifier=Modifier.fillMaxWidth(),minLines=2,maxLines=4)}
                item{Choice("Theme",s.theme,listOf("SYSTEM" to "System default","LIGHT" to "Light","DARK" to "Dark"),vm::theme)}
                item{Button(onClick={vm.saveProfile(name,bio)},enabled=!s.busy && name.isNotBlank() && name.length<=120 && bio.length<=500){Text("Save profile and theme")}}
                item{HorizontalDivider();Text("Notification preferences",style=MaterialTheme.typography.titleMedium)}
                items(listOf("Invitations","Player claim updates","Match results").withIndex().toList()){(i,text)->
                    Row(verticalAlignment=Alignment.CenterVertically){Text(text,Modifier.weight(1f));Switch(preferences[i],{value->preferences=preferences.mapIndexed{j,old->if(i==j)value else old}})}
                }
                item{OutlinedButton(onClick={vm.saveNotifications(preferences)},enabled=!s.busy){Text("Save preferences")}}
                item{Text("Account ID",style=MaterialTheme.typography.labelMedium);androidx.compose.foundation.text.selection.SelectionContainer{Text(a.id,style=MaterialTheme.typography.bodySmall)}}
                item{OutlinedButton(onClick={passwordDialog=true},enabled=!s.busy){Text("Change password")}}
            }
            "Inbox"->{
                item{
                    Row(verticalAlignment=Alignment.CenterVertically){
                        FilterChip(selected=s.extras.unreadOnly,onClick={vm.showAccountPage("Inbox",0,!s.extras.unreadOnly)},enabled=!s.busy,label={Text("Unread only (${s.extras.unread})")})
                        TextButton(onClick={vm.readNotification(null)},enabled=!s.busy && s.extras.unread>0){Text("Mark all read")}
                    }
                    if(s.extras.notifications.isEmpty() && !s.busy)Text(if(s.extras.unreadOnly)"No unread notifications." else "Your inbox is empty.")
                }
                items(s.extras.notifications,key={it.getString("id")}){n->
                    val unread=n.isNull("read_at")
                    val kind=n.optString("kind")
                    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=if(unread)MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant)){
                        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                            Text((if(unread)"Unread · " else "")+human(kind),style=MaterialTheme.typography.labelMedium)
                            when(kind){
                                "MATCH_RESULT"->MatchSummary(n)
                                "INVITATION"->if(!n.isNull("organization_name"))Text(n.optString("organization_name")+" · "+human(n.optString("invitation_status")))
                                "CLAIM_REVIEW"->if(!n.isNull("claim_status"))Text("Claim "+human(n.optString("claim_status")).lowercase())
                            }
                            Text(activityTime(n.optString("created_at")),style=MaterialTheme.typography.bodySmall)
                            Row{
                                if(kind=="INVITATION" && n.optString("invitation_status")=="PENDING")TextButton(onClick={page="Invitations"}){Text("Invitations")}
                                if(!n.isNull("public_match_id"))TextButton(onClick={vm.match(n.getString("public_match_id"))},enabled=!s.busy){Text("Scorecard")}
                                else if(!n.isNull("member_org_id"))TextButton(onClick={
                                    vm.openMemberMatch(n.getString("member_org_id"),n.getString(if(n.has("kind"))"resource_id" else "id"),showClub)
                                },enabled=!s.busy){Text("Club match")}
                                if(unread)TextButton(onClick={vm.readNotification(n.getString("id"))},enabled=!s.busy){Text("Mark read")}
                            }
                        }
                    }
                }
            }
            "Invitations"->items(s.extras.invitations){n->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                Text(n.optString("organization_name"),style=MaterialTheme.typography.titleMedium);Text(human(n.optString("role")))
                Row{TextButton(onClick={vm.decideInvitation(n.getString("id"),true)},enabled=!s.busy){Text("Accept")}
                    TextButton(onClick={vm.decideInvitation(n.getString("id"),false)},enabled=!s.busy){Text("Decline")}}
            }}}
            "Devices"->items(s.extras.sessions){n->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                val current=n.optBoolean("current")
                Text(if(current)"Current device" else n.optString("deviceLabel","Other device"),style=MaterialTheme.typography.titleMedium)
                Text("Expires "+n.optString("expiresAt"),style=MaterialTheme.typography.bodySmall)
                TextButton(onClick={revoke=n.getString("id") to current},enabled=!s.busy){Text("Revoke session")}
            }}}
            "Following"->{
                if(s.extras.followed.isEmpty() && !s.busy)item{Text("Follow a match from its public scorecard to see it here.")}
                items(s.extras.followed,key={it.getString("id")}){n->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){
                    MatchSummary(n)
                    Text(human(n.optString("status"))+" · "+activityTime(n.optString("scheduled_start")),style=MaterialTheme.typography.bodySmall)
                    Row{
                        if(!n.isNull("public_match_id"))TextButton(onClick={vm.match(n.getString("public_match_id"))},enabled=!s.busy){Text("Scorecard")}
                                else if(!n.isNull("member_org_id"))TextButton(onClick={
                                    vm.openMemberMatch(n.getString("member_org_id"),n.getString(if(n.has("kind"))"resource_id" else "id"),showClub)
                                },enabled=!s.busy){Text("Club match")}
                        TextButton(onClick={vm.followMatch(n.getString("id"),false)},enabled=!s.busy){Text("Unfollow")}
                    }
                }}}
            }
            "Security activity"->items(s.extras.security){n->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                Text(human(n.optString("action")));Text(activityTime(n.optString("occurred_at")),style=MaterialTheme.typography.bodySmall)
            }}}
        }
        val paging=when(page){
            "Inbox"->s.extras.inboxOffset to s.extras.moreInbox
            "Following"->s.extras.followingOffset to s.extras.moreFollowing
            "Security activity"->s.extras.securityOffset to s.extras.moreSecurity
            else->null
        }
        if(paging!=null && (paging.first>0 || paging.second))item{
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                TextButton(onClick={vm.showAccountPage(page,paging.first-50)},enabled=!s.busy && paging.first>0){Text("Previous")}
                Text("Page "+(paging.first/50+1))
                TextButton(onClick={vm.showAccountPage(page,paging.first+50)},enabled=!s.busy && paging.second && paging.first<100000){Text("Next")}
            }
        }
        item{Button(onClick=vm::logout,enabled=!s.busy){Text("Sign out")}}
    }
    if(passwordDialog){
        var current by remember{mutableStateOf("")};var replacement by remember{mutableStateOf("")};var confirmation by remember{mutableStateOf("")}
        AlertDialog(onDismissRequest={passwordDialog=false},title={Text("Change password")},text={
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text("Changing your password signs out all devices.")
                listOf(Triple("Current password",current,{v:String->current=v}),Triple("New password",replacement,{v:String->replacement=v}),Triple("Confirm new password",confirmation,{v:String->confirmation=v})).forEach{(label,value,change)->
                    OutlinedTextField(value,change,label={Text(label)},singleLine=true,visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password))
                }
            }
        },confirmButton={Button(onClick={vm.changePassword(current,replacement);passwordDialog=false},enabled=!s.busy && current.isNotEmpty() && replacement.length in 12..128 && replacement==confirmation){Text("Change")}},dismissButton={TextButton(onClick={passwordDialog=false}){Text("Cancel")}})
    }
    revoke?.let{(id,current)->AlertDialog(onDismissRequest={revoke=null},title={Text("Revoke session?")},text={Text("This device will need to sign in again.")},confirmButton={Button(onClick={vm.revokeDevice(id,current);revoke=null}){Text("Revoke")}},dismissButton={TextButton(onClick={revoke=null}){Text("Cancel")}})}
}

@Composable private fun MatchSummary(row:org.json.JSONObject){
    if(!row.isNull("home") && !row.isNull("away"))Text(row.optString("home")+" vs "+row.optString("away"),style=MaterialTheme.typography.titleMedium)
    if(row.optString("outcome")=="TIE")Text("Match tied")
    else if(!row.isNull("winner")){
        val margin=row.optInt("margin")
        val unit=row.optString("margin_unit").lowercase()
        Text(row.optString("winner")+" won by $margin "+(if(margin==1)unit.removeSuffix("s")else unit),style=MaterialTheme.typography.bodyMedium)
    }
}
