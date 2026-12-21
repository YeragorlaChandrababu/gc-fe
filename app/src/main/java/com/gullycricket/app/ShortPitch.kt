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
    val noBall:MutableState<Boolean>,val freeHit:MutableState<Boolean>
)
@Composable internal fun rememberPitchOptions()=PitchOptions(
    rememberSaveable{mutableStateOf(true)},rememberSaveable{mutableStateOf(true)},
    rememberSaveable{mutableStateOf(true)},rememberSaveable{mutableStateOf(true)}
)

internal fun JSONObject.withPitchOptions(format:String,options:PitchOptions):JSONObject {
    if(format==SHORT_PITCH)put("sixOut",options.six.value).put("wideRun",options.wide.value)
        .put("noBallRun",options.noBall.value).put("freeHitEnabled",options.freeHit.value)
    return this
}

@Composable internal fun PitchEditor(options:PitchOptions){
    Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.surfaceContainerLow){
        Column(Modifier.padding(10.dp)){
            Text("Short pitch rules",style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.primary)
            listOf("Six is out" to options.six,"Add 1 for a wide" to options.wide,
                "Add 1 for a no-ball" to options.noBall,"Free hit after a no-ball" to options.freeHit).forEach{(label,option)->
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(option.value,role=Role.Switch,onValueChange={option.value=it}),
                    verticalAlignment=Alignment.CenterVertically){
                    Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                    Switch(checked=option.value,onCheckedChange=null)
                }
            }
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
    return listOf(if(flag("six_out","sixOut"))"Six is out" else "Six scores 6",
        "Wide "+bonus(flag("wide_run","wideRun")),"No-ball "+bonus(flag("no_ball_run","noBallRun")),
        if(flag("free_hit_enabled","freeHitEnabled"))"Free hit on" else "Free hit off").joinToString(" · ")
}

@Composable internal fun PitchSummary(row:JSONObject){
    val text=pitchSummary(row)?:return
    Text(text,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
}
