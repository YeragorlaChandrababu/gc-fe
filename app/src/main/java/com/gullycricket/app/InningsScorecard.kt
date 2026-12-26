package com.gullycricket.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.json.JSONObject

private val extraKeys=listOf("wides","noBalls","byes","legByes")

/** Uses the last coherent scorecard snapshot. Public responses have aggregates only. */
@Composable internal fun InningsScorecard(
    row:JSONObject,team:String,scheduledOvers:Int,
    playerNames:Map<String,String>?=null,onPlayer:((String)->Unit)?=null
) {
    val runs=row.optInt("runs")
    val wickets=row.optInt("wickets")
    val balls=row.optInt("legalBalls")
    val complete=row.optBoolean("complete")
    val target=if(row.isNull("target"))null else row.optInt("target")
    val overs=row.optJSONObject("rules")?.optInt("overs")?.takeIf{it>0}?:scheduledOvers
    val chase=chaseProgress(target,runs,balls,overs,complete)
    var expanded by rememberSaveable(row.optInt("number"),team,complete){mutableStateOf(true)}
    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceContainerLow)){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text(team,style=MaterialTheme.typography.titleMedium)
                    Text("Innings ${row.optInt("number")} · "+(if(complete)"Complete" else "In progress"),style=MaterialTheme.typography.labelMedium)
                }
                ScoreNumber("$runs/$wickets")
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                Text("Overs "+oversText(balls)+(if(overs>0)" / $overs" else ""),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                Text("Run rate "+rateText(runs,balls),style=MaterialTheme.typography.bodyMedium)
            }
            if(overs in 1..50){
                val progress by androidx.compose.animation.core.animateFloatAsState((balls.toFloat()/(overs*6)).coerceIn(0f,1f),label="Overs")
            LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth())
            }
            if(target!=null)Text("Target $target",style=MaterialTheme.typography.labelLarge)
            if(chase!=null){
                Surface(color=MaterialTheme.colorScheme.secondaryContainer,shape=MaterialTheme.shapes.small,modifier=Modifier.fillMaxWidth()){
                    Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
                        Text("${chase.runsNeeded} needed from ${chase.ballsRemaining} balls",style=MaterialTheme.typography.titleSmall)
                        Text("Required run rate: "+chase.requiredRate,style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if(!complete && overs>0)Text("Overs left  "+oversText((overs*6-balls).coerceAtLeast(0))+
                (if(row.optBoolean("freeHit"))"   ·   Free hit" else ""),style=MaterialTheme.typography.labelMedium)
            if(playerNames!=null && row.optJSONObject("batting")!=null && !complete && !expanded)
                PlayerFigures(row,playerNames,live=true,onPlayer=onPlayer)
            // Older servers do not send the public extras breakdown. Missing means unknown, not zero.
            val figures=row.optJSONObject("batting")
            if(row.has("fours") || figures!=null){
                fun count(key:String)=figures?.keys()?.asSequence()?.sumOf{figures.getJSONObject(it).optInt(key)}?:row.optInt(key)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    BoundaryStat("4s",count("fours"),false)
                    BoundaryStat("6s",count("sixes"),true)
                    Text((4*count("fours")+6*count("sixes")).toString()+" boundary runs",style=MaterialTheme.typography.labelMedium,modifier=Modifier.align(Alignment.CenterVertically))
                }
            }
            if(extraKeys.all{row.has(it) && !row.isNull(it)}){
                Text("Extras ${extraKeys.sumOf{row.optInt(it)}}   ·   WD ${row.optInt("wides")}  ·  NB ${row.optInt("noBalls")}  ·  B ${row.optInt("byes")}  ·  LB ${row.optInt("legByes")}",style=MaterialTheme.typography.bodySmall)
            }
            if(playerNames!=null && row.optJSONObject("batting")!=null){
                HorizontalDivider()
                TextButton(onClick={expanded=!expanded}){Text(if(expanded)"Show summary" else "Full scorecard")}
                if(expanded){InningsLeaders(row,playerNames);PlayerFigures(row,playerNames,onPlayer=onPlayer)}
            }
        }
    }
}

@Composable private fun RowScope.Figure(text:String,header:Boolean=false,width:Float=1f){
    Text(text,Modifier.weight(width),style=if(header)MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,textAlign=TextAlign.End)
}

