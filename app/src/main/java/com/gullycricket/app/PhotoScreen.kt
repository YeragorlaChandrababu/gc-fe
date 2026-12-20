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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import android.graphics.BitmapFactory

data class PhotoPanel(val account:String,val path:String,val title:String,val bytes:ByteArray?,val canEdit:Boolean,val loading:Boolean=false,val failed:Boolean=false)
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
        if(photo.loading)LinearProgressIndicator(Modifier.fillMaxWidth())
        else if(photo.failed){
            Text("Couldn’t load the venue photo.")
            OutlinedButton(onClick=vm::retryVenuePhoto,enabled=!s.busy){Text("Retry")}
            if(photo.canEdit)Text("Uploading a new photo will replace any existing one.",style=MaterialTheme.typography.bodySmall)
        }
        else if(image!=null)Image(image,"Private cricket photo",modifier=Modifier.fillMaxWidth().heightIn(max=320.dp),contentScale=ContentScale.Fit)
        else EmptyNotice("No photo yet.",R.drawable.gc_camera)
        Text("Private photo · Automatically resized before upload",style=MaterialTheme.typography.bodySmall)
        if(photo.canEdit && !photo.loading){
            Actions{Button(onClick={pick.launch("image/*")},enabled=!s.busy){Text(if(image==null)"Choose photo" else "Replace photo")}
            if(image!=null)OutlinedButton(onClick={remove=true},enabled=!s.busy){Text("Remove photo")}
            }
        }
    }
    if(remove)AlertDialog(onDismissRequest={remove=false},title={Text("Remove photo?")},text={Text("This removes the stored photo from the server.")},confirmButton={Button(onClick={vm.removePhoto();remove=false},enabled=!s.busy){Text("Remove")}},dismissButton={TextButton(onClick={remove=false}){Text("Cancel")}})
}
