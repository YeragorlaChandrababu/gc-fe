package com.gullycricket.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONObject

@Composable internal fun DirectoryPhoto(vm:CricketViewModel,account:String,org:String,type:String,row:JSONObject,name:String){
    val id=if(type=="PLAYER" && row.has("player_id"))row.getString("player_id") else row.getString("id")
    val path="organizations/$org/photos/$type/$id"
    val version=if(!row.has("photo_version"))"legacy" else if(row.isNull("photo_version"))"" else row.optString("photo_version")
    key(account,path,version){
        val image by produceState<android.graphics.Bitmap?>(null,row){
            if(version.isNotEmpty())value=vm.thumbnail(account,path,version)
        }
        Surface(onClick={vm.openPhoto(type,id,name)},shape=MaterialTheme.shapes.medium,
            modifier=Modifier.size(52.dp),color=MaterialTheme.colorScheme.primaryContainer){
            Box(contentAlignment=Alignment.Center){
                val bitmap=image
                if(bitmap!=null)Image(bitmap.asImageBitmap(),"Photo of $name",Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                else Text(name.split(" ").filter{it.isNotBlank()}.take(2).joinToString(""){it.take(1)}.uppercase(),style=MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable internal fun SchedulePicker(label:String,value:String,seed:String="",change:(String)->Unit){
    val context=LocalContext.current
    val pattern=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm",Locale.ROOT)
    val selected=runCatching{LocalDateTime.parse(value,pattern)}.getOrNull()
    val initial=selected?:runCatching{LocalDateTime.parse(seed,pattern).plusHours(2)}.getOrNull()?:LocalDateTime.now().plusMinutes(30)
    val clock24=android.text.format.DateFormat.is24HourFormat(context)
    fun time(day:LocalDateTime){
        android.app.TimePickerDialog(context,{_,hour,minute->
            change(day.withHour(hour).withMinute(minute).format(pattern))
        },day.hour,day.minute,clock24).show()
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
        Text(label,style=MaterialTheme.typography.labelLarge)
        OutlinedButton(onClick={
            android.app.DatePickerDialog(context,{_,year,month,day->
                time(java.time.LocalDate.of(year,month+1,day).atTime(initial.toLocalTime()))
            },initial.year,initial.monthValue-1,initial.dayOfMonth).show()
        },modifier=Modifier.weight(1.45f),contentPadding=PaddingValues(4.dp)){
            Text(selected?.format(DateTimeFormatter.ofPattern("d MMM yyyy"))?:"Date")
        }
        OutlinedButton(onClick={time(initial)},enabled=selected!=null,modifier=Modifier.weight(1f),contentPadding=PaddingValues(4.dp)){
            Text(selected?.format(DateTimeFormatter.ofPattern(if(clock24)"HH:mm" else "h:mm a"))?:"Time")
        }
    }
}

@Composable internal fun DirectoryFilter(items:List<JSONObject>,field:String,selected:String,onSelect:(String)->Unit){
    val options=items.map{it.optString(field)}.filter{it.isNotBlank()}.distinct()
    if(options.size<2 && selected.isEmpty())return
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text(if(selected.isEmpty())"All · "+items.size else human(selected)+" · "+items.count{it.optString(field)==selected},
            Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
        var open by remember{mutableStateOf(false)}
        Box{
            TextButton(onClick={open=true}){Text("Filter ▾")}
            DropdownMenu(open,{open=false}){
                (listOf("")+options).forEach{key->
                    DropdownMenuItem(text={Text(if(key.isEmpty())"All" else human(key))},onClick={onSelect(key);open=false})
                }
            }
        }
    }
}