@Composable internal fun PlayerFigures(row:JSONObject,names:Map<String,String>,live:Boolean=false,report:JSONObject?=null,onPlayer:((String)->Unit)?=null){
    val batting=row.optJSONObject("batting")?:return
    val bowling=row.optJSONObject("bowling")?:JSONObject()
    val complete=row.optBoolean("complete")
    fun name(id:String)=names[id]?.takeIf{it.isNotBlank()}?:id.takeIf{it.startsWith("Batter ") || it.startsWith("Bowler ")}?:"Player"
    val wickets=report?.reportRows("fallOfWickets").orEmpty().associateBy{it.optString("batterId")}
    val overs=report?.reportRows("overs").orEmpty()
    val recent=listOf(row.optString("currentBowler"),row.optString("previousBowler"))
    val header=Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(vertical=6.dp,horizontal=3.dp)
    fun ids(o:JSONObject)=o.keys().asSequence().sortedWith(compareBy<String>{
        when{
            !complete && it==row.optString("striker")->0
            !complete && it==row.optString("nonStriker")->1
            !complete && it==row.optString("currentBowler")->0
            else->2
        }
    }.thenBy{name(it).lowercase()}).toList()
    Row(header,verticalAlignment=Alignment.CenterVertically){
        Text("Batter",Modifier.weight(3.1f),style=MaterialTheme.typography.labelSmall)
        listOf("R","B","4s","6s").forEach{Figure(it,true)};Figure("SR",true,1.6f)
    }
    ids(batting).filter{!live || it==row.optString("striker") || it==row.optString("nonStriker")}.forEach{id->
        val b=batting.getJSONObject(id)
        val status=when{
            b.optBoolean("retiredAtLimit")->"Retired · run limit"
            !b.isNull("dismissal")->b.optString("dismissal").replace('_',' ').lowercase()
            !complete && id==row.optString("striker")->"On strike"
            !complete && id==row.optString("nonStriker")->"Non-striker"
            else->"Not out"
        }
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.55f))
        Row(Modifier.fillMaxWidth().padding(vertical=3.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(3.1f)){
                Text(name(id),Modifier.clickable(enabled=onPlayer!=null){onPlayer?.invoke(id)},style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.primary)
                val out=wickets[id]
                Text(status+if(out!=null)fieldingNote(out,::name) else "",style=MaterialTheme.typography.labelSmall,color=if(!b.isNull("dismissal") && b.optString("dismissal")!="RETIRED_HURT")MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
            Figure(b.optInt("runs").toString());Figure(b.optInt("balls").toString())
            Figure(b.optInt("fours").toString());Figure(b.optInt("sixes").toString())
            Figure(rateText(b.optInt("runs"),b.optInt("balls"),100),width=1.6f)
        }
    }
    val eligible=row.optJSONArray("battingPlayers")
    if(report!=null){
        HorizontalDivider()
        Text("Extras  ${extraKeys.sumOf{row.optInt(it)}}   (b ${row.optInt("byes")}, lb ${row.optInt("legByes")}, w ${row.optInt("wides")}, nb ${row.optInt("noBalls")})",style=MaterialTheme.typography.bodySmall)
        Text("Total  ${row.optInt("runs")}/${row.optInt("wickets")}   ·   "+oversText(row.optInt("legalBalls"))+" ov   ·   RR "+rateText(row.optInt("runs"),row.optInt("legalBalls")),style=MaterialTheme.typography.titleSmall)
    }
    if(!live && eligible!=null){
        val remaining=(0 until eligible.length()).map{eligible.optString(it)}.filter{!batting.has(it)}.map(::name).sorted()
        if(remaining.isNotEmpty())Text((if(complete)"Did not bat: " else "Yet to bat: ")+remaining.joinToString(", "),style=MaterialTheme.typography.bodySmall)
    }
    HorizontalDivider()
    if(bowling.length()==0)Text("No deliveries yet.",style=MaterialTheme.typography.bodySmall)
    else{
        Row(header,verticalAlignment=Alignment.CenterVertically){
            Text("Bowler",Modifier.weight(3.1f),style=MaterialTheme.typography.labelSmall)
            (if(report!=null)listOf("O","M","R","W") else listOf("O","R","W")).forEach{Figure(it,true)};Figure("Econ",true,1.6f)
        }
        ids(bowling).filter{!live || it in recent}.forEach{id->
            val b=bowling.getJSONObject(id)
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(3.1f)){
                    Text(name(id),Modifier.clickable(enabled=onPlayer!=null){onPlayer?.invoke(id)},style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.primary)
                    if(!complete && id==row.optString("currentBowler"))Text("Bowling",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.primary)
                    Text("WD ${b.optInt("wides")} · NB ${b.optInt("noBalls")}",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Figure(oversText(b.optInt("balls")))
                if(report!=null)Figure(if(overs.isEmpty() || overs.any{!it.has("chargedRuns")})"—" else overs.count{it.optString("bowlerId")==id && it.optInt("legalBalls")==6 && it.optInt("chargedRuns")==0}.toString())
                Figure(b.optInt("runs").toString());Figure(b.optInt("wickets").toString())
                Figure(rateText(b.optInt("runs"),b.optInt("balls")),width=1.6f)
            }
        }
    }
    if(!live)Text("SR = strike rate · Econ = runs per over",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun BoundaryStat(label:String,total:Int,six:Boolean){
    val colors=MaterialTheme.colorScheme
    Surface(shape=MaterialTheme.shapes.small,color=if(six)colors.tertiaryContainer else colors.secondaryContainer){
        Text("$label  $total",Modifier.padding(horizontal=8.dp,vertical=4.dp),style=MaterialTheme.typography.labelLarge)
    }
}

@Composable internal fun SectionLabel(title:String,icon:Int){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
        Mark(icon)
        Text(title,style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.primary)
    }
}
