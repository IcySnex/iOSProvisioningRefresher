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
        if (cmd.exitCode != 0) null else UDID_RE.findAll(cmd.output).map { it.value.uppercase() }.distinct().toList()
    } catch (_: Exception) {
        null
    }
}
