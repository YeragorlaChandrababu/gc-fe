package com.gullycricket.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal fun outcomeLabel(outcome:String,winner:String?,margin:Int,unit:String):String? {
    if(outcome=="TIE")return "Match tied"
    if(outcome=="NO_RESULT")return "No result"
    if(outcome=="ABANDONED")return "Match abandoned"
    if(winner.isNullOrBlank() || winner=="null")return null
    val noun=when(unit.uppercase()){
        "RUN","RUNS"->"run"
        "WICKET","WICKETS"->"wicket"
        else->return "$winner won"
    }
    if(margin<=0)return "$winner won"
    return "$winner won by $margin "+noun+if(margin==1)"" else "s"
}

internal fun resultLabel(result:JSONObject?,teams:List<JSONObject> = emptyList()):String?{
    val r=result?:return null
    val id=r.optString("winnerTeamId",r.optString("winner_team_id"))
    val winner=if(!r.isNull("winner"))r.optString("winner") else teams.firstOrNull{it.optString("id")==id}?.optString("name")
    return outcomeLabel(r.optString("outcome"),winner,r.optInt("margin"),r.optString("marginUnit",r.optString("margin_unit")))
}

@Composable internal fun ResultStrip(label:String?,provisional:Boolean=false){
    if(label.isNullOrBlank())return
    val colors=MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.small,
        color=if(provisional)colors.tertiaryContainer else colors.primaryContainer){
        Row(Modifier.padding(horizontal=10.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Mark(if(provisional)R.drawable.gc_pulse else R.drawable.gc_trophy)
            Column(Modifier.weight(1f)){
                Text(label,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
                if(provisional)Text("Provisional · awaiting approval",style=MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable internal fun TeamScoreLine(name:String,score:String?,alternate:Boolean=false,
    vm:CricketViewModel?=null,account:String="",org:String="",team:JSONObject?=null){
    val version=team?.takeUnless{it.isNull("photo_version")}?.optString("photo_version")
    val path="organizations/$org/photos/TEAM/"+team?.optString("id")
    val crest by produceState<android.graphics.Bitmap?>(null,account,path,version){
        value=null
        if(vm!=null && account.isNotBlank() && org.isNotBlank() && !version.isNullOrBlank())
            value=vm.thumbnail(account,path,version)
    }
    val colors=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
        Surface(shape=CircleShape,color=if(alternate)colors.secondaryContainer else colors.primaryContainer){
            Box(Modifier.size(34.dp),contentAlignment=Alignment.Center){
                val bitmap=crest
                if(bitmap!=null)Image(bitmap.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                else Text(name.trim().split(" ").filter{it.isNotBlank()}.take(2).joinToString(""){it.take(1)}.uppercase(),style=MaterialTheme.typography.labelLarge,maxLines=1)
            }
        }
        Text(name,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
        if(!score.isNullOrBlank() && score!="null"){
            Text(score.substringBefore(" ("),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
            if(" (" in score)Text("("+score.substringAfter(" ("),style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
        }
    }
}

@Composable internal fun ClubScores(vm:CricketViewModel,s:CricketState,row:JSONObject,card:JSONObject?=null){
    val m=s.matchWorkspace
    val innings=card?.optJSONArray("innings")
    for(side in listOf("home","away")){
        val id=row.optString(side+"_team_id")
        val team=m.teams.firstOrNull{it.optString("id")==id}
        val name=team?.optString("name")?:row.optString(side+"_name",human(side))
        val inn=(0 until (innings?.length()?:0)).mapNotNull{innings?.optJSONObject(it)}.lastOrNull{it.optString("battingTeam")==id}
        val score=if(inn==null)row.optString(side+"_score") else
            "${inn.optInt("runs")}/${inn.optInt("wickets")} ("+oversText(inn.optInt("legalBalls"))+")"
        TeamScoreLine(name,score,side=="away",vm,s.account?.id.orEmpty(),s.workspace?.org?.id.orEmpty(),team)
    }
    val result=card?.optJSONObject("result")
    ResultStrip(resultLabel(result?:row,m.teams),result!=null && card?.optBoolean("finalized")!=true)
}
