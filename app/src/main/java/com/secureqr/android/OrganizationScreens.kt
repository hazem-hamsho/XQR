package com.secureqr.android

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ColumnScope.OrganizationListScreen(
    choosing: Boolean,
    onSelect: (OrganizationKeys.Info) -> Unit,
    onCreate: () -> Unit,
    onJoin: () -> Unit,
) {
    val app = LocalContext.current.applicationContext
    var memberships by remember { mutableStateOf<List<OrganizationKeys.Info>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var index by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var removal by remember { mutableStateOf<OrganizationKeys.Info?>(null) }
    var removing by remember { mutableStateOf(false) }
    var removalFailed by remember { mutableStateOf(false) }
    LaunchedEffect(app) {
        try { memberships = withContext(cryptoDispatcher) { OrganizationKeys.list(app) } }
        catch (_: Exception) { failed = true }
    }
    ScreenHeading(if (choosing) R.string.choose_organization else R.string.organizations_title)
    val candidate = removal
    if (!choosing && candidate != null) Dialog(
        onDismissRequest = { if (!removing) removal = null },
        properties = DialogProperties(
            dismissOnBackPress = !removing,
            dismissOnClickOutside = !removing,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
            Surface(modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(), shape = XqrControlShape,
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
              Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ScreenHeading(R.string.remove_organization)
                OrganizationIdentity(candidate.name, candidate.id)
                Text(stringResource(R.string.remove_organization_warning), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (removing) StatusMessage(R.string.organization_loading)
                if (removalFailed) StatusMessage(R.string.error_remove_organization, true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  XqrAction(R.string.cancel_action, Modifier.weight(1f), compact = true, enabled = !removing,
                    onClick = { removal = null })
                  XqrAction(R.string.remove_confirm, Modifier.weight(1f), primary = true, compact = true, enabled = !removing, onClick = {
                    removing = true; removalFailed = false
                    scope.launch {
                        try {
                            memberships = withContext(cryptoDispatcher) { OrganizationKeys.remove(app, candidate.id) }
                            removal = null
                        } catch (canceled: kotlinx.coroutines.CancellationException) { throw canceled }
                        catch (_: Exception) { removalFailed = true }
                        finally { removing = false }
                    }
                  })
                }
              }
            }
        }
    }
    if (!choosing) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        XqrAction(R.string.new_organization, Modifier.weight(1f), compact = true, onClick = onCreate)
        XqrAction(R.string.join_short, Modifier.weight(1f), compact = true, onClick = onJoin)
    }
    if (failed) StatusMessage(R.string.error_organization, true)
    else if (memberships == null) StatusMessage(R.string.organization_loading)
    else {
        val list = memberships.orEmpty()
        if (list.isEmpty()) Text(stringResource(if (choosing) R.string.no_organizations_for_creation else R.string.no_organizations))
        else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val size = ((maxHeight.value - 64f) / (88f * fontScale)).toInt().coerceIn(1, 4)
            val count = (list.size + size - 1) / size
            val current = index.coerceIn(0, count - 1)
            Column {
                list.drop(current * size).take(size).forEach { org ->
                    OrganizationRow(org, !removing, onClick = { onSelect(org) },
                        onRemove = if (choosing) null else ({ removal = org; removalFailed = false }))
                }
                if (count > 1) PageControls(current + 1, count,
                    onPrevious = { index = current - 1 }, onNext = { index = current + 1 })
            }
        }
    }
}

