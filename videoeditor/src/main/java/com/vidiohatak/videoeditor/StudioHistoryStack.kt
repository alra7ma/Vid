package com.vidiohatak.videoeditor

import com.vidiohatak.domain.VideoStudioProjectState

class StudioHistoryStack(
    private val maxHistory: Int = 40
) {
    private val undoStack = ArrayDeque<VideoStudioProjectState>()
    private val redoStack = ArrayDeque<VideoStudioProjectState>()

    var currentState: VideoStudioProjectState = VideoStudioProjectState()
        private set

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun reset(initial: VideoStudioProjectState) {
        undoStack.clear()
        redoStack.clear()
        currentState = initial
    }

    fun replaceCurrent(next: VideoStudioProjectState) {
    if (next == currentState) return
    currentState = next
    redoStack.clear()
    }
    
    fun commit(next: VideoStudioProjectState): VideoStudioProjectState {
        if (next == currentState) return currentState
        undoStack.addLast(currentState)
        while (undoStack.size > maxHistory) {
            undoStack.removeFirst()
        }
        redoStack.clear()
        currentState = next
        return currentState
    }

    fun undo(): VideoStudioProjectState? {
        if (undoStack.isEmpty()) return null
        redoStack.addLast(currentState)
        currentState = undoStack.removeLast()
        return currentState
    }

    fun redo(): VideoStudioProjectState? {
        if (redoStack.isEmpty()) return null
        undoStack.addLast(currentState)
        currentState = redoStack.removeLast()
        return currentState
    }
}
