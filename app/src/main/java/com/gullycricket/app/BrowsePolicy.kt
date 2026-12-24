package com.gullycricket.app

internal object BrowsePolicy {
    const val maxAge=86_400_000L
    fun lifetime(key:String)=when(key){
        "LIVE" -> 5_000L
        "Inbox","Home","MATCHES" -> 60_000L
        "TOURNAMENTS","UPCOMING" -> 120_000L
        "VENUES" -> 900_000L
        else -> 300_000L
    }
    fun fresh(key:String,stamp:Long?,now:Long)=stamp!=null && now-stamp in 0 until lifetime(key)
}

private val wordBreak = Regex("\\s+")
internal fun matchesQuery(query: String, vararg fields: String): Boolean =
    query.isBlank() || query.trim().split(wordBreak).all { term ->
        fields.any { it.contains(term, ignoreCase = true) }
    }

internal fun chaseRequirement(needed: Int, balls: Int): String {
    if (needed <= 0) return "Target reached"
    if (balls <= 0) return "No balls remaining"
    val rate = String.format(java.util.Locale.ROOT, "%.2f", needed * 6.0 / balls)
    val unit = if (balls == 1) "ball" else "balls"
    return "$needed needed from $balls $unit · Required RR $rate"
}

internal fun publicScoreDelay(status:String?):Long = when(status){
    "COMPLETED","CORRECTED_FINALIZED","ABANDONED","CANCELLED" -> 0L
    "SCHEDULED","READY" -> 15_000L
    "INNINGS_BREAK","SUSPENDED","AWAITING_RESULT_APPROVAL" -> 6_000L
    else -> 3_000L
}
