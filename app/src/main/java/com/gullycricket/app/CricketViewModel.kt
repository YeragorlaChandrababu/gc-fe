package com.gullycricket.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gullycricket.app.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONArray

data class Organization(val id:String,val name:String,val role:String,val kind:String)
data class Account(val name:String,val email:String,val username:String,val theme:String)
data class CricketState(val busy:Boolean=false,val account:Account?=null,val restoring:Boolean=true,
    val message:String?=null,val error:String?=null,val matches:List<PublicMatch> = emptyList(),
    val filter:String="LIVE",val organizations:List<Organization> = emptyList(),val theme:String="SYSTEM",
    val detail:JSONObject?=null,val publicTournaments:List<JSONObject> = emptyList())

class CricketViewModel(app:Application):AndroidViewModel(app) {
    private val prefs=app.getSharedPreferences("appearance",Context.MODE_PRIVATE)
    private val api=ApiClient(BuildConfig.API_URL,SessionStore(app,BuildConfig.API_URL))
    private val mutable=MutableStateFlow(CricketState(theme=prefs.getString("theme","SYSTEM")?:"SYSTEM"))
    val state=mutable.asStateFlow()
    init {
        viewModelScope.launch {
            try {
                if(api.hasSession()) {
                    loadAccount()
                    try{loadOrganizations()}catch(e:Exception){if(e is CancellationException)throw e;mutable.update{it.copy(error=describe(e))}}
                }
            }catch(e:Exception){if(e is CancellationException)throw e;mutable.update{it.copy(error=describe(e))}}
            finally{mutable.update{it.copy(restoring=false)}}
            refreshMatches()
        }
    }
    private fun describe(e:Exception):String=when(e) {
        is ServerNotConfigured->"Server is not configured. Install a build with your HTTPS server address."
        is ApiError->when(e.status){400->"Check the submitted details or verification code.";401->"Authentication failed or your session expired.";403->"You do not have permission.";404->"This item is no longer available.";409->"The server state changed. Refresh and try again.";429->"Too many attempts. Try again later.";else->"Server returned HTTP "+e.status+"."}
        else->"Unable to complete the request. Check your connection and try again."
    }
    private fun run(block:suspend ()->Unit) {
        if(mutable.value.busy || mutable.value.restoring)return
        mutable.update{it.copy(busy=true,error=null,message=null)}
        viewModelScope.launch {
            try{block()}catch(e:Exception){
                if(e is CancellationException)throw e
                val session=try{api.hasSession()}catch(_:Exception){false}
                mutable.update{it.copy(error=describe(e),account=if(session)it.account else null,organizations=if(session)it.organizations else emptyList())}
            }finally{mutable.update{it.copy(busy=false)}}
        }
    }
    private suspend fun loadAccount() {
        val o=JSONObject(api.authorized("users/me/profile"))
        val a=Account(o.getString("displayName"),o.getString("email"),o.getString("username"),o.getString("theme"))
        prefs.edit().putString("theme",a.theme).apply()
        mutable.update{it.copy(account=a,theme=a.theme)}
    }
    private suspend fun loadOrganizations() {
        val list=JSONArray(api.authorized("organizations"))
        mutable.update{it.copy(organizations=(0 until list.length()).map{i->val o=list.getJSONObject(i);Organization(o.getString("id"),o.getString("name"),o.getString("role"),o.getString("kind"))})}
    }
    fun login(identifier:String,password:String)=run {
        api.login(identifier.trim(),password);loadAccount();loadOrganizations()
        mutable.update{it.copy(message="Signed in successfully.")}
    }
    fun register(username:String,email:String,name:String,password:String)=run {
        api.authAction("register",JSONObject().put("username",username.trim()).put("email",email.trim()).put("displayName",name.trim()).put("password",password))
        mutable.update{it.copy(message="Request accepted. If registration succeeds, check your email for a verification code.")}
    }
    fun verify(token:String)=run {
        api.authAction("verify-email",JSONObject().put("token",token.trim()))
        mutable.update{it.copy(message="Email verified. You can now sign in.")}
    }
    fun emailAction(action:String,email:String)=run {
        api.authAction(action,JSONObject().put("email",email.trim()))
        mutable.update{it.copy(message="If the account is eligible, an email will be sent.")}
    }
    fun reset(token:String,password:String)=run {
        api.authAction("reset-password",JSONObject().put("token",token.trim()).put("password",password))
        mutable.update{it.copy(message="Password reset. Sign in again.")}
    }
    fun logout()=run {
        val revoked=api.logout()
        mutable.update{it.copy(account=null,organizations=emptyList(),message=if(revoked)"Signed out." else "Signed out locally. The server session could not be confirmed revoked.")}
    }
    fun refreshAccount()=run{if(api.hasSession()){loadAccount();loadOrganizations()}}
    fun refreshMatches(filter:String=mutable.value.filter)=run {
        mutable.update{it.copy(filter=filter,detail=null,matches=emptyList())}
        val rows=parseMatches(api.publicGet("matches?status=$filter&limit=50"))
        mutable.update{it.copy(matches=rows)}
    }
    fun match(id:String)=run {
        val safe=java.util.UUID.fromString(id).toString()
        mutable.update{it.copy(detail=JSONObject(api.publicGet("matches/$safe/scorecard")))}
    }
    fun closeDetail(){mutable.update{it.copy(detail=null)}}
    fun tournaments()=run {
        val rows=JSONArray(api.publicGet("tournaments?limit=50"))
        mutable.update{it.copy(publicTournaments=(0 until rows.length()).map{rows.getJSONObject(it)})}
    }
    fun createOrganization(name:String,kind:String)=run {
        api.authorized("organizations","POST",JSONObject().put("name",name.trim()).put("kind",kind))
        loadOrganizations()
        mutable.update{it.copy(message="Organization created.")}
    }
    fun theme(value:String) {
        if(value !in setOf("SYSTEM","LIGHT","DARK"))return
        prefs.edit().putString("theme",value).apply()
        mutable.update{it.copy(theme=value)}
    }
    fun saveProfile(name:String,bio:String)=run {
        api.authorized("users/me/profile","PUT",JSONObject().put("displayName",name.trim()).put("bio",bio).put("theme",mutable.value.theme))
        loadAccount();mutable.update{it.copy(message="Profile saved.")}
    }
    fun dismiss(){mutable.update{it.copy(message=null,error=null)}}
}
