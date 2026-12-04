package com.iosprovisioningrefresher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Path
import java.time.Duration
import java.time.Instant

class ProvisioningPolicyTest {

    private val now: Instant = Instant.parse("2026-12-04T12:00:00Z")
    private val threshold: Duration = Duration.ofHours(24)

    private fun profile(
        expiration: String = "2026-12-11T09:00:00Z",
        devices: List<String> = listOf("00008120-001A2B3C4D5E6F78"),
    ) = MobileProvisionProfile(
        file = Path.of("test.mobileprovision"),
        uuid = "11111111-2222-3333-4444-555555555555",
        name = "test",
        applicationIdentifier = "ABCDE12345.com.tintelo.app",
        teamIdentifier = "ABCDE12345",
        expirationDate = Instant.parse(expiration),
        provisionedDevices = devices,
    )

    @Test
    fun `missing profile needs refresh`() {
        assertEquals(RefreshReason.MISSING, ProvisioningPolicy.needsRefresh(null, now, threshold, null))
    }

    @Test
    fun `expired profile needs refresh`() {
        val p = profile(expiration = "2026-12-01T09:00:00Z")
        assertEquals(RefreshReason.EXPIRED, ProvisioningPolicy.needsRefresh(p, now, threshold, null))
    }

    @Test
    fun `profile expiring within threshold needs refresh`() {
        val p = profile(expiration = "2026-12-05T00:00:00Z") // 12h left
        assertEquals(RefreshReason.EXPIRING_SOON, ProvisioningPolicy.needsRefresh(p, now, threshold, null))
    }

    @Test
    fun `healthy profile needs no refresh`() {
        val p = profile()
        assertNull(ProvisioningPolicy.needsRefresh(p, now, threshold, null))
    }

    @Test
    fun `connected device missing from profile needs refresh`() {
        val p = profile()
        val devices = listOf("00008120-FFFFFFFFFFFFFFFF")
        assertEquals(
            RefreshReason.DEVICE_NOT_REGISTERED,
            ProvisioningPolicy.needsRefresh(p, now, threshold, devices),
        )
    }

    @Test
    fun `registered connected device needs no refresh`() {
        val p = profile()
        val devices = listOf("00008120-001A2B3C4D5E6F78")
        assertNull(ProvisioningPolicy.needsRefresh(p, now, threshold, devices))
    }

    @Test
    fun `unknown devices skip the coverage check`() {
        val p = profile()
        assertNull(ProvisioningPolicy.needsRefresh(p, now, threshold, null))
    }

    @Test
    fun `profile without device list skips the coverage check`() {
        val p = profile(devices = emptyList())
        assertNull(ProvisioningPolicy.needsRefresh(p, now, threshold, listOf("00008120-FFFFFFFFFFFFFFFF")))
    }

    @Test
    fun `device coverage is matched case-insensitively`() {
        // Legacy 40-hex UDIDs (iPhone SE 1st gen) are lowercase in profiles and device lists.
        val p = profile(devices = listOf("141bd6af757c3c2ca459de0b86f70f46fdfb2209"))
        assertNull(ProvisioningPolicy.needsRefresh(p, now, threshold, listOf("141BD6AF757C3C2CA459DE0B86F70F46FDFB2209")))
    }

    @Test
    fun `build destination prefers an uncovered connected device`() {
        val connected = listOf("00008120-AAAAAAAAAAAAAAAA", "00008110-000809492E79801E")
        val covered = listOf("00008120-AAAAAAAAAAAAAAAA")

        assertEquals("00008110-000809492E79801E", ProvisioningPolicy.destinationDevice(connected, covered))
    }

    @Test
    fun `build destination falls back to any connected device`() {
        val connected = listOf("00008120-AAAAAAAAAAAAAAAA")

        assertEquals("00008120-AAAAAAAAAAAAAAAA", ProvisioningPolicy.destinationDevice(connected, listOf("00008120-AAAAAAAAAAAAAAAA")))
        assertEquals("00008120-AAAAAAAAAAAAAAAA", ProvisioningPolicy.destinationDevice(connected, null))
    }

    @Test
    fun `build destination is null without connected devices`() {
        assertNull(ProvisioningPolicy.destinationDevice(emptyList(), emptyList()))
    }
}
