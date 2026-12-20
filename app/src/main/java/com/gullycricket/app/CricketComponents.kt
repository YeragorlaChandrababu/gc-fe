package com.gullycricket.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable internal fun Mark(drawable:Int,description:String?=null,selected:Boolean=false){
    val scale by animateFloatAsState(if(selected)1.1f else 1f,tween(140),label="Selection")
    Icon(painterResource(drawable),description,Modifier.size(22.dp).graphicsLayer{scaleX=scale;scaleY=scale})
}

@Composable internal fun Heading(
    title:String,subtitle:String?=null,back:(()->Unit)?=null,
    enabled:Boolean=true,emblem:Int?=null,actions:@Composable RowScope.()->Unit={}
){
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
        if(back!=null)IconButton(onClick=back,enabled=enabled){
            Icon(Icons.AutoMirrored.Filled.ArrowBack,"Back")
        }else if(emblem!=null){
            Surface(shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.primaryContainer){
                Box(Modifier.size(40.dp),contentAlignment=Alignment.Center){Mark(emblem)}
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)){
            Text(title,style=MaterialTheme.typography.titleLarge)
            if(!subtitle.isNullOrBlank())Text(subtitle,style=MaterialTheme.typography.bodySmall,
                color=MaterialTheme.colorScheme.onSurfaceVariant)
        }

        actions()
    }
}

@Composable internal fun Options(label:String,enabled:Boolean,items:List<Pair<String,()->Unit>>){
    var expanded by remember{mutableStateOf(false)}
    Box{
        IconButton(onClick={expanded=true},enabled=enabled){Icon(Icons.Default.MoreVert,label)}
        DropdownMenu(expanded,onDismissRequest={expanded=false}){
            items.forEach{(title,action)->
                DropdownMenuItem(text={Text(title)},enabled=enabled,onClick={expanded=false;action()})
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun Actions(content:@Composable ()->Unit){
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp,Alignment.End),
        verticalArrangement=Arrangement.spacedBy(2.dp)){content()}
}

@Composable internal fun StatusTag(status:String){
    val colors=MaterialTheme.colorScheme
    val (bg,fg)=when(status.uppercase().replace(' ','_')){
        "IN_PROGRESS","LIVE","ACTIVE","REGISTRATION"->colors.primaryContainer to colors.onPrimaryContainer
        "FREE_HIT","PENDING","INNINGS_BREAK","AWAITING_RESULT_APPROVAL"->colors.tertiaryContainer to colors.onTertiaryContainer
        "CANCELLED","ABANDONED","BLOCKED","SUSPENDED"->colors.errorContainer to colors.onErrorContainer
        else->colors.secondaryContainer to colors.onSecondaryContainer
    }
    Surface(Modifier.widthIn(max=132.dp),color=bg,contentColor=fg,shape=MaterialTheme.shapes.small){
        Text(human(status),Modifier.padding(horizontal=9.dp,vertical=4.dp),style=MaterialTheme.typography.labelMedium)
    }
}

@Composable internal fun EmptyNotice(message:String,emblem:Int){
    Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceContainerLow){
        Column(Modifier.padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary){Mark(emblem)}
            Text(message,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable internal fun TeamLabel(name:String,alternate:Boolean=false){
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Surface(shape=CircleShape,color=if(alternate)MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer){
            Box(Modifier.size(32.dp),contentAlignment=Alignment.Center){
                Text(name.trim().take(1).uppercase(),style=MaterialTheme.typography.labelLarge,maxLines=1,overflow=TextOverflow.Clip)
            }
        }
        Text(name,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
    }
}

@Composable internal fun ScoreNumber(value:String,large:Boolean=false){
    AnimatedContent(value,transitionSpec={fadeIn(tween(140)) togetherWith fadeOut(tween(90))},label="Score change"){score->
        Text(score,style=if(large)MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
            color=if(large)LocalContentColor.current else MaterialTheme.colorScheme.primary)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun RefreshList(
    refreshing:Boolean, onRefresh:(()->Unit)?, modifier:Modifier=Modifier.fillMaxSize(),
    state:LazyListState=rememberLazyListState(),contentPadding:PaddingValues=PaddingValues(12.dp),
    verticalArrangement:Arrangement.Vertical=Arrangement.spacedBy(8.dp),
    content:LazyListScope.()->Unit
){
    var pulled by remember{mutableStateOf(false)}
    LaunchedEffect(pulled,refreshing){
        if(pulled && !refreshing){
            kotlinx.coroutines.delay(180)
            pulled=false
        }
    }
    val list:@Composable ()->Unit={
        LazyColumn(Modifier.fillMaxSize(),state=state,contentPadding=contentPadding,
            verticalArrangement=verticalArrangement,content=content)
    }
    if(onRefresh==null)Box(modifier){list()}
    else PullToRefreshBox(isRefreshing=pulled && refreshing,onRefresh={
        if(!refreshing){pulled=true;onRefresh()}
    },modifier=modifier){list()}
}
