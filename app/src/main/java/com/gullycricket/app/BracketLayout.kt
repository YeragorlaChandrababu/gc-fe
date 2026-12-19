package com.gullycricket.app

internal data class BracketPosition(val round:Int,val slot:Int)
internal data class BracketRound(val round:Int,val size:Int,val generated:Boolean)

/** The server creates complete, power-of-two rounds with contiguous slots, then advances them in order. */
internal fun knockoutRounds(positions:List<BracketPosition>):List<BracketRound> {
    if(positions.isEmpty() || positions.distinct().size!=positions.size)return emptyList()
    val groups=positions.groupBy{it.round}
    val start=groups.keys.minOrNull()?:return emptyList()
    if(start<1)return emptyList()
    var size=groups.getValue(start).size
    if(size !in setOf(1,2,4,8,16))return emptyList()
    val rounds=mutableListOf<BracketRound>()
    var round=start
    var seenPending=false
    while(size>=1){
        val actual=groups[round]
        if(actual==null)seenPending=true
        else if(seenPending || actual.map{it.slot}.sorted()!=(1..size).toList())return emptyList()
        rounds.add(BracketRound(round,size,actual!=null))
        size/=2;round++
    }
    if(groups.keys.any{key->rounds.none{it.round==key}})return emptyList()
    return rounds
}
internal fun bracketStage(matches:Int):String=when(matches){
    1->"Final";2->"Semifinals";4->"Quarterfinals";8->"Round of 16";16->"Round of 32";else->"Knockout"
}
