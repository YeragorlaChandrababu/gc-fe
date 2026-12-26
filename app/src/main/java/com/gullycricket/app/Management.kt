package com.gullycricket.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable internal fun ClubEditor(vm:CricketViewModel,org:Organization,busy:Boolean,close:()->Unit){
    var name by rememberSaveable(org.id){mutableStateOf(org.name)}
    var description by rememberSaveable(org.id){mutableStateOf(org.description)}
    var kind by rememberSaveable(org.id){mutableStateOf(org.kind)}
    AlertDialog(onDismissRequest=close,title={Text("Edit club")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            CompactField(name,{name=it},"Name")
            Choice("Type",kind,listOf("CLUB","ACADEMY","ASSOCIATION","CORPORATE","LOCAL_GROUP","ORGANIZER","INDEPENDENT_TEAM").map{it to human(it)}){kind=it}
            CompactField(description,{description=it},"Description")
        }
    },confirmButton={Button(enabled=!busy && name.isNotBlank() && name.length<=120 && description.length<=1000,
        onClick={vm.editClub(org,name,kind,description);close()}){Text("Save")}},
        dismissButton={TextButton(onClick=close){Text("Cancel")}})
}

internal fun localSchedule(value:String)=runCatching{
    java.time.Instant.parse(value).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm",java.util.Locale.ROOT))
}.getOrDefault("")

@Composable internal fun MoveMatchDialog(vm:CricketViewModel,row:JSONObject,venues:List<JSONObject>,busy:Boolean,close:()->Unit){
    var venue by rememberSaveable{mutableStateOf(row.optString("venue_id"))}
    var start by rememberSaveable{mutableStateOf(localSchedule(row.optString("scheduled_start")))}
    var end by rememberSaveable{mutableStateOf(localSchedule(row.optString("scheduled_end")))}
    val from=runCatching{matchInstant(start)}.getOrNull()
    val to=runCatching{matchInstant(end)}.getOrNull()
    val valid=from!=null && to!=null && to.isAfter(from) && java.time.Duration.between(from,to)<=java.time.Duration.ofDays(1)
    AlertDialog(onDismissRequest=close,title={Text("Edit schedule")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Choice("Venue",venue,venues.map{it.getString("id") to it.optString("name")}){venue=it}
            SchedulePicker("Start",start){start=it}
            SchedulePicker("End",end,start){end=it}
            Text(if(valid)"Local time · Existing lineups and officials stay assigned." else "Choose an end within 24 hours after the start.",style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={Button(enabled=!busy && valid && row.has("revision") && venues.any{it.optString("id")==venue},onClick={
        vm.moveMatch(row,JSONObject().put("venueId",venue).put("scheduledStart",from.toString()).put("scheduledEnd",to.toString()))
        close()
    }){Text("Save schedule")}},dismissButton={TextButton(onClick=close){Text("Cancel")}})
}

internal data class EntryCheck(val team:String,val state:String,val group:Int,val active:Int?,val inactive:Int,val shared:Int)
internal fun generationIssues(type:String,groups:Int,size:Int,rows:List<EntryCheck>):List<String> = buildList {
    val approved=rows.filter{it.state=="APPROVED"}
    if(rows.any{it.state=="PENDING"})add("Review pending registrations in Entries.")
    if(approved.size !in 2..32)add("Approve at least two teams.")
    else if(type=="KNOCKOUT"){
        if(approved.size !in setOf(2,4,8,16,32))add("Knockout needs 2, 4, 8, 16 or 32 teams.")
    }else if(groups>1)for(group in 1..groups)if(approved.count{it.group==group}<2)add("Group $group needs two approved teams.")
    approved.forEach{r->
        if(r.active!=null && r.active<size)add(r.team+" needs "+(size-r.active)+" more active players.")
        if(r.inactive>0)add(r.team+" has former members in its squad.")
        if(r.shared>0)add(r.team+" shares players with another approved squad.")
    }
}
