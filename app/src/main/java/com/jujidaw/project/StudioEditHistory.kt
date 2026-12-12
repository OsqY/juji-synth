package com.jujidaw.project

/**
 * Bounded, session-only undo/redo stack for [StudioEditCommand] transactions.
 */
class StudioEditHistory(
    private val capacity: Int = 100,
) {
    private val undoStack = ArrayDeque<StudioEditCommand>()
    private val redoStack = ArrayDeque<StudioEditCommand>()

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    val undoCount: Int
        get() = undoStack.size

    val redoCount: Int
        get() = redoStack.size

    fun record(command: StudioEditCommand): Boolean {
        if (capacity <= 0 || command.before == command.after) return false
        undoStack.addLast(command)
        while (undoStack.size > capacity) {
            undoStack.removeFirst()
        }
        redoStack.clear()
        return true
    }

    fun undo(): StudioEditCommand? {
        val command = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(command)
        return command
    }

    fun redo(): StudioEditCommand? {
        val command = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(command)
        return command
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }
}
