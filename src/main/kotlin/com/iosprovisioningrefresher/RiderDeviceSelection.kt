package com.iosprovisioningrefresher

import com.intellij.openapi.project.Project
import com.jetbrains.rider.run.devices.ActiveDeviceManager
import com.jetbrains.rider.run.devices.Device
import com.jetbrains.rider.run.multiPlatform.ios.devices.IOSConnectedDeviceKind
import com.jetbrains.rider.run.multiPlatform.ios.devices.IOSDevice
import com.jetbrains.rider.run.multiPlatform.ios.devices.IOSSimulatorKind

/** The iOS device currently selected in Rider's device selector. */
data class SelectedIOSDevice(
    val udid: String?,
    val isSimulator: Boolean,
    /** OS version string, e.g. `15.8.8` or `27.0.1`. */
    val osVersion: String? = null,
)

/**
 * Reads the active device from Rider's toolbar device selector. This is Rider-internal
 * API, so every failure degrades gracefully to "unknown" and the caller falls back to
 * enumerating connected devices via `xcrun devicectl`.
 */
object RiderDeviceSelection {

    fun detect(project: Project): SelectedIOSDevice? = try {
        val device = ActiveDeviceManager.getInstance(project).getDevice<Device>()
        when (val kind = (device as? IOSDevice)?.kind) {
            is IOSConnectedDeviceKind -> SelectedIOSDevice(
                udid = device.udid.takeIf { it.isNotBlank() },
                isSimulator = false,
                osVersion = device.runtime.version,
            )

            is IOSSimulatorKind -> SelectedIOSDevice(
                udid = device.udid.takeIf { it.isNotBlank() },
                isSimulator = true,
                osVersion = device.runtime.version,
            )

            else -> null
        }
    } catch (_: Throwable) {
        null
    }
}
