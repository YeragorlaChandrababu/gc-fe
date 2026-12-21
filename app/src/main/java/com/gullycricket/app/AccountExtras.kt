package com.gullycricket.app

import org.json.JSONObject

data class AccountExtras(val notifications:List<JSONObject> = emptyList(),val unread:Long=0,
    val preferences:List<Boolean> = listOf(true,true,true),val invitations:List<JSONObject> = emptyList(),
    val sessions:List<JSONObject> = emptyList(),val followed:List<JSONObject> = emptyList(),val security:List<JSONObject> = emptyList(),
    val unreadOnly:Boolean=false,val inboxOffset:Int=0,val followingOffset:Int=0,val securityOffset:Int=0,
    val moreInbox:Boolean=false,val moreFollowing:Boolean=false,val moreSecurity:Boolean=false,val loadedPages:Set<String> = emptySet(),
    val portrait:ByteArray?=null,val portraitChecked:Boolean=false,
    val canModerate:Boolean=false,val deletionPending:Boolean=false,val blockedSenders:List<JSONObject> = emptyList())
