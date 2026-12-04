package com.secureqr.android

import androidx.annotation.StringRes
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun AppLockSettingsScreen(lock: AppLockController) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight.value / LocalDensity.current.fontScale < 360f
        val state = stringResource(if (lock.enabled) R.string.app_lock_enabled else R.string.app_lock_disabled)
        val available = !lock.busy && lock.error != AppLockError.STORAGE
        fun requestChange() { if (lock.enabled) lock.disable() else lock.enable() }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 20.dp)) {
                ScreenHeading(R.string.app_lock_title)
                Row(Modifier.fillMaxWidth()
                    .drawBehind {
                        val stroke = 1.dp.toPx()
                        drawLine(Color(0xFF535353), Offset.Zero, Offset(size.width, 0f), stroke)
                        drawLine(Color(0xFF535353), Offset(0f, size.height), Offset(size.width, size.height), stroke)
                    }
                    .toggleable(value = lock.enabled, enabled = available, role = Role.Switch,
                        onValueChange = { requestChange() })
                    .semantics { stateDescription = state; liveRegion = LiveRegionMode.Polite }
                    .heightIn(min = 64.dp).padding(vertical = if (compact) 10.dp else 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.app_lock_phone_authentication),
                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Box(Modifier.size(38.dp, 22.dp)
                        .background(if (lock.enabled) Color.White else Color.Transparent)
                        .border(1.dp, if (lock.enabled) Color.White else Color(0xFF777777))) {
                        Box(Modifier.align(if (lock.enabled) androidx.compose.ui.AbsoluteAlignment.CenterLeft
                            else androidx.compose.ui.AbsoluteAlignment.CenterRight)
                            .padding(horizontal = 3.dp).size(14.dp)
                            .background(if (lock.enabled) Color(0xFF080808) else Color(0xFF999999)))
                    }
                }
                if (!compact) Text(stringResource(R.string.app_lock_description),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            lock.error?.takeUnless { it == AppLockError.CANCELED }?.let { StatusMessage(lockErrorText(it), true) }
            if (lock.busy) Text(stringResource(R.string.app_lock_authenticating),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            PrimaryAction(if (lock.enabled) R.string.app_lock_disable else R.string.app_lock_enable,
                available, ::requestChange)
        }
    }
}

@Composable
internal fun AppLockedScreen(lock: AppLockController) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val compact = maxHeight.value / LocalDensity.current.fontScale < 420f
    Column(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            XqrWordmark()
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 360.dp).fillMaxWidth().padding(vertical = if (compact) 0.dp else 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!compact) BiometricMark(lock.busy)
                Text(stringResource(if (lock.busy) R.string.app_lock_authenticating else R.string.app_lock_locked),
                    style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().semantics { heading(); liveRegion = LiveRegionMode.Polite })
                if (!compact) Text(stringResource(R.string.app_lock_unlock_description),
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        lock.error?.takeUnless { it == AppLockError.CANCELED }?.let { StatusMessage(lockErrorText(it), true) }
        PrimaryAction(R.string.app_lock_unlock, !lock.busy && lock.error != AppLockError.STORAGE) { lock.unlock() }
    }
    }
}

@Composable
private fun BiometricMark(authenticating: Boolean) {
    // Compose's animation clock honors the platform animator duration scale, including zero.
    val alpha = if (authenticating) {
        val motion = rememberInfiniteTransition(label = "authentication-mark")
        val opacity by motion.animateFloat(.55f, 1f,
            infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "authentication-opacity")
        opacity
    } else 1f
    Icon(painterResource(R.drawable.ic_biometric_mark), contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.size(60.dp).graphicsLayer { this.alpha = alpha })
}

@StringRes
private fun lockErrorText(error: AppLockError): Int = when (error) {
    AppLockError.NOT_CONFIGURED -> R.string.app_lock_not_configured
    AppLockError.AUTH_FAILED -> R.string.app_lock_auth_failed
    AppLockError.CANCELED -> R.string.app_lock_canceled
    AppLockError.STORAGE -> R.string.app_lock_storage_error
    AppLockError.UNAVAILABLE -> R.string.app_lock_unavailable
}
