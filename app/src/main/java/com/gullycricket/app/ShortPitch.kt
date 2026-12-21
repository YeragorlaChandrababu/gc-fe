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
    val last:MutableState<Boolean>,val consecutive:MutableState<Boolean>,val tip:MutableState<Boolean>
)
@Composable internal fun rememberPitchOptions()=PitchOptions(
    rememberSaveable{mutableStateOf(true)},rememberSaveable{mutableStateOf(true)},
    rememberSaveable{mutableStateOf(true)},rememberSaveable{mutableStateOf(true)},
    rememberSaveable{mutableStateOf(false)},rememberSaveable{mutableStateOf(false)},rememberSaveable{mutableStateOf(false)}
)

internal fun JSONObject.withPitchOptions(format:String,options:PitchOptions):JSONObject {
    if(format==SHORT_PITCH)put("sixOut",options.six.value).put("wideRun",options.wide.value)
        .put("noBallRun",options.noBall.value).put("freeHitEnabled",options.freeHit.value)
        .put("lastBatter",options.last.value).put("consecutiveOvers",options.consecutive.value).put("oneTip",options.tip.value)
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
    if(row.optString("format")!=SHORT_PITCH)return null
    fun flag(db:String,api:String)=row.optBoolean(db,row.optBoolean(api,true))
    fun bonus(enabled:Boolean)=if(enabled)"+1" else "+0"
    return listOfNotNull(if(flag("six_out","sixOut"))"Six is out" else "Six scores 6",
        "Wide "+bonus(flag("wide_run","wideRun")),"No-ball "+bonus(flag("no_ball_run","noBallRun")),
        if(flag("free_hit_enabled","freeHitEnabled"))"Free hit on" else "Free hit off",
        "Last batter stands".takeIf{row.optBoolean("last_batter",row.optBoolean("lastBatter"))},
        "Consecutive overs".takeIf{row.optBoolean("consecutive_overs",row.optBoolean("consecutiveOvers"))},
        "One-tip catch".takeIf{row.optBoolean("one_tip",row.optBoolean("oneTip"))}).joinToString(" · ")
}

@Composable internal fun PitchSummary(row:JSONObject){
    val text=pitchSummary(row)?:return
    Text(text,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
}
