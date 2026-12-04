package com.secureqr.android

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.secureqr.core.PqcQr
import com.secureqr.core.SecureQr
import com.secureqr.core.SmartContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.SecureRandom

private const val PASSWORD_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
private const val MIN_NEW_PASSWORD_CODE_POINTS = 14
private val randomPasswordSource by lazy { SecureRandom() }

// One scheduler for the process, including requests from a recreated activity.
@OptIn(ExperimentalCoroutinesApi::class)
internal val cryptoDispatcher = Dispatchers.Default.limitedParallelism(1)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ColumnScope.CreateScreen(recipientCode: String, organizationName: String, organizationId: String, step: Int,
    onStep: (Int) -> Unit, onCreated: (Bitmap) -> Unit) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val content = remember { TextFieldState() }
    val password = remember { TextFieldState() }
    val confirmation = remember { TextFieldState() }
    var visible by remember { mutableStateOf(false) }
    var task by remember { mutableStateOf<Job?>(null) }
    var failure by remember { mutableStateOf<Int?>(null) }
    val settingsContext = androidx.compose.ui.platform.LocalContext.current
    var expiry by remember { mutableStateOf(MessageSettings.expiry(settingsContext)) }
    var editExpiry by remember { mutableStateOf(false) }
    val level = remember { MessageSettings.level(settingsContext) }
    if (editExpiry) androidx.compose.ui.window.Dialog(onDismissRequest={editExpiry=false},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().padding(24.dp).imePadding()) {
                ExpirySettingsScreen(expiry) { expiry=it; editExpiry=false }
            }
        }
    }
    val bytes = content.text.utf8ByteCount()
    val busy = task != null
    LaunchedEffect(step) { task?.cancel() }
    ObserveScreenExit {
        task?.cancel(); content.clearSecret(); password.clearSecret(); confirmation.clearSecret(); visible = false
    }
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
      val compact = maxHeight.value / androidx.compose.ui.platform.LocalDensity.current.fontScale < 360f
      Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
       Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 16.dp)) {
    FormStep(step + 1, 3)
    if (!compact) ScreenHeading(when (step) {
        0 -> R.string.create_title
        1 -> R.string.password_label
        else -> R.string.confirm_password_label
    })
    if (step == 0) {
        TextButton(onClick={editExpiry=true},enabled=!busy,shape=XqrControlShape) { Text(stringResource(R.string.expiry_title)) }
        XqrTextField(state = content, label = R.string.content_label, enabled = !busy,
            minHeight = if (compact) 80.dp else 132.dp,
            isError = failure != null || bytes > SecureQr.MAX_CONTENT_BYTES,
            lineLimits = if (compact) TextFieldLineLimits.MultiLine(1, 2) else TextFieldLineLimits.MultiLine(2, 4),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, autoCorrectEnabled = false),
            inputTransformation = InputTransformation.maxLength(SecureQr.MAX_CONTENT_BYTES * 2))
        if (bytes > SecureQr.MAX_CONTENT_BYTES * 4 / 5) Text(
            stringResource(R.string.content_bytes, bytes, SecureQr.MAX_CONTENT_BYTES),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        PasswordField(if (step == 1) password else confirmation,
            if (step == 1) R.string.password_label else R.string.confirm_password_label,
            !busy, visible, failure != null, onToggle = { visible = !visible })
        if (step == 1) {
            TextButton(shape = XqrControlShape, enabled = !busy, onClick = {
                val generated = generatePassword()
                password.setTextAndPlaceCursorAtEnd(generated)
                confirmation.setTextAndPlaceCursorAtEnd(generated)
                password.undoState.clearHistory(); confirmation.undoState.clearHistory()
                visible = true; failure = null
            }) { Text(stringResource(R.string.generate_password)) }
            if (!compact) Text(stringResource(R.string.new_password_minimum, MIN_NEW_PASSWORD_CODE_POINTS),
                style = MaterialTheme.typography.bodySmall)
        }
    }
    if (busy) StatusMessage(R.string.encrypting)
    failure?.let { ShowFormError(it) }
       }
    XqrAction(if (step < 2) R.string.next_step else R.string.create_code,
        Modifier.fillMaxWidth(), primary = true, enabled = !busy, onClick = {
            focus.clearFocus(force = true)
            val value = content.text.toString()
            failure = when {
                value.isEmpty() -> R.string.error_content_empty
                expiry.enabled && value.utf8ByteCount() > 392 -> R.string.expiry_content_limit
                value.utf8ByteCount() > SecureQr.MAX_CONTENT_BYTES -> R.string.error_content_length
                step >= 1 && password.text.isEmpty() -> R.string.error_password_empty
                step >= 1 && password.text.utf8ByteCount() > SecureQr.MAX_PASSWORD_BYTES -> R.string.error_password_length
                step >= 1 && Character.codePointCount(password.text, 0, password.text.length) <
                    MIN_NEW_PASSWORD_CODE_POINTS -> R.string.error_new_password_short
                step == 2 && !password.text.contentEquals(confirmation.text) -> R.string.error_password_match
                else -> null
            }
            if (failure == null) {
                if (step < 2) { onStep(step + 1); visible = false }
                else task = scope.launch {
                    val secret = password.text.copyChars()
                    try {
                        val bitmap = attempt { withContext(cryptoDispatcher) {
                            val deadline = expiry.deadline()
                            val code = if (level == 1024) OrganizationKeys.withPrivateKeys(settingsContext) { identities ->
                                val seed = identities.first { it.info.id == organizationId }.seed
                                com.secureqr.core.PqcQr1024.encryptExpiring(value, SmartContent.typeOf(value), secret,
                                    com.secureqr.core.PqcQr1024.publicKeyCode(seed), deadline)
                            } else PqcQr.encryptExpiring(value, SmartContent.typeOf(value), secret, recipientCode, deadline)
                            makeQrBitmap(code)
                        } }
                        if (bitmap == null) failure = R.string.error_create
                        else {
                            content.clearSecret(); password.clearSecret(); confirmation.clearSecret(); onCreated(bitmap)
                        }
                    } finally { secret.fill(Char.MIN_VALUE); task = null }
                }
            }
        })
      }
    }
}

