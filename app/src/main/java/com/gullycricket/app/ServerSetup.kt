package com.gullycricket.app

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

internal fun serverOrigin(context:Context):String =
    BuildConfig.API_URL.ifBlank{context.getSharedPreferences("server_v1",Context.MODE_PRIVATE).getString("origin","").orEmpty()}

internal fun validatedOrigin(input:String):String? {
    val raw=input.trim()
    if(!Regex("https://[A-Za-z0-9.-]+(:[0-9]{1,5})?/?").matches(raw))return null
    val url=raw.toHttpUrlOrNull()?:return null
    if(!url.isHttps || url.host.isBlank())return null
    return url.toString().removeSuffix("/")
}

@Composable internal fun ServerSetup(connected:()->Unit){
    val app=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    var address by rememberSaveable{mutableStateOf("")}
    var checking by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    val origin=validatedOrigin(address)
    Surface(Modifier.fillMaxSize()){
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(22.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp)){
            Text("Gully Cricket",style=MaterialTheme.typography.headlineMedium)
            Text("Connect to your server",style=MaterialTheme.typography.titleLarge)
            Text("For a private server, connect Tailscale first. Enter only your trusted HTTPS address. This installation will use it for sign-in and offline scoring.")
            OutlinedTextField(address,{address=it;error=null},enabled=!checking,singleLine=true,
                label={Text("Server address")},placeholder={Text("https://your-server.example")},
                modifier=Modifier.fillMaxWidth(),isError=address.isNotBlank() && origin==null)
            if(address.isNotBlank() && origin==null)Text("Use https:// and the hostname, without a path.",color=MaterialTheme.colorScheme.error)
            error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
            Button(enabled=origin!=null && !checking,modifier=Modifier.fillMaxWidth(),onClick={
                val selected=origin?:return@Button
                checking=true
                error=null
                scope.launch{
                    try{
                        withContext(Dispatchers.IO){
                            val client=OkHttpClient.Builder().callTimeout(15,TimeUnit.SECONDS)
                                .followRedirects(false).followSslRedirects(false).build()
                            val request=Request.Builder().url(selected+"/api/v1/public/matches?limit=1").build()
                            client.newCall(request).execute().use{response->
                                check(response.isSuccessful)
                                val source=requireNotNull(response.body).source()
                                check(!source.request(65537L))
                                JSONArray(source.readUtf8())
                            }
                            ensureActive()
                            check(app.getSharedPreferences("server_v1",Context.MODE_PRIVATE).edit().putString("origin",selected).commit())
                        }
                        connected()
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){error="Could not connect. Check Tailscale, the server address and HTTPS certificate, then retry."}
                    finally{checking=false}
                }
            }){Text(if(checking)"Checking connection…" else "Check and connect")}
        }
    }
}
