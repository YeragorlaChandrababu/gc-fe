package com.gullycricket.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable internal fun ReviewQueue(vm:CricketViewModel,account:String,back:()->Unit){
    var offset by remember{mutableIntStateOf(0)}
    var rows by remember{mutableStateOf<List<JSONObject>>(emptyList())}
    var loaded by remember{mutableStateOf(false)}
    var refreshing by remember{mutableStateOf(false)}
    var reload by remember{mutableIntStateOf(0)}
    var selected by remember{mutableStateOf<JSONObject?>(null)}
    var sending by remember{mutableStateOf(false)}
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val scope=rememberCoroutineScope()
    val list=rememberLazyListState()
    val notices=remember{SnackbarHostState()}
    fun notice(message:String){
        notices.currentSnackbarData?.dismiss()
        scope.launch{notices.showSnackbar(message)}
    }
    LaunchedEffect(lifecycle,reload,offset){
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
            try{
            refreshing=true
            try{
                val page=vm.reviewRows(account,offset)
                rows=page
                loaded=true
                if(page.isEmpty() && offset>0)offset-=20
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                rows=emptyList()
                loaded=false
                notice(vm.reviewFailure(e))
            }finally{refreshing=false}
            awaitCancellation()
            }finally{
                if(!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)){
                    selected=null
                    rows=emptyList()
                    loaded=false
                }
            }
        }
    }
    fun move(to:Int){
        rows=emptyList()
        loaded=false
        offset=to
        scope.launch{list.scrollToItem(0)}
    }
    Box(Modifier.fillMaxSize().imePadding()){
        RefreshList(refreshing,if(sending)null else ({reload++}),state=list,
            contentPadding=PaddingValues(start=16.dp,end=16.dp,top=8.dp,bottom=80.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)){
            item{
                TextButton(onClick=back){Text("Privacy and safety")}
                Text("Pending reports",style=MaterialTheme.typography.titleLarge)
                Text("Oldest first · Only your assigned clubs",style=MaterialTheme.typography.bodySmall)
                if(!loaded && !refreshing)OutlinedButton(onClick={reload++}){Text("Retry")}
                if(loaded && rows.isEmpty())Text("No pending reports.")
            }
            items(rows.take(20),key={it.getString("id")}){row->
                Card(onClick={selected=row},enabled=!sending && !refreshing,modifier=Modifier.fillMaxWidth()){
                    Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                        Text(row.getString("club")+" · "+human(row.getString("kind")),style=MaterialTheme.typography.labelMedium)
                        Text(if(row.isNull("label"))"Record unavailable" else row.getString("label"),style=MaterialTheme.typography.titleMedium)
                        Text(human(row.getString("reason"))+" · "+activityTime(row.optString("created_at")),color=MaterialTheme.colorScheme.primary)
                    }
                }
            }
            item{
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    if(offset>0)TextButton(onClick={move(offset-20)},enabled=!refreshing && !sending){Text("Previous")}
                    if(rows.size>20 && offset<100000)TextButton(onClick={move(offset+20)},enabled=!refreshing && !sending){Text("Next")}
                }
            }
        }
        SnackbarHost(notices,Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
    }
    selected?.let{row->
        val ticket=row.getString("id")
        key(ticket){
            var image by remember{mutableStateOf<Pair<String,android.graphics.Bitmap>?>(null)}
            var loading by remember{mutableStateOf(false)}
            var confirm by remember{mutableStateOf<String?>(null)}
            var error by remember{mutableStateOf<String?>(null)}
            val actions=mapOf("DISMISSED" to "Dismiss report","ACTION_TAKEN" to "Mark action taken","REMOVED_PHOTO" to "Remove photo")
            val action=confirm
            AlertDialog(onDismissRequest={if(!sending)selected=null},
                title={Text(action?.let{actions.getValue(it)}?:"Review report")},
                text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Text(row.getString("club")+" · "+human(row.getString("kind")))
                    Text(if(row.isNull("label"))"Record unavailable" else row.getString("label"),style=MaterialTheme.typography.titleMedium)
                    Text("Reason · "+human(row.getString("reason")))
                    if(row.optBoolean("preview")){
                        val preview=image
                        if(preview!=null)Image(preview.second.asImageBitmap(),"Reported photo",Modifier.fillMaxWidth().heightIn(max=220.dp))
                        else if(action==null)OutlinedButton(enabled=!loading,onClick={
                            loading=true
                            scope.launch{
                                try{image=vm.reviewImage(account,ticket);error=null}
                                catch(e:CancellationException){throw e}
                                catch(e:Exception){error=vm.reviewFailure(e)}
                                finally{loading=false}
                            }
                        }){Text(if(loading)"Loading…" else "View reported photo")}
                    }else if(row.optString("reason")=="PHOTO")Text("Original photo unavailable. Ask the operator to investigate if needed.")
                    if(action==null){
                        actions.forEach{(code,label)->
                            if(code!="REMOVED_PHOTO" || image!=null)TextButton(onClick={confirm=code},enabled=!loading){Text(label)}
                        }
                    }else Text(when(action){
                        "REMOVED_PHOTO"->"Permanently remove the displayed photo and close this report?"
                        "ACTION_TAKEN"->"Confirm you already addressed the issue. This only closes the report."
                        else->"Close this report without changing the content?"
                    })
                    error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
                }},
                confirmButton={if(action!=null)Button(enabled=!sending,onClick={
                    sending=true
                    scope.launch{
                        try{
                            vm.reviewDecision(account,ticket,action,image?.first)
                            selected=null
                            rows=rows.filterNot{it.getString("id")==ticket}
                            reload++
                            notice("Report closed.")
                        }catch(e:CancellationException){throw e}
                        catch(e:Exception){error=vm.reviewFailure(e);confirm=null;image=null}
                        finally{sending=false}
                    }
                }){Text(if(sending)"Saving…" else "Confirm")}},
                dismissButton={TextButton(enabled=!sending,onClick={if(action==null)selected=null else confirm=null}){Text(if(action==null)"Close" else "Cancel")}})
        }
    }
}
