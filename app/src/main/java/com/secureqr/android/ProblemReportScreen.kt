package com.secureqr.android

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.secureqr.core.DiagnosticLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ProblemReportScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val text = remember { TextFieldState() }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val chooser = stringResource(R.string.report_share)
    ObserveScreenExit { text.clearSecret(); onClose() }
    Dialog(onDismissRequest = { if (!busy) onClose() }, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
                .padding(horizontal = 28.dp, vertical = 20.dp)) {
                val compact = maxHeight.value / LocalDensity.current.fontScale < 480f
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 20.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("XQR / SUPPORT", style = MaterialTheme.typography.labelSmall, color = Color(0xFF999999))
                        Icon(painterResource(R.drawable.ic_support), contentDescription = null,
                            modifier = Modifier.size(28.dp), tint = Color.White)
                    }
                    Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 16.dp)) {
                        ScreenHeading(R.string.report_title)
                        if (!compact) Text(stringResource(R.string.report_hint), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        XqrTextField(text, R.string.report_description, !busy,
                            if (compact) 96.dp else 180.dp,
                            TextFieldLineLimits.MultiLine(2, if (compact) 3 else 5),
                            InputTransformation.maxLength(2000))
                    }
                    if (failed) StatusMessage(R.string.report_error, true)
                    if (busy) Text(stringResource(R.string.report_preparing), style = MaterialTheme.typography.bodySmall)
                    if (!compact) Surface(Modifier.fillMaxWidth(), shape = XqrControlShape,
                        color = Color(0xFF101010), border = BorderStroke(1.dp, Color(0xFF414141))) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.report_attachment), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.report_privacy), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        XqrAction(R.string.cancel_action, Modifier.weight(1f), compact = true, enabled = !busy, onClick = onClose)
                        XqrAction(R.string.report_share, Modifier.weight(2f), primary = true, compact = true,
                            enabled = !busy && text.text.isNotBlank(), onClick = {
                                focus.clearFocus(force = true); busy = true; failed = false
                                val description = text.text.toString()
                                scope.launch {
                                    try {
                                        val send = withContext(Dispatchers.IO) { SupportDiagnostics.shareIntent(context.applicationContext, description) }
                                        SupportDiagnostics.event(DiagnosticLog.Event.REPORT_SHARE)
                                        context.startActivity(Intent.createChooser(send, chooser)); onClose()
                                    } catch (canceled: kotlinx.coroutines.CancellationException) { throw canceled }
                                    catch (error: Exception) { SupportDiagnostics.failure(DiagnosticLog.Event.OPERATION_FAILED, error); failed = true }
                                    finally { busy = false }
                                }
                            })
                    }
                }
            }
        }
    }
}
