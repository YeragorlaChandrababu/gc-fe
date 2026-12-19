package com.gullycricket.app.data

import android.content.Context
import com.gullycricket.app.Diagnostics
import com.gullycricket.app.Area
import com.gullycricket.app.Outcome
import com.gullycricket.app.serverOrigin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MultipartBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.Response
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.json.JSONArray
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiError(val status:Int):IOException("Server response $status")
class AccountChanged:IOException("Active account changed")
class ServerNotConfigured:IOException("Configure the HTTPS server address in the build.")
class ApiClient(private val origin:String,private val sessions:SessionStorage) {
    companion object {
        @Volatile private var instance:ApiClient?=null
        fun shared(context:Context):ApiClient=instance?:synchronized(this){
            instance?:ApiClient(serverOrigin(context),SessionStore(context.applicationContext,serverOrigin(context))).also{instance=it}
        }
    }
    private val lock=Mutex()
    private val http=OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS)
        .addInterceptor(Diagnostics).callTimeout(30,TimeUnit.SECONDS).retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    private val jsonType="application/json".toMediaType()
    private fun request(path:String,method:String="GET",body:JSONObject?=null,access:String?=null):String {
        if(origin.isBlank())throw ServerNotConfigured()
        val base=origin.toHttpUrl()
        require(base.isHttps && base.username.isEmpty() && base.password.isEmpty() && base.encodedPath=="/" && base.query==null && base.fragment==null)
        require(path.startsWith("/api/v1/"))
        val url=requireNotNull(base.resolve(path))
        require(url.host==base.host && url.port==base.port && url.isHttps)
        val builder=Request.Builder().url(url).header("Accept","application/json")
        access?.let{builder.header("Authorization","Bearer $it")}
        val payload=body?.toString()?.toRequestBody(jsonType) ?: if(method=="POST" || method=="PUT")"{}".toRequestBody(jsonType) else null
        http.newCall(builder.method(method,payload).build()).execute().use{r->
            if(!r.isSuccessful)throw ApiError(r.code)
            return r.body?.string().orEmpty()
        }
    }
    private fun tokens(text:String):Tokens {
        val json=JSONObject(text)
        return Tokens(json.getString("accessToken"),json.getString("refreshToken"))
    }
    suspend fun login(identifier:String,password:String)=withContext(Dispatchers.IO){lock.withLock{
        val result=tokens(request("/api/v1/auth/login","POST",JSONObject().put("identifier",identifier).put("password",password).put("deviceLabel","Android")))
        try{sessions.write(result.copy(marker=java.util.UUID.randomUUID().toString()))}catch(e:Exception){sessions.clear();throw e}
    }}
    suspend fun publicGet(path:String):String=withContext(Dispatchers.IO){request("/api/v1/public/"+path)}
    suspend fun authAction(action:String,body:JSONObject)=withContext(Dispatchers.IO){request("/api/v1/auth/"+action,"POST",body)}
    private fun authorizedLocked(path:String,method:String="GET",body:JSONObject?=null):String {
        val current=sessions.read()?:throw ApiError(401)
        return try{request("/api/v1/"+path,method,body,current.access)}catch(e:ApiError){
            if(e.status!=401)throw e
            // Refresh rotates tokens; never retry a refresh whose response may have been lost.
            val fresh=try{tokens(request("/api/v1/auth/refresh","POST",JSONObject().put("token",current.refresh)))}
                catch(error:Exception){sessions.clear();throw ApiError(401)}
            try{sessions.write(fresh.copy(profile=current.profile,verifiedAt=current.verifiedAt,marker=current.marker))}catch(error:Exception){sessions.clear();throw error}
            request("/api/v1/"+path,method,body,fresh.access)
        }
    }
    suspend fun authorized(path:String,method:String="GET",body:JSONObject?=null):String=withContext(Dispatchers.IO){lock.withLock{authorizedLocked(path,method,body)}}
    suspend fun forAccount(account:String,path:String,method:String="GET",body:JSONObject?=null):String=withContext(Dispatchers.IO){lock.withLock{
        // Check identity and issue the command under the same session mutex.
        if(JSONObject(authorizedLocked("users/me/profile")).getString("id")!=account)throw AccountChanged()
        authorizedLocked(path,method,body)
    }}
    suspend fun profile():JSONObject=withContext(Dispatchers.IO){lock.withLock{
        val profile=JSONObject(authorizedLocked("users/me/profile"))
        val current=sessions.read()?:throw ApiError(401)
        sessions.write(current.copy(profile=profile.toString(),verifiedAt=System.currentTimeMillis(),marker=current.marker.ifBlank{java.util.UUID.randomUUID().toString()}))
        profile
    }}
    suspend fun sessionMarker():String?=withContext(Dispatchers.IO){lock.withLock{sessions.read()?.marker?.takeIf{it.isNotBlank()}}}
    suspend fun cachedProfile():JSONObject?=withContext(Dispatchers.IO){lock.withLock{
        val current=sessions.read()?:return@withLock null
        val age=System.currentTimeMillis()-current.verifiedAt
        if(age !in 0L..86400000L)null else current.profile?.let{JSONObject(it)}
    }}
    fun scoreStream(account:String,org:String,match:String):Flow<JSONObject> = flow {
        val request=withContext(Dispatchers.IO){lock.withLock{
            if(JSONObject(authorizedLocked("users/me/profile")).getString("id")!=account)throw AccountChanged()
            val current=sessions.read()?:throw ApiError(401)
            val base=origin.toHttpUrl()
            require(base.isHttps && base.username.isEmpty() && base.password.isEmpty())
            val url=requireNotNull(base.resolve("/ws/scores/"+java.util.UUID.fromString(org)+"/"+java.util.UUID.fromString(match)))
            Request.Builder().url(url).header("Authorization","Bearer "+current.access).build()
        }}
        emitAll(callbackFlow {
            val socket=http.newWebSocket(request,object:WebSocketListener(){
                override fun onOpen(webSocket:WebSocket,response:Response){Diagnostics.record(Area.LIVE,Outcome.CONNECTED,response.code,response.header("X-Request-ID"))}
                override fun onMessage(webSocket:WebSocket,text:String){
                    try {
                        val message=JSONObject(text)
                        if(message.optString("type")=="scorecard"){
                            val card=message.getJSONObject("scorecard")
                            if(card.getString("matchId")==match)trySend(card)
                        }
                    }catch(e:Exception){close(IOException("Invalid score update"));webSocket.cancel()}
                }
                override fun onClosing(webSocket:WebSocket,code:Int,reason:String){webSocket.close(code,null);close()}
                override fun onClosed(webSocket:WebSocket,code:Int,reason:String){Diagnostics.record(Area.LIVE,Outcome.CLOSED);close()}
                override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){if(response==null)Diagnostics.failure(Area.LIVE,t) else Diagnostics.record(Area.LIVE,Outcome.RESPONSE,response.code,response.header("X-Request-ID"));close(response?.let{ApiError(it.code)}?:IOException("Live connection interrupted",t))}
            })
            awaitClose{socket.cancel()}
        })
    }
    suspend fun photo(account:String,path:String,method:String="GET",bytes:ByteArray?=null,mime:String?=null):ByteArray?=withContext(Dispatchers.IO){lock.withLock{
        require(path=="users/me/photo" || path.matches(Regex("organizations/[0-9a-f-]{36}/photos/(PLAYER|TEAM|VENUE)/[0-9a-f-]{36}")))
        require(method in setOf("GET","PUT","DELETE"))
        if(JSONObject(authorizedLocked("users/me/profile")).getString("id")!=account)throw AccountChanged()
        val token=sessions.read()?.access?:throw ApiError(401)
        val base=origin.toHttpUrl()
        require(base.isHttps && base.username.isEmpty() && base.password.isEmpty())
        val url=requireNotNull(base.resolve("/api/v1/"+path))
        val payload=if(method=="PUT"){
            require(bytes!=null && bytes.size in 1..5*1024*1024 && mime in setOf("image/jpeg","image/png"))
            MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file",if(mime=="image/png")"photo.png" else "photo.jpg",bytes.toRequestBody(requireNotNull(mime).toMediaType())).build()
        }else null
        val req=Request.Builder().url(url).header("Authorization","Bearer "+token).method(method,payload).build()
        http.newCall(req).execute().use{r->
            if(method=="GET" && r.code==404)return@withLock null
            if(!r.isSuccessful)throw ApiError(r.code)
            if(method!="GET")return@withLock null
            val body=requireNotNull(r.body)
            require(body.contentType()?.toString()?.startsWith("image/jpeg")==true)
            val source=body.source()
            val buffer=okio.Buffer()
            val max=2L*1024*1024
            while(buffer.size<=max){
                val count=source.read(buffer,minOf(8192L,max+1-buffer.size))
                if(count==-1L)break
            }
            require(buffer.size in 1..max)
            buffer.readByteArray()
        }
    }}
    suspend fun hasSession():Boolean=withContext(Dispatchers.IO){lock.withLock{sessions.read()!=null}}
    suspend fun logout():Boolean=withContext(Dispatchers.IO){lock.withLock{
        val current=sessions.read()
        var revoked=false
        try{if(current!=null){request("/api/v1/auth/logout","POST",access=current.access);revoked=true}}
        catch(_:IOException){}finally{sessions.clear()}
        revoked
    }}
}
data class PublicMatch(val id:String,val home:String,val away:String,val venue:String,val status:String,val format:String,val scheduledStart:String)
fun parseMatches(raw:String):List<PublicMatch> {
    val array=JSONArray(raw)
    return (0 until array.length()).map{ i->
        val o=array.getJSONObject(i)
        PublicMatch(o.getString("id"),o.getString("home"),o.getString("away"),o.getString("venue"),o.getString("status"),o.getString("format"),o.getString("scheduledStart"))
    }
}