@Composable
internal fun ColumnScope.UnlockScreen(code: String, onUnlocked: (SecureQr.Decoded, String, String) -> Unit) {
    val context = LocalContext.current
    val guard = remember(context, code) { UnlockAttemptGuard(context, code) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val password = remember { TextFieldState() }
    var showPassword by remember { mutableStateOf(false) }
    var task by remember { mutableStateOf<Job?>(null) }
    var failure by remember { mutableStateOf<Int?>(null) }
    var retryAt by remember(guard) { mutableStateOf<Long?>(null) }
    var seconds by remember(guard) { mutableLongStateOf(0L) }
    val busy = task != null
    fun showDeadline(deadline: Long) {
        retryAt = deadline
        seconds = secondsUntil(deadline)
    }

    LaunchedEffect(guard) {
        val initial = attempt { withContext(cryptoDispatcher) { guard.retryAt() } }
        if (initial == null) failure = R.string.error_unlock_state else showDeadline(initial)
    }
    LaunchedEffect(retryAt) {
        val deadline = retryAt ?: return@LaunchedEffect
        while (true) {
            val remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            seconds = roundedSeconds(remaining)
            if (remaining == 0L) break
            delay((remaining - 1L) % 1000L + 1L)
        }
    }
    ObserveScreenExit {
        task?.cancel()
        password.clearSecret()
        showPassword = false
    }

    Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    ScreenHeading(R.string.unlock_title)
    PasswordField(
        state = password,
        label = R.string.password_label,
        enabled = !busy,
        visible = showPassword,
        isError = failure != null,
        onToggle = { showPassword = !showPassword },
    )
    if (busy) StatusMessage(R.string.unlocking)
    failure?.let { ShowFormError(it) }
    if (seconds > 0L) {
        Text(
            text = stringResource(R.string.unlock_retry_in, seconds),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    }
    PrimaryAction(R.string.unlock, enabled = !busy && retryAt != null && seconds == 0L) {
        if (task == null && retryAt != null && seconds == 0L) {
            focus.clearFocus(force = true)
            failure = when {
                password.text.isEmpty() -> R.string.error_password_empty
                password.text.utf8ByteCount() > SecureQr.MAX_PASSWORD_BYTES ->
                    R.string.error_password_length
                else -> null
            }
            if (failure == null) {
                task = scope.launch {
                    val secret = password.text.copyChars()
                    password.clearSecret()
                    showPassword = false
                    try {
                        val result = attempt {
                            withContext(cryptoDispatcher) { guard.unlock(secret) }
                        }
                        when (result) {
                            is UnlockAttemptGuard.Result.Unlocked -> onUnlocked(result.decoded, result.organizationName, result.organizationId)
                            is UnlockAttemptGuard.Result.AuthenticationFailed -> {
                                showDeadline(result.retryAt)
                                failure = R.string.error_unlock
                            }
                            is UnlockAttemptGuard.Result.Waiting -> showDeadline(result.retryAt)
                            UnlockAttemptGuard.Result.Expired -> failure = R.string.message_expired
                            UnlockAttemptGuard.Result.KeyUnavailable -> failure = R.string.error_no_recipient_key
                            null -> failure = R.string.error_unlock
                        }
                    } finally {
                        secret.fill(Char.MIN_VALUE)
                        task = null
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun PasswordField(
    state: TextFieldState,
    @StringRes label: Int,
    enabled: Boolean,
    visible: Boolean,
    isError: Boolean,
    action: ImeAction = ImeAction.Done,
    onToggle: () -> Unit,
) {
    val context = LocalContext.current
    OutlinedSecureTextField(
        state = state,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        label = null,
        placeholder = { Text(stringResource(label), style = MaterialTheme.typography.bodySmall) },
        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
        textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = action,
        ),
        inputTransformation = InputTransformation.maxLength(SecureQr.MAX_PASSWORD_BYTES * 2),
        isError = isError,
        trailingIcon = {
          Row {
            IconButton(enabled = enabled && state.text.isNotEmpty(), onClick = {
                copyXqrText(context, state.text.toString())
            }) { Icon(painterResource(R.drawable.ic_copy), stringResource(R.string.copy_password), modifier = Modifier.size(18.dp)) }
            IconButton(enabled = enabled, onClick = {
                val pasted = pasteXqrText(context)
                if (pasted != null) {
                    val selection = state.selection
                    val length = state.text.length.toLong() - (selection.max - selection.min) + pasted.length
                    if (length > SecureQr.MAX_PASSWORD_BYTES * 2) clipboardMessage(context, R.string.clipboard_password_too_long)
                    else {
                        state.edit { replace(selection.min, selection.max, pasted.toString()) }
                        state.undoState.clearHistory()
                    }
                }
            }) { Icon(painterResource(R.drawable.ic_paste), stringResource(R.string.paste_password), modifier = Modifier.size(18.dp)) }
            IconButton(onClick = onToggle, enabled = enabled) {
                Icon(painterResource(if (visible) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                    stringResource(if (visible) R.string.hide_password else R.string.show_password),
                    modifier = Modifier.size(20.dp))
            }
          }
        },
    )
}

@Composable
private fun ShowFormError(@StringRes failure: Int) {
    val limit = when (failure) {
        R.string.error_content_length -> SecureQr.MAX_CONTENT_BYTES
        R.string.error_password_length -> SecureQr.MAX_PASSWORD_BYTES
        R.string.error_new_password_short -> MIN_NEW_PASSWORD_CODE_POINTS
        else -> null
    }
    StatusMessage(failure, isError = true, argument = limit)
}

private fun secondsUntil(deadline: Long): Long =
    roundedSeconds((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L))

private fun roundedSeconds(millis: Long): Long = if (millis == 0L) 0L else (millis - 1L) / 1000L + 1L

@OptIn(ExperimentalFoundationApi::class)
internal fun TextFieldState.clearSecret() {
    clearText()
    undoState.clearHistory()
}

internal fun CharSequence.copyChars() = CharArray(length) { this[it] }

internal fun CharSequence.utf8ByteCount(): Int {
    var bytes = 0
    var index = 0
    while (index < length) {
        val codePoint = Character.codePointAt(this, index)
        bytes += when {
            codePoint < 0x80 -> 1
            codePoint < 0x800 -> 2
            codePoint < 0x10000 -> 3
            else -> 4
        }
        index += Character.charCount(codePoint)
    }
    return bytes
}

internal fun generatePassword(): String =
    buildString(24) {
        repeat(5) { group ->
            if (group > 0) append('-')
            repeat(4) { append(PASSWORD_ALPHABET[randomPasswordSource.nextInt(PASSWORD_ALPHABET.length)]) }
        }
    }