@Composable
internal fun ColumnScope.OrganizationDetailScreen(
    id: String,
    onCreateMessage: (OrganizationKeys.Info) -> Unit,
    onInvite: (OrganizationKeys.Info) -> Unit,
) {
    val app = LocalContext.current.applicationContext
    var info by remember(id) { mutableStateOf<OrganizationKeys.Info?>(null) }
    var failed by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) {
        try {
            info = withContext(cryptoDispatcher) { OrganizationKeys.list(app).first { it.id == id } }
        } catch (_: Exception) { failed = true }
    }
    val org = info
    if (failed) StatusMessage(R.string.error_organization, true)
    else if (org == null) StatusMessage(R.string.organization_loading)
    else {
        OrganizationIdentity(org.name, org.id, prominent = true)
        PrimaryAction(R.string.create_title) { onCreateMessage(org) }
        OutlinedAction(R.string.enrollment_title) { onInvite(org) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ColumnScope.NewOrganizationScreen(onCreated: (OrganizationKeys.Info) -> Unit) {
    val app = LocalContext.current.applicationContext
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val name = remember { TextFieldState() }
    var task by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    ObserveScreenExit { task?.cancel(); name.clearSecret() }
    Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    ScreenHeading(R.string.create_organization)
    XqrTextField(state = name, label = R.string.organization_name, enabled = task == null,
        minHeight = 96.dp, lineLimits = TextFieldLineLimits.SingleLine,
        inputTransformation = InputTransformation.maxLength(80))
    error?.let { StatusMessage(it, true) }
    if (task != null) StatusMessage(R.string.organization_loading)
    }
    PrimaryAction(R.string.new_organization, enabled = task == null) {
        focus.clearFocus(force = true)
        val value = name.text.toString().trim()
        if (value.isBlank() || value.toByteArray(Charsets.UTF_8).size > 80) {
            error = R.string.error_organization_name
        } else task = scope.launch {
            try {
                val created = attempt { withContext(cryptoDispatcher) { OrganizationKeys.create(app, value) } }
                if (created == null) error = R.string.error_organization else onCreated(created)
            } finally { task = null }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OrganizationRow(org: OrganizationKeys.Info, enabled: Boolean,
    onClick: () -> Unit, onRemove: (() -> Unit)?) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val ink = if (pressed) Color(0xFF080808) else Color.White
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val removeLabel = stringResource(R.string.remove_organization)
    Row(Modifier.fillMaxWidth().background(if (pressed) Color.White else Color.Transparent)
        .drawBehind { drawLine(Color(0xFF414141), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
        .combinedClickable(enabled = enabled, interactionSource = interaction, indication = null,
            onClick = onClick, onLongClick = onRemove,
            onLongClickLabel = if (onRemove != null) removeLabel else null)
        .heightIn(min = 88.dp).padding(vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(org.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.SansSerif,
                    fontSize = 18.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold), color = ink)
            Text(organizationReference(org.id), maxLines = 1,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.SansSerif,
                    letterSpacing = .8.sp, textDirection = TextDirection.Ltr),
                color = if (pressed) ink else Color(0xFF848484))
        }
        Text(if (rtl) "‹" else "›", style = MaterialTheme.typography.titleLarge,
            color = if (pressed) ink else Color(0xFF929292))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ColumnScope.EnrollmentScreen(org: OrganizationKeys.Info, step: Int, onStep: (Int) -> Unit,
    onEnrollment: (Bitmap) -> Unit) {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val password = remember { TextFieldState() }
    val confirmation = remember { TextFieldState() }
    var task by remember { mutableStateOf<Job?>(null) }
    var visible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(step) { task?.cancel() }
    ObserveScreenExit {
        task?.cancel(); password.clearSecret(); confirmation.clearSecret(); visible = false
    }
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
      val compact = maxHeight.value / LocalDensity.current.fontScale < 360f
      Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
       Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 16.dp)) {
    FormStep(step + 1, 2)
    if (!compact) ScreenHeading(R.string.enrollment_title)
    PasswordField(if (step == 0) password else confirmation,
        if (step == 0) R.string.enrollment_password else R.string.confirm_password_label,
        task == null, visible, error != null, onToggle = { visible = !visible })
    if (step == 0) {
        TextButton(shape = XqrControlShape, enabled = task == null, onClick = {
            val generated = generatePassword()
            password.setTextAndPlaceCursorAtEnd(generated)
            confirmation.setTextAndPlaceCursorAtEnd(generated)
            password.undoState.clearHistory(); confirmation.undoState.clearHistory(); visible = true
        }) { Text(stringResource(R.string.generate_password)) }
        if (!compact) Text(stringResource(R.string.new_password_minimum, 14), style = MaterialTheme.typography.bodySmall)
    } else Text(stringResource(R.string.enrollment_warning_short), style = MaterialTheme.typography.bodySmall)
    error?.let { StatusMessage(it, true) }
    if (task != null) StatusMessage(R.string.organization_loading)
       }
    XqrAction(if (step == 0) R.string.next_step else R.string.create_enrollment,
        Modifier.fillMaxWidth(), primary = true, enabled = task == null, onClick = {
            focus.clearFocus(force = true)
            error = when {
                Character.codePointCount(password.text, 0, password.text.length) < 14 ||
                    password.text.utf8ByteCount() > 256 -> R.string.error_enrollment_password
                step == 1 && !password.text.contentEquals(confirmation.text) -> R.string.error_password_match
                else -> null
            }
            if (error == null) {
                if (step == 0) { onStep(step + 1); visible = false }
                else task = scope.launch {
                    val secret = password.text.copyChars()
                    try {
                        val bitmap = attempt { withContext(cryptoDispatcher) {
                            makeQrBitmap(OrganizationKeys.enrollment(app, org.id, secret))
                        } }
                        if (bitmap == null) error = R.string.error_organization
                        else { password.clearSecret(); confirmation.clearSecret(); onEnrollment(bitmap) }
                    } finally { secret.fill(Char.MIN_VALUE); task = null }
                }
            }
        })
      }
    }
}

@Composable
internal fun ColumnScope.JoinOrganizationScreen(code: String, onJoined: (OrganizationKeys.Info) -> Unit) {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val guard = remember(code) { UnlockAttemptGuard(app, code) }
    val password = remember { TextFieldState() }
    var task by remember { mutableStateOf<Job?>(null) }
    var visible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var ready by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    var deadline by remember { mutableLongStateOf(0L) }
    LaunchedEffect(guard) {
        val initial = attempt { withContext(cryptoDispatcher) { guard.retryAt() } }
        if (initial == null) error = R.string.error_unlock_state
        else { deadline = initial; ready = true }
    }
    LaunchedEffect(deadline) {
        do {
            seconds = ((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L) + 999L).div(1000L)
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            if (seconds > 0) delay(250)
        } while (seconds > 0)
    }
    ObserveScreenExit { task?.cancel(); password.clearSecret(); visible = false }
    Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    ScreenHeading(R.string.join_organization, R.string.join_organization_description)
    if (task != null) StatusMessage(R.string.organization_loading)
    PasswordField(password, R.string.enrollment_password, task == null, visible, error != null,
        onToggle = { visible = !visible })
    if (seconds > 0) Text(stringResource(R.string.unlock_retry_in, seconds))
    error?.let { StatusMessage(it, true) }
    }
    PrimaryAction(R.string.join_organization, enabled = ready && task == null && seconds == 0) {
        focus.clearFocus(force = true)
        if (password.text.isEmpty() || password.text.utf8ByteCount() > 256) {
            error = R.string.error_enrollment_password
        } else task = scope.launch {
            val secret = password.text.copyChars()
            password.clearSecret()
            try {
                val joined = withContext(cryptoDispatcher) {
                    guard.authenticate { OrganizationKeys.join(app, code, secret) }
                }
                onJoined(joined)
            } catch (retry: UnlockAttemptGuard.RetryRequired) {
                deadline = retry.retryAt; error = R.string.error_enrollment_open
            } catch (canceled: kotlinx.coroutines.CancellationException) { throw canceled }
            catch (_: Exception) { error = R.string.error_enrollment_open }
            finally { secret.fill(Char.MIN_VALUE); task = null }
        }
    }
}

@Composable
internal fun PageControls(page: Int, count: Int, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(shape = XqrControlShape, onClick = onPrevious, enabled = page > 1) { Text(stringResource(R.string.previous_step)) }
        Text(stringResource(R.string.page_number, page, count), modifier = Modifier.padding(top = 12.dp),
            style = MaterialTheme.typography.labelMedium)
        TextButton(shape = XqrControlShape, onClick = onNext, enabled = page < count) { Text(stringResource(R.string.next_step)) }
    }
}
