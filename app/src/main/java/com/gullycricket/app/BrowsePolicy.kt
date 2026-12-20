package com.gullycricket.app

internal object BrowsePolicy {
    const val maxAge=86_400_000L
    fun lifetime(key:String)=when(key){
        "LIVE" -> 30_000L
        "Inbox","Home","MATCHES" -> 60_000L
        "TOURNAMENTS","UPCOMING" -> 120_000L
        "VENUES" -> 900_000L
        else -> 300_000L
    }
    fun fresh(key:String,stamp:Long?,now:Long)=stamp!=null && now-stamp in 0 until lifetime(key)
}
