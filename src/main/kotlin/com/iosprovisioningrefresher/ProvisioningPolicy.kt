package com.iosprovisioningrefresher

import java.time.Duration
import java.time.Instant

enum class RefreshReason {
    /** No profile exists for the bundle identifier. */
    MISSING,

    /** The profile's expiration date is in the past. */
    EXPIRED,

    /** The profile expires within the configured threshold. */
    EXPIRING_SOON,

    /** A connected physical device is not covered by the profile. */
    DEVICE_NOT_REGISTERED,
}

/** Pure decision logic: when does a profile need to be re-signed? */
object ProvisioningPolicy {

    /**
     * @param profile the best current profile for the bundle id, or null when none exists
     * @param connectedDeviceUdids UDIDs of connected physical devices, or null when unknown
     *        (device coverage is then not checked)
     */
    fun needsRefresh(
        profile: MobileProvisionProfile?,
        now: Instant,
        threshold: Duration,
        connectedDeviceUdids: Collection<String>?,
    ): RefreshReason? {
        if (profile == null) return RefreshReason.MISSING
        if (profile.isExpiredAt(now)) return RefreshReason.EXPIRED
        if (Duration.between(now, profile.expirationDate) < threshold) return RefreshReason.EXPIRING_SOON

        // Distribution-style profiles carry no device list; only development profiles do.
        if (connectedDeviceUdids != null && profile.provisionedDevices.isNotEmpty()) {
            val known = profile.provisionedDevices.toHashSet()
            if (connectedDeviceUdids.any { it !in known }) return RefreshReason.DEVICE_NOT_REGISTERED
        }
        return null
    }

    /**
     * Pure decision helper: which device should the skeleton build target so it gets
     * registered? Prefer a connected device the profile does not cover yet; otherwise any
     * connected device; otherwise none (generic destination, e.g. lifetime-only refresh).
     */
    fun destinationDevice(connected: List<String>, coveredDevices: Collection<String>?): String? =
        connected.firstOrNull { coveredDevices == null || it !in coveredDevices }
            ?: connected.firstOrNull()
}
