package com.iosprovisioningrefresher

import com.intellij.execution.BeforeRunTaskProvider
import com.intellij.execution.configurations.RunConfiguration
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.notification.Notification
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.jetbrains.rider.run.configurations.multiPlatform.ios.ApplePlatformType
import com.jetbrains.rider.run.configurations.multiPlatform.ios.IOSConfiguration
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.SystemInfo
import com.intellij.openapi.vfs.LocalFileSystem
import java.nio.file.Path
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Callable
import java.util.concurrent.TimeUnit
import javax.swing.Icon

/**
 * Runs before every Run/Debug launch. If the free Apple ID provisioning profile for the
 * app is missing, expired, about to expire, or does not cover the connected device, it is
 * re-signed via a generated skeleton Xcode project before the deployment proceeds.
 * Otherwise the launch continues immediately.
 */
class ProvisioningRefreshBeforeRunTaskProvider : BeforeRunTaskProvider<ProvisioningRefreshBeforeRunTask>(), DumbAware {

    override fun getId(): Key<ProvisioningRefreshBeforeRunTask> = ProvisioningRefreshBeforeRunTask.ID

    override fun getName(): String = "Refresh iOS Provisioning Profile"

    override fun getDescription(task: ProvisioningRefreshBeforeRunTask): String =
        "Re-sign with a fresh free Apple ID development profile when the current one is about to expire"

    override fun getIcon(): Icon? = null

    override fun createTask(runConfiguration: RunConfiguration): ProvisioningRefreshBeforeRunTask? {
        if (!SystemInfo.isMac) return null
        val project = runConfiguration.project
        if (project.isDisposed) return null
        return try {
            if (ProvisioningRefresherService.getInstance(project).hasIosTarget()) {
                ProvisioningRefreshBeforeRunTask()
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    override fun canExecuteTask(configuration: RunConfiguration, task: ProvisioningRefreshBeforeRunTask): Boolean = true

    override fun executeTask(
        context: DataContext,
        configuration: RunConfiguration,
        environment: ExecutionEnvironment,
        task: ProvisioningRefreshBeforeRunTask,
    ): Boolean = try {
        runCheck(project = configuration.project, configuration = configuration)
    } catch (e: ProcessCanceledException) {
        throw e
    } catch (t: Throwable) {
        // The plugin must never break a launch; fall through to the normal flow.
        log.error("iOS provisioning check crashed; continuing launch", t)
        true
    }

    private fun runCheck(project: Project, configuration: RunConfiguration): Boolean {
        if (!SystemInfo.isMac || project.isDisposed) return true

        // Mac Catalyst / macOS runs share the iOS run configuration type but need no
        // iOS development profile. Guarded: Rider-internal classes must never break a run.
        val isNonIosApplePlatform = try {
            val params = (configuration as? IOSConfiguration)?.parameters
            params != null && params.applePlatformType != ApplePlatformType.IOS
        } catch (_: Throwable) {
            false
        }
        if (isNonIosApplePlatform) return true

        // Nothing to do when Rider's device selector points at a simulator.
        val selectedDevice = try {
            RiderDeviceSelection.detect(project)
        } catch (_: Throwable) {
            null
        }
        if (selectedDevice?.isSimulator == true) return true

        val progress: (String) -> Unit = { text ->
            ProgressManager.getInstance().progressIndicator?.let { it.text = text }
        }

        val results = try {
            ApplicationManager.getApplication()
                .executeOnPooledThread(
                    Callable {
                        ProvisioningRefresherService.getInstance(project)
                            .ensureFreshProfiles(progress, selectedDevice?.udid, selectedDevice?.osVersion)
                    }
                )
                .get(7, TimeUnit.MINUTES)
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (t: Throwable) {
            log.error("iOS provisioning refresh failed before launch", t)
            notify(
                project, "iOS provisioning refresh failed",
                t.message ?: "Unexpected error; see idea.log for details.",
                NotificationType.ERROR, logFile = null,
            )
            return false
        }

        return report(project, results)
    }

    /**
     * Reports results and decides whether the launch may proceed. The launch is only
     * cancelled when no valid profile exists at all - in every other case the deployment
     * has a working profile to use.
     */
    private fun report(project: Project, results: List<RefreshResult>): Boolean {
        var allowLaunch = true
        for (result in results) {
            when (result) {
                is RefreshResult.Skipped -> log.info(
                    "Skipped provisioning refresh for ${result.bundleId}: ${result.detail}"
                )

                is RefreshResult.Ok -> log.info(
                    "Provisioning profile for ${result.bundleId} is valid until ${result.profile.expirationDate}"
                )

                is RefreshResult.Refreshed -> notify(
                    project,
                    if (result.issuedNew) "iOS provisioning profile refreshed" else "iOS provisioning profile verified",
                    buildString {
                        if (result.issuedNew) {
                            append("Issued a fresh development profile for <code>${result.bundleId}</code> ")
                            append("(expires ${format(result.profile.expirationDate)}).")
                        } else {
                            append("The existing development profile for <code>${result.bundleId}</code> is still valid ")
                            append("(expires ${format(result.profile.expirationDate)}).")
                        }
                        if (result.missingDevices.isNotEmpty()) {
                            append("<br/><b>Warning:</b> the profile does not cover connected device(s) ")
                            append(escape(result.missingDevices.joinToString(", ")))
                            append(" - the app cannot be installed on them.")
                            if (result.missingDevices.any { it.length <= 25 }) {
                                append(" This looks like an older iOS device: installing Xcode 26 " +
                                    "alongside Xcode 27 lets the plugin register it automatically.")
                            }
                        }
                    },
                    if (result.missingDevices.isEmpty()) NotificationType.INFORMATION else NotificationType.WARNING,
                    logFile = null,
                )

                is RefreshResult.Failed -> {
                    val stillValid = result.stillValidUntil != null
                    if (!stillValid) allowLaunch = false
                    notify(
                        project,
                        if (stillValid) "Could not refresh iOS provisioning profile" else "iOS provisioning profile refresh failed",
                        if (stillValid) {
                            "Continuing: the current profile for <code>${result.bundleId}</code> is still valid " +
                                "until ${format(result.stillValidUntil!!)}. ${escape(result.message)}"
                        } else {
                            "Launch cancelled: <code>${result.bundleId}</code> has no valid provisioning profile " +
                                "and deployment would fail. ${escape(result.message)}"
                        },
                        if (stillValid) NotificationType.WARNING else NotificationType.ERROR,
                        result.logFile,
                    )
                }
            }
        }
        return allowLaunch
    }

    private fun notify(
        project: Project,
        title: String,
        content: String,
        type: NotificationType,
        logFile: Path?,
    ) {
        val notification: Notification = NotificationGroupManager.getInstance()
            .getNotificationGroup(NOTIFICATION_GROUP)
            .createNotification(title, content, type)

        if (logFile != null) {
            notification.addAction(NotificationAction.createSimpleExpiring("Open xcodebuild log") {
                val virtualFile = LocalFileSystem.getInstance().refreshAndFindFileByPath(logFile.toString())
                if (virtualFile != null) {
                    FileEditorManager.getInstance(project).openTextEditor(OpenFileDescriptor(project, virtualFile), true)
                }
            })
        }
        notification.notify(project)
    }

    private fun format(instant: java.time.Instant): String =
        DATE_FORMAT.format(instant.atZone(ZoneId.systemDefault()))

    private fun escape(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    companion object {
        const val NOTIFICATION_GROUP = "iOS Provisioning Refresher"
        private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        private val log = logger<ProvisioningRefreshBeforeRunTaskProvider>()
    }
}
