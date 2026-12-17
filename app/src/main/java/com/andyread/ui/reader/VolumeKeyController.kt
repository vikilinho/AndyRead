package com.andyread.ui.reader

import com.andyread.domain.model.ViewportScrollDirection
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight bridge allowing [com.andyread.MainActivity] to forward physical Volume Up/Down
 * key events to the active [ReaderScreen] strictly when the user has enabled volume-key scrolling.
 */
class VolumeKeyController {
    private val interceptionEnabled = AtomicBoolean(false)
    private val _events = MutableSharedFlow<ViewportScrollDirection>(extraBufferCapacity = 8)
    val events: SharedFlow<ViewportScrollDirection> = _events.asSharedFlow()

    val isInterceptionEnabled: Boolean
        get() = interceptionEnabled.get()

    fun setInterceptionEnabled(enabled: Boolean) {
        interceptionEnabled.set(enabled)
    }

    fun dispatch(direction: ViewportScrollDirection): Boolean {
        if (!interceptionEnabled.get()) return false
        _events.tryEmit(direction)
        return true
    }
}
