package com.gullycricket.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable internal fun CommunityDialog(close:()->Unit,accept:(()->Unit)?){
    AlertDialog(onDismissRequest=close,title={Text(if(accept==null)"Privacy and safety" else "Before you share")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text("Community rules · Version 1",style=MaterialTheme.typography.titleMedium)
            Text("Only share content you have permission to use. Obtain consent for identifiable people and guardian permission for minors.")
            Text("No harassment, hate, sexual exploitation, threats, impersonation, spam or disclosure of private information. Report abuse from club options. Operators may remove content or restrict access.")
            Text("Privacy during testing",style=MaterialTheme.typography.titleMedium)
            Text("Your server uses email, username, password hash and sessions for sign-in, security and recovery. Verification messages use the operator’s mail service. Club members can see shared records and photos. Public matches can show player names and scores to anyone.")
            Text("Your device stores cached data and unsent scores. Sync before clearing storage. The server operator manages reports, security records, diagnostics and backups. Contact the operator who provided access about retention or privacy.")
            Text("Request deletion in Account → Privacy and safety. After club and scoring handoff, the operator can clear sign-in data, personal photos and linked profile details. Shared content, pseudonymous match history, reports and backups may remain.")
            if(accept!=null)Text("Accepting records your agreement on this server and continues your action.",style=MaterialTheme.typography.labelLarge)
        }},
        confirmButton={if(accept==null)TextButton(onClick=close){Text("Close")} else Button(onClick=accept){Text("Agree and continue")}},
        dismissButton={if(accept!=null)TextButton(onClick=close){Text("Cancel")}})
}
