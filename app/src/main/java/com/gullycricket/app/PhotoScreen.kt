package com.gullycricket.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import android.graphics.BitmapFactory

internal fun photoInitials(name:String)=name.trim().split(Regex("\\s+")).filter{it.isNotBlank()}
    .take(2).joinToString(""){it.take(1)}.uppercase().ifBlank{"?"}

data class PhotoPanel(val account:String,val path:String,val title:String,val bytes:ByteArray?,val canEdit:Boolean,val loading:Boolean=false,val failed:Boolean=false,val name:String=title,val expected:Boolean=false,val revision:Long=-1)
@Composable internal fun PhotoScreen(vm:CricketViewModel,s:CricketState){
    val photo=s.photo?:return
    var remove by remember(photo.path){mutableStateOf(false)}
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->if(uri!=null)vm.uploadPhoto(uri)}
    val image=remember(photo.bytes){photo.bytes?.let{bytes->
        val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        if(bounds.outWidth in 1..1024 && bounds.outHeight in 1..1024)
            BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.asImageBitmap() else null
    }}
    BackHandler(enabled=!s.busy){vm.closePhoto()}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Spacer(Modifier.height(12.dp))
        Surface(modifier=Modifier.align(Alignment.CenterHorizontally).size(128.dp),shape=CircleShape,color=MaterialTheme.colorScheme.primaryContainer){
            Box(contentAlignment=Alignment.Center){
                if(image!=null)Image(image,"Photo of "+photo.name,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                else Text(photoInitials(photo.name),style=MaterialTheme.typography.displaySmall)
                if(photo.loading)CircularProgressIndicator(Modifier.fillMaxSize(),strokeWidth=2.dp)
            }
        }
        Text(photo.name,Modifier.align(Alignment.CenterHorizontally),style=MaterialTheme.typography.titleLarge)
        if(!photo.loading){
            val retry=photo.failed || (photo.bytes!=null && image==null)
            Text(when{
                retry->"Preview unavailable"
                image==null->"Initials are shown until a photo is added."
                else->"Private photo"
            },Modifier.align(Alignment.CenterHorizontally),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            if(retry)TextButton(onClick=vm::retryPhoto,enabled=!s.busy,modifier=Modifier.align(Alignment.CenterHorizontally)){Text("Retry")}
        }
        val draft=s.drafts.firstOrNull{if(photo.path=="users/me/photo")it.kind=="portrait" else it.kind=="photo" && it.target==photo.path.substringAfterLast("/")}
        if(draft!=null)Text(if(draft.problem.isBlank())"Photo change waiting to sync" else "Check saved changes before trying again.",color=MaterialTheme.colorScheme.tertiary)
        if(draft?.kind=="portrait"){
            if(draft.problem.isEmpty())TextButton(onClick={vm.syncClubs()},enabled=!s.busy){Text("Sync now")}
            else {
                Text(draft.problem,color=MaterialTheme.colorScheme.error)
                TextButton(onClick={vm.syncClubs(draft.id)},enabled=!s.busy){Text("Discard local change and reload")}
            }
        }
        if(photo.canEdit && !photo.loading && draft==null){
            Actions{Button(onClick={pick.launch("image/*")},enabled=!s.busy){Text(if(image==null && !photo.failed)"Choose photo" else "Replace photo")}
            if(image!=null)OutlinedButton(onClick={remove=true},enabled=!s.busy){Text("Remove photo")}
            }
        }
    }
    if(remove)AlertDialog(onDismissRequest={remove=false},title={Text("Remove photo?")},text={Text("The photo will be removed when the change syncs.")},confirmButton={Button(onClick={vm.removePhoto();remove=false},enabled=!s.busy){Text("Remove")}},dismissButton={TextButton(onClick={remove=false}){Text("Cancel")}})
}
