package com.jujidaw.project

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectSessionEpochTest {
    @Test
    fun bumpMonotonicallyIncrementsEpochForReactiveReset() {
        val initial = ProjectSessionEpoch.epoch.value
        val next1 = ProjectSessionEpoch.bump()
        val next2 = ProjectSessionEpoch.bump()

        assertEquals(initial + 1L, next1)
        assertEquals(initial + 2L, next2)
        assertEquals(next2, ProjectSessionEpoch.epoch.value)
        assertTrue(next2 > initial)
    }
}
