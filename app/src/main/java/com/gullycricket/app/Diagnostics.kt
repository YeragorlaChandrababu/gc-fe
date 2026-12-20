package com.gullycricket.app

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.time.Instant

internal enum class Area { SETUP, API, LOGIN, SCORES, LIVE, SYNC, MEDIA, ACCOUNT, ORGANIZATIONS, TOURNAMENTS, REFRESH, ACTION }
internal enum class Outcome { RESPONSE, DNS, TLS, TIMEOUT, NETWORK, INVALID, CONNECTED, CLOSED, BLOCKED, ACKNOWLEDGED, RETRY }

internal object Diagnostics:Interceptor {
    private val buffer=MutableStateFlow<List<String>>(emptyList())
    val entries=buffer.asStateFlow()
    private val uuid=Regex("[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-4[a-fA-F0-9]{3}-[89abAB][a-fA-F0-9]{3}-[a-fA-F0-9]{12}")
    fun record(area:Area,outcome:Outcome,status:Int?=null,requestId:String?=null,ms:Long?=null,method:String?=null,code:String?=null){
        val entry=buildString{
            append(Instant.now()).append(" ").append(area).append(" ").append(outcome)
            if(method in setOf("GET","POST","PUT","PATCH","DELETE"))append(" ").append(method)
            if(code!=null && code in com.gullycricket.app.data.knownFeedbackCodes)append(" ").append(code)
            if(status!=null)append(" HTTP ").append(status)
            if(ms!=null)append(" ").append(ms).append(" ms")
            if(requestId!=null && uuid.matches(requestId))append(" ").append(requestId)
        }
        buffer.update{listOf(entry)+it.take(99)}
    }
    fun failure(area:Area,t:Throwable){
        val causes=generateSequence(t){it.cause}.take(10).toList()
        record(area,when{
            causes.any{it is java.net.UnknownHostException}->Outcome.DNS
            causes.any{it is javax.net.ssl.SSLException}->Outcome.TLS
            causes.any{it is java.io.InterruptedIOException}->Outcome.TIMEOUT
            t is IOException->Outcome.NETWORK
            else->Outcome.INVALID
        })
    }
    fun clear(){buffer.value=emptyList()}
    override fun intercept(chain:Interceptor.Chain):Response{
        val request=chain.request()
        val parts=request.url.pathSegments
        val area=when{
            "auth" in parts->Area.LOGIN
            "photo" in parts || "photos" in parts->Area.MEDIA
            "matches" in parts->Area.SCORES
            "tournaments" in parts->Area.TOURNAMENTS
            "organizations" in parts->Area.ORGANIZATIONS
            "users" in parts || "sessions" in parts->Area.ACCOUNT
            else->Area.API
        }
        val start=System.nanoTime()
        try{
            val result=chain.proceed(request)
            record(area,Outcome.RESPONSE,result.code,result.header("X-Request-ID"),(System.nanoTime()-start)/1_000_000,request.method,result.header("X-Error-Code"))
            return result
        }catch(e:IOException){failure(area,e);throw e}
    }
}

@Composable internal fun DiagnosticsButton(){
    var open by remember{mutableStateOf(false)}
    IconButton(onClick={open=true}){Mark(R.drawable.gc_pulse,"Diagnostics")}
    if(!open)return
    val entries by Diagnostics.entries.collectAsState()
    val context=LocalContext.current
    val label="Gully Cricket "+BuildConfig.VERSION_NAME+" · Android "+android.os.Build.VERSION.SDK_INT+" API"
    var copied by remember{mutableStateOf(false)}
    AlertDialog(onDismissRequest={open=false},title={Text("Diagnostics")},text={
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text(label,style=MaterialTheme.typography.labelMedium)
            Text("Last 100 events in memory · UTC · newest first",style=MaterialTheme.typography.bodySmall)
            if(entries.isEmpty())Text("No events recorded.")
            LazyColumn(Modifier.heightIn(max=310.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                items(entries){entry->Text(entry,style=MaterialTheme.typography.bodySmall);HorizontalDivider()}
            }
            Actions{
                TextButton(enabled=entries.isNotEmpty(),onClick={
                    val clipboard=context.getSystemService(ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Diagnostics",label+"\n"+entries.joinToString("\n")))
                    copied=clipboard!=null
                }){Text(if(copied)"Copied" else "Copy")}
                TextButton(onClick={Diagnostics.clear();copied=false}){Text("Clear")}
            }
        }
    },confirmButton={TextButton(onClick={open=false}){Text("Done")}})
}
