package com.secureqr.android

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString

private fun ClipData.markSensitive(): ClipData = apply {
    description.extras = PersistableBundle(description.extras ?: PersistableBundle()).apply {
        putBoolean("android.content.extra.IS_SENSITIVE", true)
    }
}

/** Both native text selection and explicit Copy buttons suppress clipboard previews. */
@Suppress("DEPRECATION")
@Composable
internal fun XqrClipboardProvider(content: @Composable () -> Unit) {
    val platform = LocalClipboard.current
    val legacy = LocalClipboardManager.current
    val context = LocalContext.current
    val sensitiveClipboard = remember(platform) {
        object : Clipboard by platform {
            override suspend fun setClipEntry(clipEntry: ClipEntry?) {
                clipEntry?.clipData?.markSensitive()
                platform.setClipEntry(clipEntry)
            }
        }
    }
    val protectedLegacy = remember(legacy, context) {
        object : androidx.compose.ui.platform.ClipboardManager by legacy {
            override fun setText(annotatedString: AnnotatedString) {
                copyXqrText(context, annotatedString.text)
            }
            override fun setClip(clipEntry: ClipEntry?) {
                clipEntry?.clipData?.markSensitive()
                legacy.setClip(clipEntry)
            }
        }
    }
    CompositionLocalProvider(LocalClipboard provides sensitiveClipboard,
        LocalClipboardManager provides protectedLegacy, content = content)
}

internal fun copyXqrText(context: Context, text: String) {
    try {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        manager.setPrimaryClip(ClipData.newPlainText("XQR", text).markSensitive())
        if (Build.VERSION.SDK_INT <= 32) clipboardMessage(context, R.string.clipboard_copied)
    } catch (_: RuntimeException) { clipboardMessage(context, R.string.error_clipboard) }
}

/** Read only on the user's Paste action; do not resolve clipboard URIs or content providers. */
internal fun pasteXqrText(context: Context): CharSequence? = try {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = manager.primaryClip
    val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text else null
    if (text.isNullOrEmpty()) { clipboardMessage(context, R.string.clipboard_empty); null } else text
} catch (_: RuntimeException) { clipboardMessage(context, R.string.error_clipboard); null }

internal fun clipboardMessage(context: Context, resource: Int) {
    Toast.makeText(context, resource, Toast.LENGTH_SHORT).show()
}
