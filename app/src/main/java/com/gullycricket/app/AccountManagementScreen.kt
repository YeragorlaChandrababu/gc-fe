package com.gullycricket.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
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
    var name by rememberSaveable(a.id,a.name){mutableStateOf(a.name)}
    var bio by rememberSaveable(a.id,a.bio){mutableStateOf(a.bio)}
    var preferences by remember(a.id,s.extras.preferences){mutableStateOf(s.extras.preferences)}
    var page by rememberSaveable(a.id){mutableStateOf("Home")}
    var signOut by remember{mutableStateOf(false)}
    var revoke by remember{mutableStateOf<Pair<String,Boolean>?>(null)}
    val owner=LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(owner,a.id,page,s.restoring,s.busy,s.detail!=null){
        if(!s.restoring && !s.busy && s.detail==null)owner.repeatOnLifecycle(Lifecycle.State.STARTED){
            while(true){
                vm.accountSection(page)
                kotlinx.coroutines.delay(60000)
            }
        }
    }
    val match=s.detail
    if(match!=null){
        val id=match.getJSONObject("match").getString("id")
        val lifecycle=LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle,id){lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){vm.watchPublicScore(id)}}
        BackHandler(onBack=vm::closeDetail)
        ScoreDetail(match,vm::closeDetail)
        return
    }
    val homeScroll=rememberLazyListState()
    val detailScroll=key(page){rememberLazyListState()}
    BackHandler(enabled=page!="Home"){page="Home"}
    LazyColumn(Modifier.fillMaxSize(),state=if(page=="Home")homeScroll else detailScroll,
        contentPadding=PaddingValues(horizontal=16.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        if(page!="Home")item{
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                IconButton(onClick={page="Home"}){Icon(Icons.Default.ArrowBack,"Back to account")}
                Text(page,Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                if(page!="Profile" && page!="Change password")IconButton(onClick={vm.accountSection(page,true)},enabled=!s.busy){
                    Icon(Icons.Default.Refresh,"Refresh account activity")
                }
            }
        }
        if(page !in s.extras.loadedPages && page !in setOf("Home","Profile","Change password")){
            item{
                if(s.refreshing || s.busy)ListPlaceholder()
                else TextButton(onClick={vm.accountSection(page,true)}){Text("Try loading again")}
            }
            return@LazyColumn
        }
        when(page){
            "Home"->{
                item{
                    Card(onClick={page="Profile"},modifier=Modifier.fillMaxWidth(),
                        colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.primaryContainer)){
                        Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                            Surface(shape=CircleShape,color=MaterialTheme.colorScheme.primary){
                                Box(Modifier.size(50.dp),contentAlignment=Alignment.Center){
                                    Text(a.name.trim().take(1).uppercase(),style=MaterialTheme.typography.headlineSmall)
                                }
                            }
                            Column(Modifier.weight(1f)){
                                Text(a.name,style=MaterialTheme.typography.titleLarge,maxLines=2,overflow=TextOverflow.Ellipsis)
                                Text("@"+a.username,style=MaterialTheme.typography.bodyMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                                Text("Edit profile",style=MaterialTheme.typography.labelLarge,modifier=Modifier.padding(top=4.dp))
                            }
                            Icon(Icons.Default.Edit,null)
                        }
                    }
                }
                item{
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text("My cricket",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                        IconButton(onClick={vm.accountSection(page,true)},enabled=!s.busy){Icon(Icons.Default.Refresh,"Refresh account activity")}
                    }
                    AccountGroup {
                        AccountLink("Inbox",Icons.Default.Email,s.extras.unread){page="Inbox"}
                        AccountLink("Invitations",Icons.Default.Add,s.extras.invitations.size.toLong()){page="Invitations"}
                        AccountLink("Following",Icons.Default.Star){page="Following"}
                    }
                }
                item{
                    Text("Settings and security",style=MaterialTheme.typography.titleMedium,modifier=Modifier.padding(vertical=8.dp))
                    AccountGroup {
                        AccountLink("Notifications",Icons.Default.Notifications){page="Notifications"}
                        AccountLink("Devices",Icons.Default.Phone){page="Devices"}
                        AccountLink("Security activity",Icons.Default.List){page="Security activity"}
                        AccountLink("Change password",Icons.Default.Lock){page="Change password"}
                    }
                }
                item{
                    TextButton(onClick={signOut=true},enabled=!s.busy,modifier=Modifier.fillMaxWidth(),
                        colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)){Text("Sign out")}
                }
            }
            "Profile"->{
                item{Text(a.email,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                item{OutlinedButton(onClick={vm.openPhoto("SELF")},enabled=!s.busy){Text("Manage profile photo")}}
                item{OutlinedTextField(name,{name=it},label={Text("Display name")},singleLine=true,modifier=Modifier.fillMaxWidth(),
                    isError=name.isBlank() || name.length>120,supportingText={Text("${name.length} / 120")})}
                item{OutlinedTextField(bio,{bio=it},label={Text("Biography")},modifier=Modifier.fillMaxWidth(),minLines=2,maxLines=4,
                    isError=bio.length>500,supportingText={Text("${bio.length} / 500")})}
                item{Choice("Theme",s.theme,listOf("SYSTEM" to "System default","LIGHT" to "Light","DARK" to "Dark"),vm::theme)}
                item{Button(onClick={vm.saveProfile(name,bio)},modifier=Modifier.fillMaxWidth(),enabled=!s.busy && name.isNotBlank() && name.length<=120 && bio.length<=500){if(s.saving=="saveProfile")SmallProgress();Text("Save changes")}}
                item{
                    Text("Account ID",style=MaterialTheme.typography.labelMedium)
                    androidx.compose.foundation.text.selection.SelectionContainer{Text(a.id,style=MaterialTheme.typography.bodySmall)}
                }
            }
            "Notifications"->{
                item{Text("Choose what appears in your inbox.",style=MaterialTheme.typography.bodyMedium)}
                items(listOf("Invitations","Player claim updates","Match results").withIndex().toList()){(i,text)->
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text(text,Modifier.weight(1f))
                        Switch(preferences[i],{value->preferences=preferences.mapIndexed{j,old->if(i==j)value else old}},enabled=!s.busy)
                    }
                }
                item{Button(onClick={vm.saveNotifications(preferences)},modifier=Modifier.fillMaxWidth(),enabled=!s.busy && preferences!=s.extras.preferences){if(s.saving=="saveNotifications")SmallProgress();Text("Save preferences")}}
            }
            "Change password"->item{PasswordForm(vm,s.busy,s.saving=="changePassword")}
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
                Text("Expires "+activityTime(n.optString("expiresAt")),style=MaterialTheme.typography.bodySmall)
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
        if(page=="Invitations" && s.extras.invitations.isEmpty())item{Text("No pending invitations.")}
        if(page=="Devices" && s.extras.sessions.isEmpty())item{Text("No active devices.")}
        if(page=="Security activity" && s.extras.security.isEmpty())item{Text("No recent security activity.")}
    }
    if(signOut)AlertDialog(onDismissRequest={signOut=false},title={Text("Sign out?")},
        text={Text("You’ll need to sign in again on this device.")},
        confirmButton={TextButton(onClick={signOut=false;vm.logout()},enabled=!s.busy){Text("Sign out")}},
        dismissButton={TextButton(onClick={signOut=false}){Text("Cancel")}})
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

@Composable private fun AccountGroup(content:@Composable ColumnScope.()->Unit){
    Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceContainerLow){
        Column(Modifier.fillMaxWidth().padding(vertical=4.dp),content=content)
    }
}

