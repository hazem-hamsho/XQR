package com.secureqr.android

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Main-thread state shared by the preview and its Compose controls. */
@Stable
internal class ScannerControls {
    var ready by mutableStateOf(false)
        internal set
    var hasTorch by mutableStateOf(false)
        internal set
    var torchOn by mutableStateOf(false)
        internal set
    var lowLight by mutableStateOf(false)
        internal set
    var lightSuggestionDismissed by mutableStateOf(false)
        internal set
    internal var torchAction: ((Boolean) -> Unit)? = null

    fun turnLightOn() {
        if (ready && hasTorch) torchAction?.invoke(true)
    }

    fun turnLightOff() {
        dismissLightSuggestion()
        if (ready && hasTorch) torchAction?.invoke(false)
    }

    fun dismissLightSuggestion() {
        lightSuggestionDismissed = true
    }

    internal fun clear() {
        ready = false
        hasTorch = false
        torchOn = false
        lowLight = false
        torchAction = null
    }
}
