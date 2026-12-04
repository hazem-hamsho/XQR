package com.secureqr.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.secureqr.core.SmartContent

/** Pages are measured against actual remaining space, including system font scaling. */
@Composable
internal fun PagedMessage(text: String, link: Boolean, onLink: (String) -> Unit, modifier: Modifier = Modifier) {
    val starts = remember(text) { mutableStateListOf(0) }
    val links = remember(text) { SmartContent.links(text) }
    val linkStyles = TextLinkStyles(style = SpanStyle(color = MaterialTheme.colorScheme.onSurface,
        textDecoration = TextDecoration.Underline))
    var nextOffset by remember(text) { mutableIntStateOf(text.length) }
    val density = LocalDensity.current
    val measure = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodyLarge.copy(
        textDirection = if (link) TextDirection.Ltr else TextDirection.Content)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val width = with(density) { (maxWidth - 24.dp).roundToPx().coerceAtLeast(1) }
            val height = with(density) { (maxHeight - 24.dp).roundToPx().coerceAtLeast(1) }
            val start = starts.last()
            val remaining = text.substring(start)
            val layout = measure.measure(AnnotatedString(remaining), style,
                constraints = Constraints(maxWidth = width))
            val visibleLines = (0 until layout.lineCount).takeWhile { layout.getLineBottom(it) <= height }.size
                .coerceAtLeast(1)
            val end = (start + layout.getLineEnd(visibleLines - 1)).coerceAtMost(text.length)
            Surface(border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxSize()) {
                val annotated = buildAnnotatedString {
                    append(text.substring(start, end))
                    for (target in links) {
                        val left = maxOf(start, target.start())
                        val right = minOf(end, target.end())
                        if (left < right) addLink(LinkAnnotation.Clickable(target.url(), linkStyles,
                            linkInteractionListener = { onLink(target.url()) }), left - start, right - start)
                    }
                }
                SelectionContainer {
                    Text(annotated, style = style, modifier = Modifier.padding(12.dp))
                }
            }
            // Keep the navigation controls outside the measured content region.
            androidx.compose.runtime.SideEffect { nextOffset = end }
        }
        if (starts.size > 1 || nextOffset < text.length) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(shape = XqrControlShape, enabled = starts.size > 1, onClick = { starts.removeAt(starts.lastIndex) }) {
                    Text(androidx.compose.ui.res.stringResource(R.string.previous_step))
                }
                Text(starts.size.toString(), modifier = Modifier.padding(top = 12.dp))
                TextButton(shape = XqrControlShape, enabled = nextOffset < text.length, onClick = {
                    if (nextOffset > starts.last() && nextOffset < text.length) starts.add(nextOffset)
                }) { Text(androidx.compose.ui.res.stringResource(R.string.next_step)) }
            }
        }
    }
}
