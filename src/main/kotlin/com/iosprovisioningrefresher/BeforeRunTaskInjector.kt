package com.iosprovisioningrefresher

import com.intellij.execution.BeforeRunTaskProvider
import com.intellij.execution.RunManager
import com.intellij.execution.RunManagerEx
import com.intellij.execution.RunManagerListener
import com.intellij.execution.RunnerAndConfigurationSettings
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.util.SystemInfo

/**
 * The platform auto-attaches our task to *new* run configurations (the task is created
 * enabled), but run configurations persisted before this plugin was installed need to be
 * patched once. This also re-attaches the task to configurations created while the plugin
 * was disabled.
 */
class BeforeRunTaskInjector : ProjectActivity {

    override suspend fun execute(project: Project) {
        if (!SystemInfo.isMac || project.isDisposed) return

        project.messageBus.connect().subscribe(RunManagerListener.TOPIC, object : RunManagerListener {
            override fun stateLoaded(runManager: RunManager, isFirstLoadState: Boolean) {
                TaskInjection.inject(project)
            }

            override fun runConfigurationAdded(settings: RunnerAndConfigurationSettings) {
                TaskInjection.inject(project)
            }
        })

        TaskInjection.inject(project)
    }
}

internal object TaskInjection {

    private val log = logger<TaskInjection>()

    fun inject(project: Project) {
        try {
            val runManager = RunManagerEx.getInstanceEx(project)
            val provider = BeforeRunTaskProvider.getProvider<ProvisioningRefreshBeforeRunTask>(
                project, ProvisioningRefreshBeforeRunTask.ID
            ) ?: return

            for (settings in runManager.allSettings) {
                val configuration = settings.configuration
                if (provider.createTask(configuration) == null) continue
                val existing = runManager.getBeforeRunTasks(configuration)
                if (existing.any { it.providerId == ProvisioningRefreshBeforeRunTask.ID }) continue
                runManager.setBeforeRunTasks(configuration, existing + ProvisioningRefreshBeforeRunTask())
                log.info("Attached provisioning refresh task to run configuration '${settings.name}'")
            }
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (t: Throwable) {
            log.warn("Failed to attach provisioning refresh task to run configurations", t)
        }
    }
}
