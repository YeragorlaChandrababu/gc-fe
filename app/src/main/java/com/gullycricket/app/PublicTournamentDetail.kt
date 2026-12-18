package com.gullycricket.app
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable internal fun PublicTournamentDetail(data:JSONObject,back:()->Unit){
    val t=data.getJSONObject("tournament")
    val fixtures=jsonRows(data.getJSONArray("fixtures").toString())
    BackHandler(onBack=back)
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{TextButton(onClick=back){Text("Back to tournaments")}}
        item{Text(t.optString("name"),style=MaterialTheme.typography.headlineSmall);Text(human(t.optString("competition_type"))+" · "+human(t.optString("status")))
            if(!t.isNull("champion"))Text("Champion: "+t.optString("champion"))
        }
        items(fixtures){f->OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
            Text(human(f.optString("phase"))+" · Round "+f.optInt("round_number"),style=MaterialTheme.typography.labelMedium)
            Text(f.optString("home")+" vs "+f.optString("away"),style=MaterialTheme.typography.titleMedium)
            if(!f.isNull("match_status"))Text(human(f.optString("match_status")))
            if(!f.isNull("winner"))Text("Winner: "+f.optString("winner"))
        }}}
        if(fixtures.size==50)item{Text("Showing first 50 fixtures.")}
    }
}
