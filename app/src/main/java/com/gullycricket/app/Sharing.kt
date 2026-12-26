package com.gullycricket.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private val levels=listOf("Private","Scores only","Names & stats")

@Composable internal fun SharingControl(level:Int,enabled:Boolean=true,defaults:Boolean=false,schedule:Boolean=false,save:(Int)->Unit){
    var open by remember{mutableStateOf(false)}
    val color=if(level==0)MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
    Row(Modifier.clickable(enabled=enabled,role=Role.Button,onClickLabel="Change match visibility"){open=true}
        .heightIn(min=48.dp).padding(horizontal=if(defaults)16.dp else 6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Canvas(Modifier.size(22.dp)){
            val w=size.width
            val stroke=2.dp.toPx()
            drawPath(Path().apply{
                moveTo(0f,w*.5f)
                cubicTo(.25f*w,.06f*w,.75f*w,.06f*w,w,.5f*w)
                cubicTo(.75f*w,.94f*w,.25f*w,.94f*w,0f,w*.5f)
            },color,style=Stroke(stroke))
            drawCircle(color,w*.14f)
            if(level==0)drawLine(color,Offset(.08f*w,.08f*w),Offset(.92f*w,.92f*w),stroke)
        }
        Column(if(defaults || schedule)Modifier.weight(1f) else Modifier){
            if(defaults || schedule)Text(if(defaults)"Match visibility" else "Publish match",style=MaterialTheme.typography.bodyLarge)
            Text((if(defaults)"Default · " else "")+levels[level],color=color,style=MaterialTheme.typography.labelLarge)
        }
    }
    if(open){
        var choice by remember(level){mutableIntStateOf(level)}
        AlertDialog(onDismissRequest={open=false},title={Text(if(defaults)"Default match visibility" else "Match visibility")},text={
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()){
                if(defaults)Text("For new club matches scheduled by this account across your clubs. Existing matches stay unchanged.")
                levels.forEachIndexed{i,title->
                    Row(Modifier.fillMaxWidth().selectable(choice==i,role=Role.RadioButton,onClick={choice=i}).padding(vertical=12.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        RadioButton(selected=choice==i,onClick=null)
                        Column{
                            Text(title,style=MaterialTheme.typography.titleSmall)
                            Text(when(i){
                                0->"Only club members can view this match."
                                1->"Public scores, teams and venue with anonymous player labels."
                                else->"Anyone can see player names, match figures and public career totals."
                            },style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if(choice==2)Text("Confirm you have permission from players and guardians where applicable.",color=MaterialTheme.colorScheme.primary)
            }
        },confirmButton={TextButton(enabled=choice!=level && enabled,onClick={open=false;save(choice)}){Text(if(defaults)"Save default" else "Apply")}},
            dismissButton={TextButton(onClick={open=false}){Text("Cancel")}})
    }
}
