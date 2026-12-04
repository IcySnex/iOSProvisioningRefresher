package com.iosprovisioningrefresher

/**
 * Lists UDIDs of physical iOS devices currently connected to the Mac.
 * Result is cached briefly so repeated launches do not pay for `xcrun` twice.
 */
object DeviceEnumerator {

    private const val CACHE_MS = 5 * 60 * 1000L

    // Hardware UDIDs: 8-16 hex pairs (modern) or 40 hex chars (legacy).
    private val UDID_RE = Regex("\\b[0-9A-Fa-f]{8}-[0-9A-Fa-f]{16}\\b|\\b[0-9A-Fa-f]{40}\\b")

    @Volatile
    private var cachedAt: Long = 0

    @Volatile
    private var cached: List<String>? = null

    /**
     * @return connected device UDIDs, or null when devices cannot be determined
     *         (device coverage checks are then skipped rather than blocking the launch).
     */
    fun connectedDeviceUdids(): List<String>? {
        val now = System.currentTimeMillis()
        cached?.let { if (now - cachedAt < CACHE_MS) return it }
        val result = query()
        cached = result
        cachedAt = now
        return result
    }

    private fun query(): List<String>? = try {
        val cmd = Shell.run("xcrun", listOf("devicectl", "list", "devices"), timeoutMs = 10_000)
        if (cmd.exitCode != 0) {
            null
        } else {
            cmd.stdout.lines()
                .filter { isDeployableDeviceLine(it) }
                .mapNotNull { line -> udidIn(line)?.uppercase() }
                .distinct()
        }
    } catch (_: Exception) {
        null
    }

    /**
     * A device is only worth checking when it can actually be deployed to right now:
     * a physical iPhone/iPad/iPod that is currently reachable. Simulators, Apple Watch,
     * Apple TV and disconnected/unavailable devices are ignored - they can never appear
     * in an iOS app's provisioning profile and would trigger pointless re-signing.
     */
    internal fun isDeployableDeviceLine(line: String): Boolean {
        if (!UDID_RE.containsMatchIn(line)) return false
        return NOT_DEPLOYABLE_RE.containsMatchIn(line).not()
    }

    /** The hardware UDID (8-16 hex pairs or legacy 40-hex) found in a devicectl line, if any. */
    internal fun udidIn(line: String): String? = UDID_RE.find(line)?.value

    private val NOT_DEPLOYABLE_RE =
        Regex("(?i)simulated|unavailable|shutdown|watch|appletv|apple tv")
}
