package com.gullycricket.app

import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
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

@Composable internal fun AccountManagementScreen(vm:CricketViewModel,s:CricketState,section:MutableState<String>,showClub:()->Unit){
    val a=s.account?:return
    var name by rememberSaveable(a.id,a.name){mutableStateOf(a.name)}
    var bio by rememberSaveable(a.id,a.bio){mutableStateOf(a.bio)}
    var preferences by remember(a.id,s.extras.preferences){mutableStateOf(s.extras.preferences)}
    var page by section
    if(page=="Moderation" && s.detail==null){
        key(a.id){ReviewQueue(vm,a.id){page="Privacy"}}
        return
    }
    var signOut by remember{mutableStateOf(false)}
    var revoke by remember{mutableStateOf<Pair<String,Boolean>?>(null)}
    var blockSender by remember(a.id){mutableStateOf<String?>(null)}
    blockSender?.let{sender->BlockInvitationsDialog({blockSender=null},{blockSender=null;vm.invitationBlock(sender,true)})}
    var decline by remember{mutableStateOf<String?>(null)}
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
    // The root back handler restores the screen that opened the inbox.
    RefreshList(s.refreshing,if(page=="Change password")null else ({vm.accountSection(page,true)}),state=if(page=="Home")homeScroll else detailScroll,
        contentPadding=PaddingValues(horizontal=16.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        if(page=="Inbox")item{
            Text(if(s.extras.unreadOnly)"Unread only · ${s.extras.unread}" else "${s.extras.unread} unread",
                style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
        }
        if(page !in s.extras.loadedPages && page !in setOf("Home","Profile","Change password")){
            item{
                if(s.refreshing || s.busy)ListPlaceholder()
                else TextButton(onClick={vm.accountSection(page,true)}){Text("Try loading again")}
            }
            return@RefreshList
        }
        when(page){
            "Home"->{
                item{
                    Card(onClick={page="Profile"},modifier=Modifier.fillMaxWidth(),
                        colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.primaryContainer)){
                        Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
                            Portrait(a,s.extras.portrait,68)
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                                Text(a.name,style=MaterialTheme.typography.titleLarge,maxLines=2,overflow=TextOverflow.Ellipsis)
                                Text("@"+a.username,style=MaterialTheme.typography.bodyMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                                if(a.bio.isNotBlank())Text(a.bio,style=MaterialTheme.typography.bodySmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                                Text("Edit profile",style=MaterialTheme.typography.labelLarge,modifier=Modifier.padding(top=4.dp))
                            }
                            Icon(Icons.Default.Edit,null,Modifier.size(20.dp))
                        }
                    }
                }
                item{
                    Text("My cricket",style=MaterialTheme.typography.titleMedium,modifier=Modifier.padding(vertical=8.dp))
                    AccountGroup {
                        AccountLink("Clubs",Icons.Default.Menu,s.organizations.size.toLong(),showClub)
                        AccountLink("Inbox",Icons.Default.Email,s.extras.unread){page="Inbox"}
                        AccountLink("Invitations",Icons.Default.Add,s.extras.invitations.size.toLong()){page="Invitations"}
                        AccountLink("Following",Icons.Default.Star){page="Following"}
                    }
                }
                item{
                    Text("Settings and security",style=MaterialTheme.typography.titleMedium,modifier=Modifier.padding(vertical=8.dp))
                    AccountGroup {
                        ThemeChooser(s.theme,vm::theme)
                        var sharing by remember(a.id){mutableIntStateOf(vm.sharingDefault(a.id))}
                        SharingControl(sharing,defaults=true){sharing=it;vm.setSharingDefault(a.id,it)}
                        AccountLink("Notifications",Icons.Default.Notifications){page="Notifications"}
                        AccountLink("Devices",Icons.Default.Phone){page="Devices"}
                        AccountLink("Security activity",Icons.Default.List){page="Security activity"}
                        AccountLink("Privacy and safety",Icons.Default.Lock){page="Privacy"}
                AccountLink("Change password",Icons.Default.Lock){page="Change password"}
                    }
                }
                item{
                    TextButton(onClick={signOut=true},enabled=!s.busy,modifier=Modifier.fillMaxWidth(),
                        colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)){Text("Sign out")}
                }
            }
            "Profile"->{
                item{
                    Surface(onClick={vm.openPhoto("SELF")},enabled=!s.busy,shape=MaterialTheme.shapes.large,
                        color=MaterialTheme.colorScheme.surfaceContainerLow){
                        Row(Modifier.fillMaxWidth().padding(14.dp),horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically){
                            Box{
                                Portrait(a,s.extras.portrait,84)
                                Surface(Modifier.align(Alignment.BottomEnd),shape=CircleShape,color=MaterialTheme.colorScheme.primary){
                                    Box(Modifier.size(32.dp),contentAlignment=Alignment.Center){Mark(R.drawable.gc_camera)}
                                }
                            }
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                Text("@"+a.username,style=MaterialTheme.typography.titleMedium)
                                Text(a.email,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(if(s.extras.portrait==null)"Add photo" else "Manage photo",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                item{OutlinedTextField(name,{name=it},label={Text("Display name")},singleLine=true,modifier=Modifier.fillMaxWidth(),
                    isError=name.isBlank() || name.length>120,supportingText={Text("${name.length} / 120")})}
                item{OutlinedTextField(bio,{bio=it},label={Text("Biography")},modifier=Modifier.fillMaxWidth(),minLines=2,maxLines=4,
                    isError=bio.length>500,supportingText={Text("${bio.length} / 500")})}

                item{Button(onClick={vm.saveProfile(name,bio)},modifier=Modifier.fillMaxWidth(),enabled=!s.busy && name.isNotBlank() && name.length<=120 && bio.length<=500){if(s.saving=="saveProfile")SmallProgress();Text("Save changes")}}
                item{
                    var expanded by rememberSaveable{mutableStateOf(false)}
                    TextButton(onClick={expanded=!expanded}){Text(if(expanded)"Hide account ID" else "Show account ID")}
                    if(expanded)androidx.compose.foundation.text.selection.SelectionContainer{Text(a.id,style=MaterialTheme.typography.bodySmall)}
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
            "Privacy"->{
                item{
                    var policy by remember{mutableStateOf(false)}
                    if(policy)CommunityDialog({policy=false},null)
                    TextButton(onClick={policy=true}){Text("Privacy notice and community rules")}
                    if(s.extras.canModerate)AccountLink("Review club reports",Icons.Default.List){page="Moderation"}
                    Text("Blocked invitations",style=MaterialTheme.typography.titleMedium)
                    Text("Blocking stops invitations from a person across all clubs. Shared club records remain visible.")
                    if(s.extras.blockedSenders.isEmpty())Text("No blocked senders.",color=MaterialTheme.colorScheme.primary)
                }
                items(s.extras.blockedSenders,key={it.getString("id")}){person->
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Text(person.getString("display_name")+" @"+person.getString("username"),Modifier.weight(1f))
                        TextButton(onClick={vm.invitationBlock(person.getString("id"),false)},enabled=!s.busy){Text("Unblock")}
                    }
                }
                item{
                    HorizontalDivider()
                    Text("Delete account",Modifier.padding(top=16.dp),style=MaterialTheme.typography.titleMedium)
                    Text("The server operator reviews requests to delete your account, profile and personal photos. You keep access during review. Sync scores on every device and arrange handover of clubs you own. Shared cricket records may remain after personal details are removed.")
                    if(s.extras.deletionPending)Text("Deletion requested · Awaiting review",Modifier.padding(vertical=12.dp),color=MaterialTheme.colorScheme.primary)
                    else {
                        var confirming by remember(a.id){mutableStateOf(false)}
                        OutlinedButton(onClick={confirming=true},enabled=!s.busy){Text("Request account deletion",color=MaterialTheme.colorScheme.error)}
                        if(confirming){
                            var password by remember{mutableStateOf("")}
                            AlertDialog(onDismissRequest={confirming=false},title={Text("Request permanent deletion?")},
                                text={Column{Text("Confirm with your current password.");PasswordInput("Password",password){password=it}}},
                                confirmButton={TextButton(enabled=!s.busy && password.length in 1..128,onClick={
                                    vm.requestDeletion(password);password="";confirming=false
                                }){Text("Send request",color=MaterialTheme.colorScheme.error)}},
                                dismissButton={TextButton(onClick={confirming=false}){Text("Cancel")}})
                        }
                    }
                }
            }
            "Change password"->item{PasswordForm(vm,s.busy,s.saving=="changePassword")}
            "Inbox"->{
                if(s.extras.notifications.isEmpty() && !s.busy)item{
                    EmptyNotice(if(s.extras.unreadOnly)"You’re all caught up." else "Your inbox is empty.",R.drawable.gc_cricket)
                }
                items(s.extras.notifications,key={it.getString("id")}){n->
                    val unread=n.isNull("read_at")
                    val kind=n.optString("kind")
                    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=if(unread)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)){
                        Column(Modifier.padding(horizontal=14.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                Icon(if(kind=="INVITATION")Icons.Default.Person else Icons.Default.Notifications,null,Modifier.size(18.dp))
                                Text(human(kind),Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                                if(unread)IconButton(onClick={vm.readNotification(n.getString("id"))},enabled=!s.busy){
                                    Icon(Icons.Default.Check,"Unread. Mark as read")
                                }
                            }
                            when(kind){
                                "MATCH_RESULT"->MatchSummary(n)
                                "INVITATION"->if(!n.isNull("organization_name"))Text(n.optString("organization_name")+" · "+human(n.optString("invitation_status")))
                                "CLAIM_REVIEW"->if(!n.isNull("claim_status"))Text("Claim "+human(n.optString("claim_status")).lowercase())
                            }
                            Text(activityTime(n.optString("created_at")),style=MaterialTheme.typography.bodySmall)
                            Actions{
                                if(kind=="INVITATION" && n.optString("invitation_status")=="PENDING")TextButton(onClick={page="Invitations"}){Text("Invitations")}
                                if(!n.isNull("public_match_id"))TextButton(onClick={vm.match(n.getString("public_match_id"))},enabled=!s.busy){Text("Scorecard")}
                                else if(!n.isNull("member_org_id"))TextButton(onClick={
                                    vm.openMemberMatch(n.getString("member_org_id"),n.getString(if(n.has("kind"))"resource_id" else "id"),showClub)
                                },enabled=!s.busy){Text("Club match")}
                            }
                        }
                    }
                }
            }
            "Invitations"->items(s.extras.invitations,key={it.getString("id")}){n->
                ActivityRow(Icons.Default.Person,n.optString("organization_name"),human(n.optString("role"))){
                    if(!n.isNull("invited_by"))TextButton(onClick={blockSender=n.getString("invited_by")},enabled=!s.busy){Text("Block")}
                    FilledTonalIconButton(onClick={vm.decideInvitation(n.getString("id"),true)},enabled=!s.busy){
                        Icon(Icons.Default.Check,"Accept invitation")
                    }
                    IconButton(onClick={decline=n.getString("id")},enabled=!s.busy){
                        Icon(Icons.Default.Close,"Decline invitation",tint=MaterialTheme.colorScheme.error)
                    }
                }
            }
            "Devices"->items(s.extras.sessions,key={it.getString("id")}){n->
                val current=n.optBoolean("current")
                ActivityRow(Icons.Default.Phone,if(current)"This device" else n.optString("deviceLabel","Other device"),
                    "Expires "+activityTime(n.optString("expiresAt"))){
                    TextButton(onClick={revoke=n.getString("id") to current},enabled=!s.busy){
                        Text("Revoke",color=MaterialTheme.colorScheme.error)
                    }
                }
            }
            "Following"->{
                if(s.extras.followed.isEmpty() && !s.busy)item{EmptyNotice("Follow a match from its scorecard to see it here.",R.drawable.gc_cricket)}
                items(s.extras.followed,key={it.getString("id")}){n->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){
                    MatchSummary(n)
                    Text(human(n.optString("status"))+" · "+activityTime(n.optString("scheduled_start")),style=MaterialTheme.typography.bodySmall)
                    Actions{
                        if(!n.isNull("public_match_id"))TextButton(onClick={vm.match(n.getString("public_match_id"))},enabled=!s.busy){Text("Scorecard")}
                                else if(!n.isNull("member_org_id"))TextButton(onClick={
                                    vm.openMemberMatch(n.getString("member_org_id"),n.getString(if(n.has("kind"))"resource_id" else "id"),showClub)
                                },enabled=!s.busy){Text("Club match")}
                        TextButton(onClick={vm.followMatch(n.getString("id"),false)},enabled=!s.busy){Text("Unfollow")}
                    }
                }}}
            }
            "Security activity"->items(s.extras.security,key={it.getString("id")}){n->
                ActivityRow(Icons.Default.Lock,human(n.optString("action")),null){
                    Text(activityTime(n.optString("occurred_at")),Modifier.widthIn(max=132.dp),
                        textAlign=androidx.compose.ui.text.style.TextAlign.End,style=MaterialTheme.typography.bodySmall,
                        color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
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
        if(page=="Invitations" && s.extras.invitations.isEmpty())item{EmptyNotice("No pending invitations.",R.drawable.gc_club)}
        if(page=="Devices" && s.extras.sessions.isEmpty())item{Text("No active devices.")}
        if(page=="Security activity" && s.extras.security.isEmpty())item{EmptyNotice("No recent security activity.",R.drawable.gc_pulse)}
    }
    decline?.let{id->AlertDialog(onDismissRequest={decline=null},title={Text("Decline invitation?")},
        confirmButton={TextButton(onClick={decline=null;vm.decideInvitation(id,false)},enabled=!s.busy){Text("Decline")}},
        dismissButton={TextButton(onClick={decline=null}){Text("Cancel")}})}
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

@Composable private fun ActivityRow(icon:ImageVector,title:String,subtitle:String?,trailing:@Composable RowScope.()->Unit){
    Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceContainerLow){
        Row(Modifier.fillMaxWidth().heightIn(min=62.dp).padding(horizontal=12.dp,vertical=8.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
            Icon(icon,null,Modifier.size(20.dp),tint=MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(horizontal=4.dp)){
                Text(title,style=MaterialTheme.typography.titleSmall)
                if(subtitle!=null)Text(subtitle,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            trailing()
        }
    }
}

@Composable private fun Portrait(a:Account,bytes:ByteArray?,size:Int){
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null,bytes){
        value=null
        if(bytes!=null)value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default){
            val options=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
            android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
            if(options.outWidth in 1..1024 && options.outHeight in 1..1024){
                options.inJustDecodeBounds=false
                if(minOf(options.outWidth,options.outHeight)>=640)options.inSampleSize=2
                android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)?.asImageBitmap()
            }else null
        }
    }
    Surface(Modifier.size(size.dp),shape=CircleShape,color=MaterialTheme.colorScheme.primary){
        val avatar=image
        if(avatar!=null)androidx.compose.foundation.Image(avatar,"Profile photo",modifier=Modifier.fillMaxSize().clip(CircleShape),
            contentScale=androidx.compose.ui.layout.ContentScale.Crop)
        else Box(contentAlignment=Alignment.Center){
            Text(a.name.trim().split(' ').filter{it.isNotBlank()}.take(2).joinToString(""){it.take(1)}.uppercase(),
                style=MaterialTheme.typography.headlineSmall,maxLines=1)
        }
    }
}

@Composable internal fun BlockInvitationsDialog(close:()->Unit,confirm:()->Unit){
    AlertDialog(onDismissRequest=close,title={Text("Block invitations?")},
        text={Text("Decline all pending invitations from this sender and stop future ones across clubs. You can unblock in Account → Privacy and safety.")},
        confirmButton={TextButton(onClick=confirm){Text("Block")}},
        dismissButton={TextButton(onClick=close){Text("Cancel")}})
}

@Composable internal fun ThemeChooser(selected:String,select:(String)->Unit){
    var open by rememberSaveable { mutableStateOf(false) }
    val options=remember { listOf("SYSTEM" to "System default","LIGHT" to "Light","DIM" to "Dim","DARK" to "Black (OLED)") }
    val current=options.firstOrNull { it.first==selected }?.second ?: "System default"
    AccountLink("Theme · $current",Icons.Default.Settings){open=true}
    if(open)AlertDialog(
        onDismissRequest={open=false},
        title={Text("Theme")},
        text={
            Column {
                Text("Applies immediately on this device.",style=MaterialTheme.typography.bodyMedium)
                Column(Modifier.selectableGroup().padding(top=8.dp)){
                    options.forEach { (value,label) ->
                        Row(Modifier.fillMaxWidth().heightIn(min=52.dp).selectable(
                            selected=selected==value,role=Role.RadioButton,
                            onClick={select(value);open=false}
                        ),verticalAlignment=Alignment.CenterVertically){
                            RadioButton(selected=selected==value,onClick=null)
                            Text(label,Modifier.weight(1f).padding(horizontal=12.dp))
                            val swatch=when(value){
                                "LIGHT"->0xFFF4F8F8
                                "DIM"->0xFF101717
                                "DARK"->0xFF000000
                                else->null
                            }
                            if(swatch!=null)Surface(
                                modifier=Modifier.size(24.dp),shape=CircleShape,
                                color=androidx.compose.ui.graphics.Color(swatch),
                                border=androidx.compose.foundation.BorderStroke(1.dp,MaterialTheme.colorScheme.outline)
                            ){}
                        }
                    }
                }
            }
        },
        confirmButton={TextButton(onClick={open=false}){Text("Close")}}
    )
}
