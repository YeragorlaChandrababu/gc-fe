package com.gullycricket.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun BrandIdentity(){
    Row(Modifier.fillMaxWidth().padding(vertical=8.dp),
        horizontalArrangement=Arrangement.spacedBy(12.dp,Alignment.CenterHorizontally),
        verticalAlignment=Alignment.CenterVertically){
        Image(painterResource(R.drawable.gc_logo),null,Modifier.size(54.dp))
        Text("Gully Cricket",style=MaterialTheme.typography.headlineSmall,
            fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
    }
}
