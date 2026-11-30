package com.melodia.app.data.local.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkMonitorTest {

    @Test
    fun `isCapabilitiesOnline requires both internet and validated capabilities`() {
        assertTrue(NetworkMonitor.isCapabilitiesOnline(hasInternetCapability = true, hasValidatedCapability = true))
        assertFalse(NetworkMonitor.isCapabilitiesOnline(hasInternetCapability = true, hasValidatedCapability = false))
        assertFalse(NetworkMonitor.isCapabilitiesOnline(hasInternetCapability = false, hasValidatedCapability = true))
        assertFalse(NetworkMonitor.isCapabilitiesOnline(hasInternetCapability = false, hasValidatedCapability = false))
    }
}