@Composable private fun AccountLink(label:String,icon:ImageVector,count:Long=0,onClick:()->Unit){
    Row(Modifier.fillMaxWidth().clickable(onClick=onClick).heightIn(min=52.dp).padding(horizontal=16.dp,vertical=8.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
        Icon(icon,null,Modifier.size(21.dp),tint=MaterialTheme.colorScheme.primary)
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge)
        if(count>0)Badge(containerColor=MaterialTheme.colorScheme.primary){Text(if(count>99)"99+" else count.toString())}
        Icon(Icons.Default.KeyboardArrowRight,null,tint=MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable private fun PasswordForm(vm:CricketViewModel,busy:Boolean,saving:Boolean){
    var current by remember{mutableStateOf("")}
    var replacement by remember{mutableStateOf("")}
    var confirmation by remember{mutableStateOf("")}
    val mismatch=confirmation.isNotEmpty() && confirmation!=replacement
    Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
        Text("Changing your password signs you out on all devices.",style=MaterialTheme.typography.bodyMedium)
        PasswordInput("Current password",current){current=it}
        PasswordInput("New password",replacement){replacement=it}
        Text("Use 12–128 characters.",style=MaterialTheme.typography.bodySmall)
        PasswordInput("Confirm new password",confirmation){confirmation=it}
        if(mismatch)Text("Passwords don’t match.",color=MaterialTheme.colorScheme.error)
        Button(onClick={vm.changePassword(current,replacement)},modifier=Modifier.fillMaxWidth(),
            enabled=!busy && current.isNotEmpty() && replacement.length in 12..128 && replacement==confirmation){
            if(saving)SmallProgress()
            Text("Change password")
        }
    }
}

@Composable private fun PasswordInput(label:String,value:String,change:(String)->Unit){
    OutlinedTextField(value,change,modifier=Modifier.fillMaxWidth(),label={Text(label)},singleLine=true,
        visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password))
}
