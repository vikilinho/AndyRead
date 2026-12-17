package com.andyread.domain.model

enum class ViewportScrollDirection {
    UP,
    DOWN
}

sealed class ReaderNavigationCommand(val commandId: Long) {
    class SeekToProgress(
        val progressFraction: Float,
        commandId: Long = System.nanoTime()
    ) : ReaderNavigationCommand(commandId)

    class JumpToUnit(
        val unitIndex: Int,
        val offsetFraction: Float = 0f,
        val anchor: String? = null,
        commandId: Long = System.nanoTime()
    ) : ReaderNavigationCommand(commandId)

    class JumpToHighlight(
        val highlightId: Long,
        val unitIndex: Int,
        val startOffset: Int,
        commandId: Long = System.nanoTime()
    ) : ReaderNavigationCommand(commandId)

    class JumpToSearchMatch(
        val unitIndex: Int,
        val query: String,
        val occurrenceInUnit: Int,
        commandId: Long = System.nanoTime()
    ) : ReaderNavigationCommand(commandId)

    class ScrollViewport(
        val direction: ViewportScrollDirection,
        commandId: Long = System.nanoTime()
    ) : ReaderNavigationCommand(commandId)
}
