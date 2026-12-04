package com.secureqr.android

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

@Composable
internal fun ScannerPreview(
    modifier: Modifier,
    controls: ScannerControls,
    active: Boolean,
    busy: Boolean,
    message: Int?,
    onCode: (String) -> Unit,
    onError: () -> Unit,
    onImage: () -> Unit,
    onRetry: () -> Unit,
) {
    val imageInteraction = remember { MutableInteractionSource() }
    val imagePressed by imageInteraction.collectIsPressedAsState()
    Box(modifier.background(Color.Black)) {
        if (active) CameraScanner(Modifier.matchParentSize(), onCode, onError, controls)
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .72f), Color.Transparent)))
            .padding(horizontal = 20.dp, vertical = 12.dp).heightIn(min = 48.dp),
            contentAlignment = Alignment.Center) {
            XqrWordmark()
        }
            if (message != null) {
                Surface(Modifier.align(Alignment.Center).padding(20.dp), color = Color.Black, shape = XqrControlShape) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(message), style = MaterialTheme.typography.bodyMedium)
                        OutlinedAction(R.string.scan_again, onClick = onRetry)
                    }
                }
            } else if (busy) {
                CircularProgressIndicator(Modifier.align(Alignment.Center).size(26.dp), color = Color.White, strokeWidth = 2.dp)
            }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .82f))))
            .padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
        if (active && controls.ready && controls.hasTorch && controls.lowLight &&
            !controls.lightSuggestionDismissed && !controls.torchOn) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = XqrControlShape) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.scan_low_light_question), style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        XqrAction(R.string.scan_enable_light, Modifier.weight(1f), primary = true, compact = true,
                            onClick = controls::turnLightOn)
                        XqrAction(R.string.scan_not_now, Modifier.weight(1f), compact = true,
                            onClick = controls::dismissLightSuggestion)
                    }
                }
            }
        } else if (controls.torchOn) {
            TextButton(onClick = controls::turnLightOff, modifier = Modifier.align(Alignment.End), shape = XqrControlShape) {
                Text(stringResource(R.string.scan_flash_off))
            }
        }
            Box(Modifier.fillMaxWidth()) {
                Surface(onClick = onImage, enabled = !busy, interactionSource = imageInteraction,
                    shape = XqrControlShape, border = BorderStroke(1.dp, Color.White),
                    color = if (imagePressed) Color.White else Color.Black.copy(alpha = .45f),
                    contentColor = if (imagePressed) Color.Black else Color.White,
                    modifier = Modifier.align(AbsoluteAlignment.CenterRight).size(48.dp)) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_gallery), stringResource(R.string.pick_image), modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
    }
}
