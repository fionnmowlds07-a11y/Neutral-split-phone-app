package dev.rowcoach.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun HomeScreen(onWater: () -> Unit, onErg: () -> Unit, onHistory: () -> Unit, onSettings: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("RowCoach", color = Accent, fontSize = 44.sp, fontWeight = FontWeight.Black)
        Text("GPS speed with the river current removed", color = Dim, fontSize = 16.sp)
        Spacer(Modifier.height(32.dp))
        ChunkyButton("ON THE WATER", Modifier.fillMaxWidth().height(120.dp), color = Accent, onClick = onWater)
        ChunkyButton("ON THE ERG", Modifier.fillMaxWidth().height(96.dp), filled = false, color = Accent, onClick = onErg)
        ChunkyButton("HISTORY", Modifier.fillMaxWidth(), filled = false, color = Color.White, onClick = onHistory)
        ChunkyButton("SETTINGS", Modifier.fillMaxWidth(), filled = false, color = Dim, onClick = onSettings)
    }
}
