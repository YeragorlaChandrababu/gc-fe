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
import org.json.JSONException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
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

private class ServerSetupFailure(val reason: String) : Exception()

private fun setupError(error: Exception): String {
    if (!BuildConfig.DEBUG) return "Couldn’t connect. Check the address and your connection."
    if (error is ServerSetupFailure) return error.reason
    val causes = generateSequence<Throwable>(error) { it.cause }.take(12).toList()
    return when {
        causes.any { it is UnknownHostException } ->
            "DNS: The app could not resolve the server name. Check Tailscale DNS and app-based split tunneling."
        causes.any { it is SSLException } ->
            "HTTPS: The app could not establish a trusted connection. Check the server name and certificate."
        causes.any { it is InterruptedIOException } ->
            "Timeout: The app did not get a response in time. Check Tailscale and retry."
        causes.any { it is ConnectException } ->
            "Connection: The app could not reach the server. Make sure this app can use Tailscale."
        causes.any { it is IOException } ->
            "Network: The response could not be read. Check Tailscale and retry."
        else -> "Setup could not be completed. Close and reopen the app, then retry."
    }
}

@Composable internal fun ServerSetup(connected:()->Unit){
    val app=LocalContext.current.applicationContext
    val scope=rememberCoroutineScope()
    var address by rememberSaveable{mutableStateOf("")}
    var checking by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    val scroll=rememberScrollState()
    val snack=remember{SnackbarHostState()}
    LaunchedEffect(error){
        val message=error?:return@LaunchedEffect
        snack.showSnackbar(message,withDismissAction=true,duration=SnackbarDuration.Long)
        error=null
    }
    val origin=validatedOrigin(address)
    Scaffold(modifier=Modifier.imePadding(),snackbarHost={SnackbarHost(snack)}){insets->
        Column(Modifier.fillMaxSize().padding(insets).verticalScroll(scroll).padding(22.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp)){
            Text("Gully Cricket",style=MaterialTheme.typography.headlineMedium)
            Text("Connect to your server",style=MaterialTheme.typography.titleLarge)
            Text("For a private server, connect Tailscale first. Enter only your trusted HTTPS address. This installation will use it for sign-in and offline scoring.")
            OutlinedTextField(address,{address=it;error=null},enabled=!checking,singleLine=true,
                label={Text("Server address")},placeholder={Text("https://your-server.example")},
                modifier=Modifier.fillMaxWidth(),isError=address.isNotBlank() && origin==null)
            if(address.isNotBlank() && origin==null)Text("Use https:// and the hostname, without a path.",color=MaterialTheme.colorScheme.error)
            Button(enabled=origin!=null && !checking,modifier=Modifier.fillMaxWidth(),onClick={
                val selected=origin?:return@Button
                focus.clearFocus()
                checking=true
                error=null
                scope.launch{
                    try{
                        withContext(Dispatchers.IO){
                            val client=OkHttpClient.Builder().callTimeout(15,TimeUnit.SECONDS)
                                .followRedirects(false).followSslRedirects(false).build()
                            val request=Request.Builder().url(selected+"/api/v1/public/matches?limit=1").build()
                            client.newCall(request).execute().use{response->
                                if (!response.isSuccessful) {
                                    throw ServerSetupFailure("HTTP ${response.code}: The server did not return the public matches list.")
                                }
                                val source = response.body?.source()
                                    ?: throw ServerSetupFailure("Response: The server returned no content.")
                                if (source.request(65537L)) {
                                    throw ServerSetupFailure("Response: The public matches list exceeded the setup size limit.")
                                }
                                val body = source.readUtf8()
                                try {
                                    JSONArray(body)
                                } catch (_: JSONException) {
                                    throw ServerSetupFailure("Response: Expected a JSON list of public matches.")
                                }
                            }
                            ensureActive()
                            if (!app.getSharedPreferences("server_v1", Context.MODE_PRIVATE)
                                    .edit().putString("origin", selected).commit()) {
                                throw ServerSetupFailure("Storage: The app reached the server but could not save its address.")
                            }
                        }
                        Diagnostics.record(Area.SETUP,Outcome.CONNECTED)
                        connected()
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){Diagnostics.failure(Area.SETUP,e);error=setupError(e)}
                    finally{checking=false}
                }
            }){Text(if(checking)"Checking connection…" else "Check and connect")}
            if(BuildConfig.DEBUG)DiagnosticsButton()
        }
    }
}
