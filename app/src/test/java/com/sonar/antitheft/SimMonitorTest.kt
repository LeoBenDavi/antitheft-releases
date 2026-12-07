package com.sonar.antitheft

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SimMonitorTest {

    @Test
    fun detectUnauthorizedSims_returnsEmptyWhenAllAuthorizedOrUnarmed() {
        val sim1 = SimSnapshot(subId = 10, slotIndex = 0, carrierName = "CarrierA", mccMnc = "310/260")
        val sim2 = SimSnapshot(subId = 20, slotIndex = 1, carrierName = "CarrierB", mccMnc = "310/410")

        assertTrue(SimMonitor.detectUnauthorizedSims(emptySet(), listOf(sim1)).isEmpty())
        assertTrue(SimMonitor.detectUnauthorizedSims(setOf("10"), emptyList()).isEmpty())
        assertTrue(SimMonitor.detectUnauthorizedSims(setOf("10", "20"), listOf(sim1, sim2)).isEmpty())
    }

    @Test
    fun detectUnauthorizedSims_detectsSwappedSim() {
        val authorizedSim = SimSnapshot(subId = 10, slotIndex = 0, carrierName = "CarrierA", mccMnc = "310/260")
        val swappedSim = SimSnapshot(subId = 99, slotIndex = 0, carrierName = "NewCarrier", mccMnc = "311/480")

        val detected = SimMonitor.detectUnauthorizedSims(
            authorizedSubIds = setOf("10"),
            activeSims = listOf(swappedSim)
        )
        assertEquals(1, detected.size)
        assertEquals(99, detected[0].subId)

        val dualSimSwap = SimMonitor.detectUnauthorizedSims(
            authorizedSubIds = setOf("10"),
            activeSims = listOf(authorizedSim, swappedSim)
        )
        assertEquals(1, dualSimSwap.size)
        assertEquals(99, dualSimSwap[0].subId)
    }
}
