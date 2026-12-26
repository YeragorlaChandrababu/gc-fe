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
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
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

private val feedback = mapOf(
    "SYNC_CONFLICT" to "Scoring authorization or the match revision changed. Review pending deliveries.",
    "SCORING_STATE_CONFLICT" to "The match changed. Check the scorecard before retrying.",
    "SCORING_PERMISSION_REQUIRED" to "Check your scorer assignment and sign-in session.",
    "MATCH_NOT_FOUND" to "This match is unavailable. Check your organization membership.",
    "INVALID_BATCH" to "The delivery batch is invalid. Review the scoring journal.",
    "HANDOVER_REASON_REQUIRED" to "Enter a reason for changing the scoring device (up to 500 characters).",
    "INSUFFICIENT_BOWLING_CAPACITY" to "Adjust the bowler limit or lineup to cover all overs.",
    "INVALID_CREDENTIALS" to "Check your username or email and password. Verify your email before signing in.",
    "INVALID_SESSION" to "Your session expired. Sign in again.",
    "INVALID_TOKEN" to "This code is invalid or expired. Request a new one.",
    "RATE_LIMITED" to "Too many attempts. Wait a few minutes and try again.",
    "INVALID_CURRENT_PASSWORD" to "Check your current password and try again.",
    "INVALID_IMAGE" to "Choose a supported image and try again.",
    "INVALID_REQUEST" to "Check the details and try again.",
    "INVALID_TOURNAMENT_REQUEST" to "Check the tournament details and try again.",
    "INVALID_STATISTICS_FILTER" to "Check your statistics filters.",
    "RESOURCE_NOT_FOUND" to "This item is no longer available. Refresh the list.",
    "TOURNAMENT_RESOURCE_NOT_FOUND" to "This tournament item is unavailable. Refresh the tournament.",
    "INSUFFICIENT_PERMISSION" to "You do not have permission for this action.",
    "TOURNAMENT_PERMISSION_REQUIRED" to "You need tournament management permission for this action.",
    "STATE_CONFLICT" to "This action conflicts with the current state. Refresh and review the details.",
    "AWARD_STATE_CONFLICT" to "Refresh the awards and check the current selection.",
    "TOURNAMENT_STATE_CONFLICT" to "Refresh the tournament and check its current status.",
    "PAYLOAD_TOO_LARGE" to "The upload is too large. Choose a smaller file.",
    "UNSUPPORTED_FORMAT" to "This format is unsupported.",
    "SERVER_ERROR" to "The server could not complete the request. Try again later.",
    "REQUEST_FAILED" to "The request could not be completed."
)

internal val knownFeedbackCodes = feedback.keys

class ApiError(val status:Int, val code:String?=null):IOException("Server response $status") {
    fun userMessage():String = when(code) {
        "INVALID_CREDENTIALS" -> "Check your sign-in details and verify your email."
        "SYNC_CONFLICT","SCORING_STATE_CONFLICT" -> "The score changed. Review pending deliveries."
        "INVALID_BATCH" -> "Check your pending deliveries."
        "INVALID_TOKEN","INVALID_CURRENT_PASSWORD","INVALID_IMAGE","INSUFFICIENT_BOWLING_CAPACITY",
        "HANDOVER_REASON_REQUIRED","RATE_LIMITED","INVALID_SESSION" -> feedbackText()
        else -> when(status) {
            400,422 -> "Check the details and try again."
            401 -> "Sign in again to continue."
            403 -> "You don’t have permission to do that."
            404 -> "This item is unavailable."
            409 -> "Something changed. Refresh and try again."
            413 -> "Choose a smaller file."
            415 -> "Choose a supported file format."
            429 -> "Please wait a few minutes and try again."
            else -> "Something went wrong. Try again later."
        }
    }

    fun feedbackText():String = feedback[code] ?: when(status) {
        400,422 -> "Check the submitted details or verification code."
        401 -> "Sign in again to continue."
        403 -> "You do not have permission for this action."
        404 -> "This item is no longer available."
        409 -> "The server state changed. Refresh before trying again."
        413 -> "The file is too large. Choose a smaller one."
        415 -> "Choose a supported file format."
        429 -> "Too many attempts. Wait a few minutes and try again."
        in 500..599 -> "Server error ($status). Check the latest data before retrying."
        else -> "Request failed (HTTP $status)."
    }
}

internal fun Response.apiFailure():ApiError {
    val code = header("X-Error-Code") ?: try {
        JSONObject(peekBody(8192L).string()).optString("code")
    } catch (_:Exception) { null }
    return ApiError(this.code,code?.takeIf { it in feedback })
}
internal fun invalidRefresh(error:Exception)=error is ApiError && error.status==401 && error.code=="INVALID_SESSION"

