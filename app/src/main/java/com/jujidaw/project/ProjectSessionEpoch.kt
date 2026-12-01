package com.jujidaw.project

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Monotonic session epoch bumped whenever a project is loaded or reset to a clean blank slate,
 * allowing screen ViewModels across Create, Arrange, and Mix to clear transient caches cleanly.
 */
object ProjectSessionEpoch {
    private val _epoch = MutableStateFlow(0L)
    val epoch: StateFlow<Long> = _epoch.asStateFlow()

    fun bump(): Long {
        var next = 0L
        _epoch.update {
            next = it + 1L
            next
        }
        return next
    }
}
