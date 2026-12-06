package com.aeix.ime.lab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ImeLabScreen(
    status: String,
    pressCount: Int,
    onKeyPress: () -> Unit
) {
    MaterialTheme {
        Surface {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("AeixIME Compose IME Host Lab", style = MaterialTheme.typography.titleMedium)
                Text("Key events: $pressCount")
                Text(status)
                Button(onClick = onKeyPress) {
                    Text("Test key")
                }
            }
        }
    }
}
