package com.jishnupg.agenticcamera.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

/**
 * Stage 4: Fullscreen Before/After comparison overlay for inspecting
 * a raw capture against the merged + tone-mapped result.
 */
@Composable
fun BeforeAfterOverlay(
    beforeBitmap: Bitmap?,
    afterBitmap: Bitmap?,
    onDismiss: () -> Unit
) {
    var showAfter by remember { mutableStateOf(true) }
    val activeBitmap = if (showAfter) afterBitmap ?: beforeBitmap else beforeBitmap ?: afterBitmap

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (activeBitmap != null) {
            Image(
                bitmap = activeBitmap.asImageBitmap(),
                contentDescription = if (showAfter) "After merged image" else "Before raw image",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
        }

        Text(
            text = if (showAfter) "AFTER (Merged + Tone-Mapped)" else "BEFORE (Single Frame)",
            color = Color.White,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 48.dp)
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(onClick = { showAfter = !showAfter }) {
                Text(if (showAfter) "Show Before" else "Show After")
            }
            Button(onClick = onDismiss) {
                Text("Close")
            }
        }
    }
}
