package com.iosprovisioningrefresher

import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import java.nio.file.Path
import java.time.Instant
import java.time.format.DateTimeFormatter

sealed interface RefreshResult {
    val bundleId: String

    /** No work was needed or possible (e.g. no physical device connected); nothing to report. */
    data class Skipped(override val bundleId: String, val detail: String) : RefreshResult

    /** A valid profile exists and nothing had to be done. */
    data class Ok(override val bundleId: String, val profile: MobileProvisionProfile) : RefreshResult

    /** A fresh profile was issued via the skeleton Xcode project. */
    data class Refreshed(
        override val bundleId: String,
        val profile: MobileProvisionProfile,
        /** False when xcodebuild reused the existing profile instead of issuing a new one. */
        val issuedNew: Boolean,
        /** Connected devices the new profile still does not cover (rare; device limits etc.). */
        val missingDevices: List<String> = emptyList(),
    ) : RefreshResult

    /**
     * The profile could not be refreshed. [stillValidUntil] is set when a usable profile
     * exists anyway (the launch can continue); null when the deployment would fail.
     */
    data class Failed(
        override val bundleId: String,
        val reason: RefreshReason,
        val message: String,
        val logFile: Path?,
        val stillValidUntil: Instant?,
    ) : RefreshResult
}

/**
 * Decides whether profiles need re-signing and performs the refresh through the
 * generated skeleton Xcode project. Holds small per-project caches so the common
 * "profile is fine" path costs a few milliseconds and no subprocesses.
 */
@Service(Service.Level.PROJECT)
class ProvisioningRefresherService(private val project: Project) {

    private val store = ProvisioningProfileStore()
    private val targetsCache = java.util.concurrent.ConcurrentHashMap<String, CachedTargets>()
    private val failureCooldowns = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private data class CachedTargets(val targets: List<IosAppTarget>, val cachedAt: Long)

    /** Cheap, cached existence check used to decide whether the before-launch task applies. */
    fun hasIosTarget(): Boolean {
        val baseDir = project.basePath?.let { Path.of(it) } ?: return false
        return targets(baseDir, RefresherOverrides.load(baseDir)).isNotEmpty()
    }

    /**
     * @param preferredDeviceUdid the device selected in Rider's device selector, when known.
     *        Only this device is checked/registered then; unrelated paired devices (Apple
     *        Watch, Apple TV, other phones) are ignored and never consume device slots.
     * @param deviceOsVersion the selected device's OS version (e.g. `15.8.8`), used to pick
     *        a toolchain that can still talk to legacy (pre-iOS 17) devices.
     */
    fun ensureFreshProfiles(
        progress: (String) -> Unit = {},
        preferredDeviceUdid: String? = null,
        deviceOsVersion: String? = null,
    ): List<RefreshResult> {
        val baseDir = project.basePath?.let { Path.of(it) } ?: return emptyList()
        val overrides = RefresherOverrides.load(baseDir)
        return targets(baseDir, overrides).map { ensureFresh(it, overrides, preferredDeviceUdid, deviceOsVersion, progress) }
    }

