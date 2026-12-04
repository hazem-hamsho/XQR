package com.secureqr.android

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import java.util.Locale

@Composable
internal fun XqrAction(@StringRes label: Int, modifier: Modifier = Modifier,
    primary: Boolean = false, enabled: Boolean = true, compact: Boolean = false,
    onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, tween(140), label = "press-color")
    val fill = if (primary) 1f else press
    val ink = lerp(Color.White, MaterialTheme.colorScheme.onPrimary, fill)
    Surface(modifier = modifier.graphicsLayer { alpha = if (enabled) 1f else .45f }
            .clickable(interactionSource = interaction, indication = null, enabled = enabled,
                role = Role.Button, onClick = onClick),
        shape = XqrControlShape,
        color = lerp(MaterialTheme.colorScheme.background, Color.White, fill),
        contentColor = ink,
        border = BorderStroke(1.dp, lerp(Color(0xFF999999), Color.White, fill))) {
        Box(Modifier.heightIn(min = if (compact) 52.dp else 56.dp)
            .padding(horizontal = 12.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(label), style = if (compact) MaterialTheme.typography.bodyLarge
                else MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, color = ink)
        }
    }
}

internal fun organizationReference(id: String): String =
    id.take(12).uppercase(Locale.ROOT).chunked(4).joinToString(" · ")

@Composable
internal fun FormStep(step: Int, count: Int) {
    Text(String.format(Locale.ROOT, "%02d / %02d", step, count),
        modifier = Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.SansSerif,
            letterSpacing = 1.sp, textDirection = TextDirection.Ltr),
        textAlign = TextAlign.Left, color = Color(0xFF8C8C8C))
}

@Composable
internal fun XqrTextField(state: TextFieldState, @StringRes label: Int,
    enabled: Boolean, minHeight: Dp, lineLimits: TextFieldLineLimits,
    inputTransformation: InputTransformation, isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default) {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(state = state, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = minHeight)
            .onFocusChanged { focused = it.isFocused }
            .border(1.dp, if (focused || isError) Color.White else Color(0xFF737373)),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White,
            textDirection = TextDirection.Content),
        cursorBrush = SolidColor(Color.White), lineLimits = lineLimits,
        keyboardOptions = keyboardOptions, inputTransformation = inputTransformation,
        decorator = TextFieldDecorator { inner ->
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(label), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                inner()
            }
        })
}
