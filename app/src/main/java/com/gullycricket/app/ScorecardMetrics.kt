package com.gullycricket.app

import java.util.Locale

internal fun oversText(balls:Int):String = "${balls/6}.${balls%6}"
internal fun rateText(runs:Int,balls:Int,scale:Int=6):String =
    if(balls<=0) "—" else String.format(Locale.getDefault(),"%.2f",runs.toDouble()*scale/balls)

internal data class ChaseProgress(val runsNeeded:Int,val ballsRemaining:Int) {
    val requiredRate:String get()=rateText(runsNeeded,ballsRemaining)
}
internal fun chaseProgress(target:Int?,runs:Int,legalBalls:Int,overs:Int,complete:Boolean):ChaseProgress? {
    if(target==null || complete || runs>=target || overs !in 1..50 || legalBalls<0) return null
    val remaining=(overs*6-legalBalls).coerceAtLeast(0)
    if(remaining==0)return null
    return ChaseProgress(target-runs,remaining)
}
