package com.andyread.ui.reader

import com.andyread.domain.model.ViewportScrollDirection
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VolumeKeyControllerTest {

    @Test
    fun `controller ignores volume keys when interception is disabled and emits when enabled`() = runTest {
        val controller = VolumeKeyController()
        val received = mutableListOf<ViewportScrollDirection>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            controller.events.collect { received += it }
        }

        assertFalse(controller.isInterceptionEnabled)
        assertFalse(controller.dispatch(ViewportScrollDirection.DOWN))
        assertTrue(received.isEmpty())

        controller.setInterceptionEnabled(true)
        assertTrue(controller.isInterceptionEnabled)
        assertTrue(controller.dispatch(ViewportScrollDirection.DOWN))
        assertTrue(controller.dispatch(ViewportScrollDirection.UP))
        assertEquals(
            listOf(ViewportScrollDirection.DOWN, ViewportScrollDirection.UP),
            received
        )

        controller.setInterceptionEnabled(false)
        assertFalse(controller.dispatch(ViewportScrollDirection.UP))
        assertEquals(2, received.size)
    }
}
