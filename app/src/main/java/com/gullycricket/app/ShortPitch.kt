package com.gullycricket.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal const val SHORT_PITCH="SHORT_PITCH"
internal fun formatLabel(value:String)=when(value){
    SHORT_PITCH->"Short pitch"
    "CUSTOM"->"Custom"
    else->value
}
internal val gameFormats=listOf("T5","T10","T20","ODI",SHORT_PITCH,"CUSTOM").map{it to formatLabel(it)}

internal class PitchOptions(
    val six:MutableState<Boolean>,val wide:MutableState<Boolean>,
    val noBall:MutableState<Boolean>,val freeHit:MutableState<Boolean>,
    val last:MutableState<Boolean>,val consecutive:MutableState<Boolean>,val tip:MutableState<Boolean>,
    val cap:MutableState<String>,val retirement:MutableState<String>
)
@Composable internal fun rememberPitchOptions(row:JSONObject?=null)=PitchOptions(
    rememberSaveable{mutableStateOf(row?.optBoolean("six_out",true)?:true)},rememberSaveable{mutableStateOf(row?.optBoolean("wide_run",true)?:true)},
    rememberSaveable{mutableStateOf(row?.optBoolean("no_ball_run",true)?:true)},rememberSaveable{mutableStateOf(row?.optBoolean("free_hit_enabled",true)?:true)},
    rememberSaveable{mutableStateOf(row?.optBoolean("last_batter")?:false)},rememberSaveable{mutableStateOf(row?.optBoolean("consecutive_overs")?:false)},rememberSaveable{mutableStateOf(row?.optBoolean("one_tip")?:false)},
    rememberSaveable{mutableStateOf(row?.optString("max_bowler_overs","0")?:"0")},rememberSaveable{mutableStateOf(row?.optInt("retire_at")?.takeIf{it>0}?.toString().orEmpty())}
)

internal fun JSONObject.withPitchOptions(format:String,options:PitchOptions):JSONObject {
    if(format==SHORT_PITCH)put("sixOut",options.six.value).put("wideRun",options.wide.value)
        .put("noBallRun",options.noBall.value).put("freeHitEnabled",options.freeHit.value)
        .put("lastBatter",options.last.value).put("consecutiveOvers",options.consecutive.value).put("oneTip",options.tip.value)
    if(format in limitFormats){
        put("maxBowlerOvers",options.cap.value.toInt())
        put("retireAt",options.retirement.value.toIntOrNull()?:0)
    }
    return this
}

@Composable internal fun PitchEditor(options:PitchOptions){
    Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.surfaceContainerLow){
        Column(Modifier.padding(10.dp)){
            Text("Short pitch rules",style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.primary)
            listOf("Six is out" to options.six,"Add 1 for a wide" to options.wide,
                "Add 1 for a no-ball" to options.noBall,"Free hit after a no-ball" to options.freeHit,
                "Last batter stands" to options.last,"Allow consecutive overs" to options.consecutive,
                "One-tip, one-hand catch" to options.tip).forEach{(label,option)->
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(option.value,role=Role.Switch,onValueChange={option.value=it}),
                    verticalAlignment=Alignment.CenterVertically){
                    Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                    Switch(checked=option.value,onCheckedChange=null)
                }
            }
            if(options.last.value)Text("The final batter bats alone and keeps strike after every run and over.",style=MaterialTheme.typography.bodySmall)
            Text("Wides and no-balls are rebowled. Completed runs still count."+
                if(options.six.value)" Sixes on no-balls and free hits score normally." else "",
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal fun pitchSummary(row:JSONObject):String? {
    val cap=row.optInt("max_bowler_overs",row.optInt("maxBowlerOvers"))
    val runs=row.optInt("retire_at",row.optInt("retireAt"))
    val limits=listOfNotNull("Max $cap overs per bowler".takeIf{cap>0},"Retire at $runs".takeIf{runs>0})
    if(row.optString("format")!=SHORT_PITCH)return limits.joinToString(" · ").takeIf{it.isNotEmpty()}
    fun flag(db:String,api:String)=row.optBoolean(db,row.optBoolean(api,true))
    fun bonus(enabled:Boolean)=if(enabled)"+1" else "+0"
    return (limits+listOfNotNull(if(flag("six_out","sixOut"))"Six is out" else "Six scores 6",
        "Wide "+bonus(flag("wide_run","wideRun")),"No-ball "+bonus(flag("no_ball_run","noBallRun")),
        if(flag("free_hit_enabled","freeHitEnabled"))"Free hit on" else "Free hit off",
        "Last batter stands".takeIf{row.optBoolean("last_batter",row.optBoolean("lastBatter"))},
        "Consecutive overs".takeIf{row.optBoolean("consecutive_overs",row.optBoolean("consecutiveOvers"))},
        "One-tip catch".takeIf{row.optBoolean("one_tip",row.optBoolean("oneTip"))})).joinToString(" · ")
}

@Composable internal fun PitchSummary(row:JSONObject){
    val text=pitchSummary(row)?:return
    Text(text,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
}

private val limitFormats=setOf(SHORT_PITCH,"CUSTOM","T5","T10")
internal fun PitchOptions.validLimits(format:String,overs:String,size:String):Boolean {
    if(format !in limitFormats)return true
    val n=overs.toIntOrNull()?:return false
    val players=size.toIntOrNull()?:return false
    val max=cap.value.toInt()
    return (max==0 || (max in 1..n && max*players>=n)) &&
        (retirement.value.isBlank() || (retirement.value.toIntOrNull()?:0) in 1..999)
}

@Composable internal fun LimitEditor(format:String,overs:String,size:String,options:PitchOptions){
    if(format !in limitFormats)return
    val n=overs.toIntOrNull()?.takeIf{it in 1..50}?:return
    val players=size.toIntOrNull()?.takeIf{it in 2..11}?:return
    val minimum=(n+players-1)/players
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
        Text("Innings limits",style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.primary)
        Choice("Maximum overs per bowler",options.cap.value,listOf("0" to "No extra limit")+
            (minimum..n).map{it.toString() to if(it==1)"1 over" else "$it overs"}){options.cap.value=it}
        OutlinedTextField(value=options.retirement.value,onValueChange={v->if(v.length<=3 && v.all{it in '0'..'9'})options.retirement.value=v},
            label={Text("Retire at runs (optional)")},placeholder={Text("Off")},
            keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number),
            modifier=Modifier.fillMaxWidth(),singleLine=true)
        if(!options.validLimits(format,overs,size))Text("Choose a cap of $minimum to $n overs or no extra limit. Enter 1–999 runs or leave blank.",color=MaterialTheme.colorScheme.error)
        else if(options.retirement.value.isNotEmpty())Text("Choose an unused batter when the limit is reached. The retired batter can return at a wicket. Winning, final and wicket balls take priority.",style=MaterialTheme.typography.bodySmall)
    }
}