class PhotoUnavailable:IllegalStateException("Photo service unavailable")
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
    suspend fun publicPage(path:String,prior:PublicPage?):PublicPage=withContext(Dispatchers.IO){
        require(prior==null || (prior.origin==origin && prior.path==path))
        val base=origin.toHttpUrl()
        require(base.isHttps && base.username.isEmpty() && base.password.isEmpty() && base.encodedPath=="/" && base.query==null && base.fragment==null)
        val url=requireNotNull(base.resolve("/api/v1/public/"+path))
        require(url.host==base.host && url.port==base.port && url.isHttps && url.encodedPath.startsWith("/api/v1/public/"))
        val builder=Request.Builder().url(url).header("Accept","application/json")
        prior?.etag?.let{builder.header("If-None-Match",it)}
        http.newCall(builder.build()).execute().use { response ->
            if(response.code==304 && prior?.etag!=null)return@withContext prior.copy(savedAt=System.currentTimeMillis())
            if(!response.isSuccessful)throw response.apiFailure()
            PublicPage(origin,path,response.body?.string().orEmpty(),response.header("ETag"),System.currentTimeMillis())
        }
    }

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
            if(!r.isSuccessful)throw r.apiFailure()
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
    private fun authorizedLocked(path:String,method:String="GET",body:JSONObject?=null):String =
        withAccess { access->request("/api/v1/"+path,method,body,access) }

    private fun <T> withAccess(send:(String)->T):T {
        val current=sessions.read()?:throw ApiError(401)
        return try{send(current.access)}catch(e:ApiError){
            if(e.status!=401)throw e
            // Never loop on rotation. Only a confirmed rejection invalidates local credentials.
            val fresh=try{tokens(request("/api/v1/auth/refresh","POST",JSONObject().put("token",current.refresh)))}
                catch(error:Exception){
                    if(!invalidRefresh(error))throw error
                    sessions.clear()
                    throw ApiError(401,"INVALID_SESSION")
                }
            try{sessions.write(fresh.copy(profile=current.profile,verifiedAt=current.verifiedAt,marker=current.marker))}catch(error:Exception){sessions.clear();throw error}
            send(fresh.access)
        }
    }
    suspend fun clubRead(account:String,path:String):String=withContext(Dispatchers.IO){lock.withLock{
        if(sessions.read()?.profile?.let{JSONObject(it).optString("id")}!=account)throw AccountChanged()
        authorizedLocked(path)
    }}
    suspend fun authorized(path:String,method:String="GET",body:JSONObject?=null):String=withContext(Dispatchers.IO){lock.withLock{authorizedLocked(path,method,body)}}
    // The profile is bound to this login, retained on token rotation and cleared on logout.
    // Keep the identity check and request inside the same lock. The server authorizes every call.
    private fun accountLocked():String{
        val session=sessions.read()?:throw ApiError(401)
        val known=session.profile?.let{JSONObject(it).optString("id")}
        return known?.takeIf{it.isNotBlank()} ?: JSONObject(authorizedLocked("users/me/profile")).getString("id")
    }
    suspend fun currentAccount():String?=withContext(Dispatchers.IO){
        lock.withLock{if(sessions.read()==null)null else accountLocked()}
    }
    suspend fun forAccount(account:String,path:String,method:String="GET",body:JSONObject?=null):String=withContext(Dispatchers.IO){lock.withLock{
        // Check identity and issue the command under the same session mutex.
        if(accountLocked()!=account)throw AccountChanged()
        authorizedLocked(path,method,body)
    }}
    suspend fun updateSharing(account:String,level:Int):JSONObject=withContext(Dispatchers.IO){lock.withLock{
        if(accountLocked()!=account)throw AccountChanged()
        val profile=JSONObject(authorizedLocked("users/me/profile?sharing=true","PUT",JSONObject().put("level",level)))
        if(profile.getString("id")!=account)throw AccountChanged()
        check(profile.getInt("matchSharingDefault")==level)
        val current=sessions.read()?:throw AccountChanged()
        sessions.write(current.copy(profile=profile.toString()))
        profile
    }}
    suspend fun profile():JSONObject=withContext(Dispatchers.IO){lock.withLock{
        val profile=JSONObject(authorizedLocked("users/me/profile"))
        val current=sessions.read()?:throw ApiError(401)
        sessions.write(current.copy(profile=profile.toString(),verifiedAt=System.currentTimeMillis(),marker=current.marker.ifBlank{java.util.UUID.randomUUID().toString()}))
        profile
    }}
    // SessionStore synchronizes reads and writes. The marker survives token rotation.
    // Local ball entry must not wait for a network call holding the API mutex.
    suspend fun sessionMarker():String?=withContext(Dispatchers.IO){sessions.read()?.marker?.takeIf{it.isNotBlank()}}
    private fun portraitKey(tokens:Tokens):String {
        val rev=tokens.profile?.let{JSONObject(it).optLong("portraitRevision",-1)}?:-1
        return if(rev<0)tokens.marker else tokens.marker+":"+rev
    }
    suspend fun changePortrait(account:String,request:JSONObject,bytes:ByteArray?):String=withContext(Dispatchers.IO){lock.withLock{
        val session=sessions.read()?:throw AccountChanged()
        val profile=JSONObject(session.profile?:throw AccountChanged())
        if(profile.getString("id")!=account || request.getString("account")!=account)throw AccountChanged()
        if(bytes!=null)request.put("image",android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP))
        val reply=authorizedLocked("users/me/photo/changes","POST",request)
        val receipt=JSONObject(reply)
        check(receipt.getString("id")==account)
        val current=sessions.read()?:throw AccountChanged()
        profile.put("portraitRevision",receipt.getLong("revision")).put("hasPhoto",bytes!=null)
        sessions.write(current.copy(profile=profile.toString()))
        rememberPhoto(bytes)
        reply
    }}
    suspend fun portraitRevision(id:String):Long=withContext(Dispatchers.IO){
        val metadata=sessions.read()?.profile?.let{JSONObject(it)}
        if(metadata?.optString("id")==id)metadata.optLong("portraitRevision",-1) else -1L
    }
    suspend fun cachedPortrait(id:String):ByteArray?=withContext(Dispatchers.IO){
        val current=sessions.read()?:return@withContext null
        if(current.profile?.let{JSONObject(it).optString("id")}!=id)return@withContext null
        sessions.portrait(portraitKey(current))
    }
    private fun rememberPhoto(bytes:ByteArray?):ByteArray? {
        try{sessions.read()?.let{sessions.savePortrait(portraitKey(it),bytes)}}
        catch(e:Exception){Diagnostics.failure(Area.MEDIA,e)}
        return bytes
    }
    suspend fun cachedProfile():JSONObject?=withContext(Dispatchers.IO){lock.withLock{
        val current=sessions.read()?:return@withLock null
        val age=System.currentTimeMillis()-current.verifiedAt
        if(age !in 0L..86400000L)null else current.profile?.let{JSONObject(it)}
    }}
    private val liveHttp by lazy { http.newBuilder().pingInterval(15,TimeUnit.SECONDS).build() }
    fun publicStream(match:String?):Flow<String> = callbackFlow<String>{
        val base=origin.toHttpUrl()
        require(base.isHttps && base.username.isEmpty() && base.password.isEmpty())
        val path=if(match==null)"/ws/public/live" else "/ws/public/matches/"+java.util.UUID.fromString(match)
        val request=Request.Builder().url(requireNotNull(base.resolve(path))).build()
        val startup=launch{delay(8000);close(IOException("Live score connection timed out"))}
        val socket=liveHttp.newWebSocket(request,object:WebSocketListener(){
            override fun onMessage(webSocket:WebSocket,text:String){
                startup.cancel()
                trySend(text)
            }
            override fun onOpen(webSocket:WebSocket,response:Response){
                Diagnostics.record(Area.LIVE,Outcome.CONNECTED,response.code)
            }
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String){
                webSocket.close(code,null)
                if(code==4004)close(ApiError(404,"MATCH_NOT_FOUND")) else close()
            }
            override fun onClosed(webSocket:WebSocket,code:Int,reason:String){close()}
            override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){
                Diagnostics.failure(Area.LIVE,t)
                close(IOException("Live stream unavailable",t))
            }
        })
        awaitClose{startup.cancel();socket.cancel()}
    }.conflate()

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
            val socket=liveHttp.newWebSocket(request,object:WebSocketListener(){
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
    // List images never hold the session mutex or trigger concurrent token rotations.
    private val previewIo=Dispatchers.IO.limitedParallelism(2)
    suspend fun preview(account:String,path:String):ByteArray?=withContext(previewIo){
        require(path.matches(Regex("organizations/[0-9a-f-]{36}/photos/(PLAYER|TEAM|VENUE)/[0-9a-f-]{36}")))
        val session=sessions.read()?:return@withContext null
        val profile=JSONObject(session.profile?:return@withContext null)
        if(profile.optString("id")!=account)return@withContext null
        val endpoint=if(profile.optBoolean("venuePhotoApi") && "/photos/VENUE/" in path)
            path.replace("/photos/VENUE/","/venues/")+"/photo" else path
        val base=origin.toHttpUrl()
        require(base.isHttps && base.username.isEmpty() && base.password.isEmpty())
        val req=Request.Builder().url(requireNotNull(base.resolve("/api/v1/"+endpoint+"?preview=true")))
            .header("Authorization","Bearer "+session.access).build()
        http.newCall(req).execute().use{r->
            if(r.code!=200)return@use null
            val body=requireNotNull(r.body)
            if(body.contentType()?.toString()?.startsWith("image/jpeg")!=true)return@use null
            val source=body.source()
            if(source.request(2097153L))return@use null
            source.readByteArray()
        }
    }
    suspend fun photo(account:String,path:String,method:String="GET",bytes:ByteArray?=null,mime:String?=null):ByteArray?=withContext(Dispatchers.IO){lock.withLock{
        require(path=="users/me/photo" || path.matches(Regex("organizations/[0-9a-f-]{36}/photos/(PLAYER|TEAM|VENUE)/[0-9a-f-]{36}")))
        require(method in setOf("GET","PUT","DELETE"))
        val portrait=method=="GET" && path=="users/me/photo"
        val profile=JSONObject(authorizedLocked(if(portrait)"users/me/profile?includePhoto=true" else "users/me/profile"))
        if(profile.getString("id")!=account)throw AccountChanged()
        if(portrait){
            if(profile.has("portraitRevision")){
                val current=sessions.read()?:throw AccountChanged()
                val metadata=JSONObject(profile.toString()).apply{remove("portrait")}
                sessions.write(current.copy(profile=metadata.toString()))
            }
            if(!profile.isNull("portrait")){
                val encoded=profile.getString("portrait")
                require(encoded.length<=2796204)
                val data=android.util.Base64.decode(encoded,android.util.Base64.DEFAULT)
                require(data.size in 1..2*1024*1024)
                return@withLock rememberPhoto(data)
            }
            if(profile.has("hasPhoto") && !profile.optBoolean("hasPhoto"))return@withLock rememberPhoto(null)
            // A server advertising inline portraits should never require the legacy GET.
            if(profile.optBoolean("directPhotoUpload"))throw PhotoUnavailable()
        }
        val direct=method=="PUT" && profile.optBoolean("directPhotoUpload")
        val base=origin.toHttpUrl()
        require(base.isHttps && base.username.isEmpty() && base.password.isEmpty())
        val venue=profile.optBoolean("venuePhotoApi") && "/photos/VENUE/" in path
        val endpoint=if(venue)path.replace("/photos/VENUE/","/venues/")+"/photo" else path
        val url=requireNotNull(base.resolve("/api/v1/"+endpoint))
        val payload=if(method=="PUT"){
            require(bytes!=null && bytes.size in 1..5*1024*1024 && mime in setOf("image/jpeg","image/png"))
            if(direct)bytes.toRequestBody(requireNotNull(mime).toMediaType()) else MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file",if(mime=="image/png")"photo.png" else "photo.jpg",bytes.toRequestBody(requireNotNull(mime).toMediaType())).build()
        }else null
        try {
        // The profile check just authenticated under this same lock. A media
        // rejection alone must never rotate the session or replay an upload.
        val token=sessions.read()?.access?:throw ApiError(401)
            val req=Request.Builder().url(url).header("Authorization","Bearer "+token).method(method,payload).build()
        val result=http.newCall(req).execute().use{r->
            if(method=="GET" && ((!venue && r.code==404) || r.code==204))return@use null
            if(!r.isSuccessful)throw r.apiFailure()
            if(method!="GET" && !direct)return@use null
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
        if(path=="users/me/photo")rememberPhoto(result) else result
        }catch(e:ApiError){
            // A media-only rejection must not tell a verified user to log in again.
            if(e.status==401 && sessions.read()!=null &&
                JSONObject(authorizedLocked("users/me/profile")).getString("id")==account)throw PhotoUnavailable()
            throw e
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
data class PublicMatch(val id:String,val home:String,val away:String,val venue:String,val status:String,val format:String,val scheduledStart:String,val homeScore:String?=null,val awayScore:String?=null,val result:JSONObject?=null,val tossWinner:String?=null,val tossDecision:String?=null,val revision:Long=0,val overs:Int=0)
fun parseMatches(raw:String):List<PublicMatch> {
    val array=JSONArray(raw)
    return (0 until array.length()).map{ i->
        val o=array.getJSONObject(i)
        PublicMatch(o.getString("id"),o.getString("home"),o.getString("away"),o.getString("venue"),o.getString("status"),o.getString("format"),o.getString("scheduledStart"),if(o.isNull("homeScore"))null else o.optString("homeScore"),if(o.isNull("awayScore"))null else o.optString("awayScore"),o.optJSONObject("result"),o.optString("tossWinner"),o.optString("tossDecision"),o.optLong("revision"),o.optInt("overs"))
    }
}