    private fun ensureFresh(
        target: IosAppTarget,
        overrides: RefresherOverrides,
        preferredDeviceUdid: String?,
        deviceOsVersion: String?,
        progress: (String) -> Unit,
    ): RefreshResult {
        val bundleId = target.bundleId

        // Only the selected device matters when Rider tells us about it; otherwise fall
        // back to currently reachable physical devices. No connected device -> no profile
        // work at all (simulator runs, plugged-out machines).
        val devices: List<String>? = preferredDeviceUdid?.let { listOf(it) }
            ?: DeviceEnumerator.connectedDeviceUdids()
        if (devices != null && devices.isEmpty()) {
            return RefreshResult.Skipped(bundleId, "no physical iOS device connected")
        }

        val now = Instant.now()
        val profile = store.bestProfileFor(bundleId, now)

        // Fast path: expiry, existence, and selected-device coverage - file reads only.
        val reason = ProvisioningPolicy.needsRefresh(profile, now, overrides.threshold, devices)
        if (reason == null && profile != null) {
            log.info("Provisioning profile for $bundleId is valid until ${profile.expirationDate} (UUID ${profile.uuid})")
            return RefreshResult.Ok(bundleId, profile)
        }
        val refreshReason = reason ?: return RefreshResult.Ok(bundleId, profile!!)

        // Do not hammer Apple's services when a refresh attempt just failed.
        val lastFailure = failureCooldowns[bundleId]
        if (lastFailure != null && System.currentTimeMillis() - lastFailure < FAILURE_COOLDOWN_MS) {
            return RefreshResult.Failed(
                bundleId, refreshReason, "A refresh attempt failed moments ago; skipping retry for now.",
                logFile = null, stillValidUntil = profile?.expirationDate,
            )
        }

        log.info("Refreshing provisioning profile for $bundleId (reason: $refreshReason)")
        progress("Refreshing iOS provisioning profile for $bundleId\u2026")

        // When a stale-but-valid profile exists, take it out of the way first: Xcode would
        // otherwise reuse it and never register missing devices or extend the lifetime.
        // It is restored below if the refresh fails, so a working profile is never lost.
        val stashed = profile?.let { store.moveAside(it) }

        return try {
            val supportDir = supportDir()
            val skeletonDir = SkeletonProject.ensure(supportDir)
            val logFile = supportDir.resolve("logs")
                .resolve("xcodebuild-$bundleId-${LOG_TIMESTAMP.format(now)}.log")
            val team = overrides.developmentTeam
                ?: profile?.teamIdentifier
                ?: SigningTeamFinder.developmentTeamId()

            // Xcode registers devices only when they are a concrete build destination.
            val destinationDevice = ProvisioningPolicy.destinationDevice(
                devices.orEmpty(), profile?.provisionedDevices
            )

            // Xcode 27's device stack supports iOS 17+ only. Legacy devices (iOS 15/16)
            // need an older side-by-side Xcode for registration; if the default toolchain
            // fails anyway, retry with the legacy one.
            val legacyDeveloperDir = LegacyXcode.developerDir()
            val deviceMajor = deviceOsVersion?.substringBefore('.')?.toIntOrNull()
            val prefersLegacy = deviceMajor != null && deviceMajor < 17
            var developerDir = if (prefersLegacy) legacyDeveloperDir else null
            if (prefersLegacy && legacyDeveloperDir == null) {
                log.info("Device runs iOS $deviceOsVersion but no legacy Xcode (<= 26) is installed")
            }

            var result = SkeletonProject.build(
                skeletonDir = skeletonDir,
                bundleId = bundleId,
                developmentTeam = team,
                xcodeProjectPath = overrides.xcodeProjectPath,
                logFile = logFile,
                destinationDeviceId = destinationDevice,
                developerDir = developerDir,
            )

            if (result.exitCode != 0 && legacyDeveloperDir != null && developerDir == null) {
                log.info("xcodebuild failed with the default Xcode; retrying with legacy Xcode at $legacyDeveloperDir")
                progress("Retrying with legacy Xcode\u2026")
                developerDir = legacyDeveloperDir
                result = SkeletonProject.build(
                    skeletonDir = skeletonDir,
                    bundleId = bundleId,
                    developmentTeam = team,
                    xcodeProjectPath = overrides.xcodeProjectPath,
                    logFile = logFile,
                    destinationDeviceId = destinationDevice,
                    developerDir = developerDir,
                )
            }
            if (developerDir != null) {
                log.info("Skeleton build used legacy Xcode: ${developerDir.parent.parent.fileName}")
            }

            if (result.exitCode != 0) {
                stashed?.let { store.restore(it) }
                failureCooldowns[bundleId] = System.currentTimeMillis()
                val tail = result.output.lines().takeLast(12).joinToString("\n")
                RefreshResult.Failed(
                    bundleId, refreshReason, "xcodebuild failed (exit ${result.exitCode}):\n$tail",
                    logFile, profile?.expirationDate,
                )
            } else {
                store.moveExpiredAside(bundleId)
                val fresh = store.bestProfileFor(bundleId)
                if (fresh == null) {
                    stashed?.let { store.restore(it) }
                    failureCooldowns[bundleId] = System.currentTimeMillis()
                    RefreshResult.Failed(
                        bundleId, refreshReason, "xcodebuild succeeded but no valid profile was found.",
                        logFile, profile?.expirationDate,
                    )
                } else {
                    failureCooldowns.remove(bundleId)
                    val issuedNew = profile?.uuid != fresh.uuid
                    val missingDevices = devices
                        ?.filter { fresh.hasDeviceList && !fresh.covers(it) }
                        .orEmpty()
                    log.info(
                        if (issuedNew) "Issued fresh profile for $bundleId: UUID ${fresh.uuid}, expires ${fresh.expirationDate}"
                        else "Reused existing profile for $bundleId: UUID ${fresh.uuid}, expires ${fresh.expirationDate}"
                    )
                    RefreshResult.Refreshed(bundleId, fresh, issuedNew, missingDevices)
                }
            }
        } catch (e: ProcessCanceledException) {
            stashed?.let { store.restore(it) }
            throw e
        } catch (t: Throwable) {
            stashed?.let { store.restore(it) }
            failureCooldowns[bundleId] = System.currentTimeMillis()
            log.warn("Provisioning refresh failed for $bundleId", t)
            RefreshResult.Failed(
                bundleId, refreshReason, t.message ?: t.javaClass.simpleName,
                logFile = null, stillValidUntil = profile?.expirationDate,
            )
        }
    }

    private fun targets(baseDir: Path, overrides: RefresherOverrides): List<IosAppTarget> {
        val cacheKey = baseDir.toString()
        val now = System.currentTimeMillis()
        targetsCache[cacheKey]?.let { cached ->
            if (now - cached.cachedAt < TARGETS_CACHE_MS) return cached.targets
        }
        val targets = IosAppTargetScanner.scan(baseDir, overrides.bundleId)
        targetsCache[cacheKey] = CachedTargets(targets, now)
        return targets
    }

    private fun supportDir(): Path =
        Path.of(System.getProperty("user.home"), "Library", "Application Support", SUPPORT_DIR_NAME)

    companion object {
        const val SUPPORT_DIR_NAME = "iOSProvisioningRefresher"
        const val FAILURE_COOLDOWN_MS = 5 * 60 * 1000L
        const val TARGETS_CACHE_MS = 60 * 1000L

        private val LOG_TIMESTAMP: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(java.time.ZoneId.systemDefault())
        private val log = logger<ProvisioningRefresherService>()

        fun getInstance(project: Project): ProvisioningRefresherService = project.service()
    }
}
