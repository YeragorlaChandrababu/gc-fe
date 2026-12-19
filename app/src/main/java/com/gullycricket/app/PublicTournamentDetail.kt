package com.gullycricket.app
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable internal fun PublicTournamentDetail(data:JSONObject,back:()->Unit,loadPage:(Int)->Unit,busy:Boolean,onMatch:(String)->Unit){
    val t=data.getJSONObject("tournament")
    val fixtures=jsonRows(data.getJSONArray("fixtures").toString())
    val offset=data.optInt("fixtureOffset")
    val knockout=t.optString("competition_type") in setOf("KNOCKOUT","GROUP_KNOCKOUT")
    var page by rememberSaveable(t.optString("id")){mutableStateOf("Fixtures")}
    BackHandler(enabled=!busy,onBack=back)
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{Row{TextButton(onClick=back,enabled=!busy){Text("Back to tournaments")};TextButton(onClick={loadPage(offset)},enabled=!busy){Text("Refresh")}}}
        item{Text(t.optString("name"),style=MaterialTheme.typography.headlineSmall);Text(human(t.optString("competition_type"))+" · "+human(t.optString("status")))
            if(!t.isNull("champion"))Text("Champion: "+t.optString("champion"))
        }
        if(knockout)item{Choice("Tournament section",page,listOf("Fixtures" to "Fixtures","Bracket" to "Bracket")){page=it}}
        if(knockout && page=="Bracket"){
            item{Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                if(data.has("bracket"))TournamentBracket(jsonRows(data.getJSONArray("bracket").toString()),true,onMatch,!busy)
                else Text("Bracket requires the updated backend.")
            }}
        }else{
        items(fixtures){f->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
            Text(human(f.optString("phase"))+" · Round "+f.optInt("round_number"),style=MaterialTheme.typography.labelMedium)
            Text(f.optString("home")+" vs "+f.optString("away"),style=MaterialTheme.typography.titleMedium)
            if(!f.isNull("match_status"))Text(human(f.optString("match_status")))
            if(!f.isNull("winner"))Text("Winner: "+f.optString("winner"))
            if(!f.isNull("public_match_id"))TextButton(onClick={onMatch(f.getString("public_match_id"))},enabled=!busy){Text("View scorecard")}
        }}}
        val hasMore=if(data.has("fixtureCount"))offset+fixtures.size<data.optInt("fixtureCount") else fixtures.size==50
        if(fixtures.isEmpty())item{Text("No fixtures on this page.")}
        if(offset>0 || hasMore)item{
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                TextButton(onClick={loadPage((offset-50).coerceAtLeast(0))},enabled=!busy && offset>0){Text("Previous")}
                Text("Page "+(offset/50+1),style=MaterialTheme.typography.labelMedium)
                TextButton(onClick={loadPage(offset+50)},enabled=!busy && hasMore){Text("Next")}
            }
        }
        }
    }
}
