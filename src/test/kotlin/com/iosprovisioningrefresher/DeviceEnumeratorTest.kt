package com.iosprovisioningrefresher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceEnumeratorTest {

    private val connectedPhone =
        "Kevin's iPhone                                  00008132-001A05390C39001C (UDID)              connected           iPhone 15 Pro (iPhone16,1)                             physical"
    private val availablePhone =
        "Kevin's iPhone                                  00008132-001A05390C39001C (UDID)              available           iPhone 15 Pro (iPhone16,1)                             physical"
    private val unpluggedPhone =
        "Kevin's iPhone                                  00008110-000809492E79801E (UDID)              unavailable          iPhone 13 Pro (iPhone14,2)                              physical"
    private val appleTv =
        "Kevins Schlafzimmer                             00008110-00063C6936A0401E (UDID)              unavailable          Apple TV 4K (3rd generation) (AppleTV14,1)              physical"
    private val watch =
        "Kevin's Apple Watch                             00008310-001A034921C2601E (UDID)              available (paired)   Watch7,8"
    private val simulator =
        "iPhone 17 Pro (26.5)                            B82C08A1-E3D1-4F93-AD8A-30FB3FD37AAA (UDID)   shutdown             iPhone 17 Pro (iPhone18,1)                              simulated"

    @Test
    fun `connected and available phones are deployable`() {
        assertTrue(DeviceEnumerator.isDeployableDeviceLine(connectedPhone))
        assertTrue(DeviceEnumerator.isDeployableDeviceLine(availablePhone))
    }

    @Test
    fun `unplugged devices are not deployable`() {
        assertFalse(DeviceEnumerator.isDeployableDeviceLine(unpluggedPhone))
    }

    @Test
    fun `apple watch and apple tv are never part of an ios app profile`() {
        assertFalse(DeviceEnumerator.isDeployableDeviceLine(watch))
        assertFalse(DeviceEnumerator.isDeployableDeviceLine(appleTv))
    }

    @Test
    fun `simulators are not deployable`() {
        assertFalse(DeviceEnumerator.isDeployableDeviceLine(simulator))
    }

    @Test
    fun `header and non-device lines are not deployable`() {
        assertFalse(DeviceEnumerator.isDeployableDeviceLine("Name                                 Hostname"))
        assertFalse(DeviceEnumerator.isDeployableDeviceLine("---  ---"))
        assertFalse(DeviceEnumerator.isDeployableDeviceLine("Devices:"))
    }

    @Test
    fun `udid extraction keeps hardware format only`() {
        assertEquals("00008132-001A05390C39001C", DeviceEnumerator.udidIn(connectedPhone))
        assertEquals(null, DeviceEnumerator.udidIn("no device here"))
    }
}
