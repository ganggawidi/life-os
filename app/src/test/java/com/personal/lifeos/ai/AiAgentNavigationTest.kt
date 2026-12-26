package com.personal.lifeos.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiAgentNavigationTest {

    @Test
    fun navigationBus_normalizesAndConsumesDestination() {
        AiNavigationBus.consume()
        assertNull(AiNavigationBus.pendingDestination.value)

        AiNavigationBus.navigateTo("  vault ")
        assertEquals("VAULT", AiNavigationBus.pendingDestination.value)

        AiNavigationBus.consume()
        assertNull(AiNavigationBus.pendingDestination.value)
    }
}
