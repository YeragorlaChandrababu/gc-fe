package com.gullycricket.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Alignment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject

private fun JSONObject.value(key:String)=if(isNull(key))"—" else optString(key)
@Composable private fun MetricCard(title:String,data:JSONObject,fields:List<Pair<String,String>>){
    OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text(title,style=MaterialTheme.typography.titleMedium)
        fields.chunked(3).forEach{row->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            row.forEach{(label,key)->Column(Modifier.weight(1f)){
                Text(data.value(key),style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.primary)
                Text(label,style=MaterialTheme.typography.labelSmall)
            }}
        }}
    }}
}
@Composable internal fun InsightsScreen(vm:CricketViewModel,s:CricketState){
    val i=s.insights?:return
    var search by remember(i.kind,i.org){mutableStateOf(i.query)}
    var compareSearch by remember(i.kind,i.org,i.id){mutableStateOf(i.comparisonQuery)}
    BackHandler(enabled=!s.busy){vm.closeInsights()}
    RefreshList(s.refreshing,{vm.filterInsights()},Modifier.fillMaxSize(),contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        if(i.kind=="PLAYER" && i.id!=null){
            val id=i.id
            item{
                val account=s.account?.id.orEmpty()
                val profile=s.workspace?.rows?.firstOrNull{it.optString("id")==id || it.optString("player_id")==id}
                val stats=i.stats
                val version=when{
                    stats!=null && stats.has("photoVersion")->if(stats.isNull("photoVersion"))"" else stats.optString("photoVersion")
                    profile!=null && profile.has("photo_version")->if(profile.isNull("photo_version"))"" else profile.optString("photo_version")
                    else->"legacy"
                }
                val bitmap by produceState<android.graphics.Bitmap?>(null,account,id,version){
                    value=if(account.isEmpty() || version.isBlank())null else vm.thumbnail(account,"organizations/"+i.org+"/photos/PLAYER/"+id,version)
                }
                Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceContainerHigh){
                    Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                            Surface(Modifier.size(74.dp),shape=CircleShape,color=MaterialTheme.colorScheme.primaryContainer){
                                Box(contentAlignment=Alignment.Center){
                                    val picture=bitmap
                                    if(picture!=null)Image(picture.asImageBitmap(),i.title,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                                    else Text(photoInitials(i.title),style=MaterialTheme.typography.headlineSmall)
                                }
                            }
                            Column(Modifier.weight(1f)){
                                Text(stats?.optString("name",i.title)?:i.title,style=MaterialTheme.typography.titleLarge)
                                val traits=listOf("playingRole" to "playing_role","battingStyle" to "batting_style","bowlingStyle" to "bowling_style").mapNotNull{(a,b)->
                                    (stats?.optString(a)?.takeIf{it.isNotBlank() && it!="null"}?:profile?.optString(b))?.takeUnless{it.isBlank() || it=="UNSPECIFIED" || it=="null"}?.let{human(it)}
                                }
                                Text(traits.joinToString(" · ").ifBlank{s.workspace?.org?.name.orEmpty()},style=MaterialTheme.typography.bodySmall)
                            }
                        }
                        if(stats!=null && (stats.has("runsRank") || stats.has("wicketsRank"))){
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                                for((label,key) in listOf("Matches" to "matches","Runs rank" to "runsRank","Wickets rank" to "wicketsRank")){
                                    Column{
                                        Text(label,style=MaterialTheme.typography.labelMedium)
                                        Text(if(stats.isNull(key))"—" else (if(key=="matches")"" else "#")+stats.optString(key),style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                            Text("Club ranks use total runs and wickets in the selected format. Equal totals share a rank. Zero is unranked.",style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            val card=s.matchWorkspace.scorecard
            card?.reportRows("innings")?.forEach{inning->
                val bat=inning.optJSONObject("batting")?.optJSONObject(id)
                val bowl=inning.optJSONObject("bowling")?.optJSONObject(id)
                if(bat!=null || bowl!=null)item{
                    OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text("This match · Innings "+inning.optInt("number"),style=MaterialTheme.typography.titleSmall)
                        if(bat!=null)Text("Batting  ${bat.optInt("runs")} (${bat.optInt("balls")}) · ${bat.optInt("fours")} fours · ${bat.optInt("sixes")} sixes")
                        if(bowl!=null)Text("Bowling  ${bowl.optInt("wickets")}/${bowl.optInt("runs")} · "+oversText(bowl.optInt("balls"))+" overs")
                    }}
                }
            }
            item{Text("Club career",style=MaterialTheme.typography.titleMedium)}
        }
        item{Text(if(i.kind=="AUDIT")s.workspace?.org?.name.orEmpty() else "Approved match results",style=MaterialTheme.typography.labelLarge)}
        if(i.kind !in setOf("SEARCH","AUDIT"))item{Choice("Format",i.format,listOf("" to "All formats")+(listOf("T5","T10","T20","ODI","CUSTOM")+if(i.stats?.has("runsRank")==true)listOf("SHORT_PITCH") else emptyList()).map{it to it}){if(!s.busy)vm.filterInsights(format=it)}}
        if(i.kind in setOf("PLAYER","TEAM") && i.stats==null){
            item{if(s.refreshing)ListPlaceholder() else OutlinedButton(onClick={vm.filterInsights()}){Text("Retry statistics")}}
            return@RefreshList
        }
        when(i.kind){
            "AUDIT"->{
                val kinds=listOf("MATCH","TOURNAMENT","PLAYER","TEAM","VENUE","SQUAD","INVITATION","PLAYER_CLAIM","TEAM_MEMBERSHIP","AWARD","ORGANIZATION")
                val filtered=i.rows.filter{i.query.isBlank() || it.optString("resource_type")==i.query}
                item{
                    Text("Showing ${filtered.size} of ${i.rows.size} loaded events",style=MaterialTheme.typography.bodySmall)
                    Choice("Resource type",i.query,listOf("" to "All resources")+kinds.map{it to human(it)}){if(!s.busy)vm.filterInsights(query=it)}
                }
                items(filtered,key={it.getString("id")}){row->
                    OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                        Text(human(row.optString("action")),style=MaterialTheme.typography.titleSmall)
                        Text(activityTime(row.optString("occurred_at")),style=MaterialTheme.typography.bodySmall)
                        val actor=if(row.isNull("actor_id"))"System" else if(row.optString("actor_id")==s.account?.id)"You" else row.optString("actor_id").take(8)
                        Text("Actor · $actor   /   "+human(row.optString("resource_type"))+" · "+row.optString("resource_id").take(8),style=MaterialTheme.typography.labelMedium)
                    }}
                }
            }
            "PLAYER"->{
                val d=i.stats
                if(d!=null){
                    item{MetricCard("Batting",d,listOf("Matches" to "matches","Innings" to "battingInnings","Runs" to "runs","Highest" to "highest","Average" to "battingAverage","Strike rate" to "strikeRate","50s" to "fifties","100s" to "hundreds","Not outs" to "notOuts","Fours" to "fours","Sixes" to "sixes","Balls" to "ballsFaced"))}
                    item{MetricCard("Bowling",d,listOf("Wickets" to "wickets","Economy" to "economy","Average" to "bowlingAverage","Strike rate" to "bowlingStrikeRate","Runs conceded" to "runsConceded","Legal balls" to "legalBalls","Wides" to "wides","No balls" to "noBalls"))}
                }
                item{
                    OutlinedCard(Modifier.fillMaxWidth()){
                        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
                            Text("Compare players",style=MaterialTheme.typography.titleMedium)
                            CompactField(compareSearch,{compareSearch=it},"Find another player")
                            TextButton(onClick={vm.findComparison(compareSearch)},enabled=!s.busy && compareSearch.trim().length in 2..120){Text("Search players")}
                            if(i.comparisonQuery.isNotBlank() && i.comparisonCandidates.isEmpty())Text("No other players found.")
                            if(i.comparisonCandidates.isNotEmpty())Choice("Comparison player",i.comparisonId.orEmpty(),
                                i.comparisonCandidates.map{it.getString("id") to it.optString("display_name")}){if(!s.busy)vm.comparePlayer(it)}
                            if(i.stats!=null && i.comparison!=null){
                                PlayerComparison(i.stats,i.comparison)
                                TextButton(onClick=vm::clearComparison,enabled=!s.busy){Text("Clear comparison")}
                            }
                        }
                    }
                }
                item{Text("Recent match history (all formats)",style=MaterialTheme.typography.titleMedium)}
                items(i.history){r->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){
                    Text(activityTime(r.optString("scheduled_start")),style=MaterialTheme.typography.labelMedium)
                    Text(r.optString("format")+" · "+human(r.optString("outcome")))
                    Text("Bat: "+r.value("runs")+" ("+r.value("balls_faced")+") · Bowl: "+r.value("wickets")+" wickets")
                }}}
            }
            "TEAM"->i.stats?.let{d->item{MetricCard("Team performance",d,listOf("Played" to "played","Won" to "won","Lost" to "lost","Tied" to "tied","Win %" to "winPercentage"))}}
            "LEADERS"->{
                item{Choice("Leaderboard",i.metric,listOf("RUNS" to "Most runs","WICKETS" to "Most wickets","FOURS" to "Most fours","SIXES" to "Most sixes")){if(!s.busy)vm.filterInsights(metric=it)}}
                val key=i.metric.lowercase();val max=i.rows.maxOfOrNull{it.optDouble(key,0.0)}?.coerceAtLeast(1.0)?:1.0
                val ranks=i.rows.map{it.optLong(key)}.withIndex().groupBy{it.value}.mapValues{it.value.first().index+1}
                items(i.rows,key={it.getString("playerId")}){r->
                    OutlinedCard(onClick={vm.openInsights("PLAYER",r.getString("playerId"),r.optString("name"),i.tournament)},enabled=!s.busy,modifier=Modifier.fillMaxWidth()){
                        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                Text(if(r.optLong(key)>0)"#"+ranks[r.optLong(key)] else "—",color=MaterialTheme.colorScheme.primary)
                                Text(r.optString("name"),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                                Text(r.value(key))
                            }
                            LinearProgressIndicator(progress={(r.optDouble(key,0.0)/max).toFloat().coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                            Text(r.optLong("matches").toString()+" matches",style=MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            "SEARCH"->{
                item{CompactField(search,{search=it},"Player or team name");Button(onClick={vm.filterInsights(query=search)},enabled=!s.busy && search.trim().length in 2..120){Text("Search")}}
                item{Text("Players",style=MaterialTheme.typography.titleMedium)}
                items(i.rows){r->TextButton(onClick={vm.openInsights("PLAYER",r.getString("id"),r.optString("display_name"))},enabled=!s.busy){Text(r.optString("display_name"))}}
                item{Text("Teams",style=MaterialTheme.typography.titleMedium)}
                items(i.teams){r->TextButton(onClick={vm.openInsights("TEAM",r.getString("id"),r.optString("name"))},enabled=!s.busy){Text(r.optString("name"))}}
            }
        }
        if(i.more)item{OutlinedButton(onClick={vm.filterInsights(more=true)},enabled=!s.busy){Text("Load more")}}
    }
}
@Composable private fun PlayerComparison(a:JSONObject,b:JSONObject){
    Text("Same format and tournament filters · approved matches only",style=MaterialTheme.typography.labelSmall)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        Text("Metric",Modifier.weight(1.05f),style=MaterialTheme.typography.labelMedium)
        Text(a.optString("name"),Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
        Text(b.optString("name"),Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
    }
    listOf("Matches" to "matches","Runs" to "runs","Highest" to "highest","Bat avg" to "battingAverage","Bat SR" to "strikeRate",
        "Fours" to "fours","Sixes" to "sixes","Wickets" to "wickets","Bowl avg" to "bowlingAverage","Economy" to "economy","Bowl SR" to "bowlingStrikeRate").forEach{(label,key)->
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            Text(label,Modifier.weight(1.05f),style=MaterialTheme.typography.bodySmall)
            Text(a.value(key),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
            Text(b.value(key),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
        }
    }
}
private fun awardFigures(p:JSONObject):String =
    p.optInt("runs").toString()+" ("+p.optInt("balls")+")   ·   "+p.optInt("wickets")+"/"+p.optInt("conceded")+" in "+oversText(p.optInt("deliveries"))+" ov"

@Composable internal fun AwardsScreen(vm:CricketViewModel,s:CricketState){
    val a=s.awards?:return
    val active=a.rows.firstOrNull{it.isNull("revoked_at")}
    val history=a.rows.filterNot{it.isNull("revoked_at")}
    var player by remember(a.id,active?.optString("id")){mutableStateOf("")}
    var reason by remember(a.id,player){mutableStateOf("")}
    var revoke by remember(a.id){mutableStateOf(false)}
    var note by remember(a.id){mutableStateOf("")}
    var bowling by remember(a.id){mutableStateOf(false)}
    var query by remember(a.id){mutableStateOf("")}
    var confirm by remember(a.id,player){mutableStateOf(false)}
    val selected=a.players.firstOrNull{it.optString("id")==player}
    val candidates=remember(a.players,bowling,query){
        a.players.filter{it.optString("display_name").contains(query.trim(),ignoreCase=true)}
            .sortedWith(compareByDescending<JSONObject>{it.optInt(if(bowling)"wickets" else "runs")}
                .thenBy{if(bowling)it.optInt("conceded") else it.optInt("balls")})
    }
    BackHandler(enabled=!s.busy){vm.closeAwards()}
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{
            Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.primaryContainer)){
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        Mark(R.drawable.gc_trophy)
                        Text(if(active!=null)"Award winner" else "No award yet",style=MaterialTheme.typography.labelLarge)
                    }
                    if(active!=null){
                        Text(active.optString("display_name"),style=MaterialTheme.typography.headlineSmall)
                        a.players.firstOrNull{it.optString("id")==active.optString("player_id")}?.let{Text(awardFigures(it))}
                        Text(active.optString("reason"))
                        Text(activityTime(active.optString("awarded_at")),style=MaterialTheme.typography.bodySmall)
                    }else if(a.admin && a.players.isNotEmpty()){
                        Text("Choose from "+a.players.size+" eligible players",style=MaterialTheme.typography.titleMedium)
                        Text("Compare batting and bowling, then add a reason for your choice.")
                    }else Text(if(a.admin)"Eligible players appear once the competition is complete and results are finalized." else "A club admin can grant this award after completion.")
                }
            }
            if(active!=null && a.admin)TextButton(onClick={note="";revoke=true},enabled=!s.busy){Text("Revoke award",color=MaterialTheme.colorScheme.error)}
        }
        if(a.admin && active==null && a.players.isNotEmpty()){
            item{
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    FilterChip(selected=!bowling,onClick={bowling=false},label={Text("Most runs")})
                    FilterChip(selected=bowling,onClick={bowling=true},label={Text("Most wickets")})
                }
                if(a.players.size>8)CompactField(query,{query=it},"Find a player")
                if(candidates.isEmpty())Text("No players match your search.")
            }
            items(candidates,key={it.getString("id")}){p->
                val id=p.getString("id")
                Card(onClick={player=id},enabled=!s.busy,modifier=Modifier.fillMaxWidth(),
                    colors=CardDefaults.cardColors(containerColor=if(id==player)MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)){
                    Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        RadioButton(selected=player==id,onClick=null)
                        Column(Modifier.weight(1f)){
                            Text(p.optString("display_name"),style=MaterialTheme.typography.titleSmall)
                            Text(awardFigures(p),style=MaterialTheme.typography.bodyMedium)
                            Text(p.optInt("fours").toString()+" fours  ·  "+p.optInt("sixes")+" sixes"+if(a.kind=="tournaments")"  ·  "+p.optInt("matches")+" matches" else "",style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if(player==id){
                    val suggestion=when{
                        p.optInt("wickets")>0 && p.optInt("runs")>0 -> "All-round contribution of "+p.optInt("runs")+" runs and "+p.optInt("wickets")+" wicket(s)"
                        p.optInt("wickets")>0 -> "Bowling figures of "+p.optInt("wickets")+"/"+p.optInt("conceded")
                        p.optInt("runs")>0 -> "Scored "+p.optInt("runs")+" runs from "+p.optInt("balls")+" balls"
                        else -> ""
                    }
                    if(suggestion.isNotEmpty())TextButton(onClick={reason=suggestion}){Text("Use performance as reason")}
                    CompactField(reason,{reason=it.take(500)},"Award reason")
                    Button(onClick={confirm=true},enabled=!s.busy && reason.isNotBlank(),modifier=Modifier.fillMaxWidth()){Text("Review award")}
                }
            }
        }
        if(history.isNotEmpty())item{Text("Award history",style=MaterialTheme.typography.titleMedium)}
        items(history){r->
            OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                Text(r.optString("display_name"),style=MaterialTheme.typography.titleSmall)
                Text(r.optString("reason"))
                Text("Revoked · "+activityTime(r.optString("revoked_at")),style=MaterialTheme.typography.labelMedium)
                Text(r.optString("revocation_reason"))
            }}
        }
    }
    if(confirm && selected!=null && active==null)AlertDialog(onDismissRequest={confirm=false},
        title={Text("Grant award to "+selected.optString("display_name")+"?")},text={Text(reason)},
        confirmButton={Button(onClick={confirm=false;vm.saveAward(player,reason)},enabled=!s.busy){Text("Grant award")}},
        dismissButton={TextButton(onClick={confirm=false}){Text("Cancel")}})
    if(revoke && active!=null)AlertDialog(onDismissRequest={revoke=false},title={Text("Revoke award for "+active.optString("display_name")+"?")},
        text={CompactField(note,{note=it.take(500)},"Reason for revoking")},
        confirmButton={Button(onClick={vm.saveAward("",note,active.getString("id"));revoke=false},enabled=!s.busy && note.isNotBlank()){Text("Revoke")}},
        dismissButton={TextButton(onClick={revoke=false}){Text("Cancel")}})
}
