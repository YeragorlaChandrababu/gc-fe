package com.gullycricket.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable internal fun AccountManagementScreen(vm:CricketViewModel,s:CricketState){
    val a=s.account?:return
    var name by remember(a.id,a.name){mutableStateOf(a.name)}
    var bio by remember(a.id,a.bio){mutableStateOf(a.bio)}
    var preferences by remember(a.id,s.extras.preferences){mutableStateOf(s.extras.preferences)}
    var page by remember(a.id){mutableStateOf("Profile")}
    var passwordDialog by remember{mutableStateOf(false)}
    var revoke by remember{mutableStateOf<Pair<String,Boolean>?>(null)}
    LaunchedEffect(a.id){vm.refreshExtras()}
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{Text(a.name,style=MaterialTheme.typography.headlineSmall);Text(a.email);Text("@"+a.username,style=MaterialTheme.typography.bodySmall)}
        item{Choice("Account section",page,listOf("Profile","Inbox","Invitations","Devices","Following","Security activity").map{it to it}){page=it;vm.refreshExtras()}}
        item{TextButton(onClick=vm::refreshExtras,enabled=!s.busy){Text("Refresh account data")}}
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
                item{Text("Unread: "+s.extras.unread);TextButton(onClick={vm.readNotification(null)},enabled=!s.busy){Text("Mark all read")}}
                items(s.extras.notifications){n->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                    Text(human(n.optString("kind")),style=MaterialTheme.typography.titleMedium)
                    Text(n.optString("created_at"),style=MaterialTheme.typography.bodySmall)
                    if(n.isNull("read_at"))TextButton(onClick={vm.readNotification(n.getString("id"))},enabled=!s.busy){Text("Mark read")}
                }}}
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
            "Following"->items(s.extras.followed){n->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                Text(n.optString("home")+" vs "+n.optString("away"),style=MaterialTheme.typography.titleMedium);Text(human(n.optString("status")))
                TextButton(onClick={vm.followMatch(n.getString("id"),false);},enabled=!s.busy){Text("Unfollow")}
            }}}
            "Security activity"->items(s.extras.security){n->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                Text(human(n.optString("action")));Text(n.optString("occurred_at"),style=MaterialTheme.typography.bodySmall)
            }}}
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
