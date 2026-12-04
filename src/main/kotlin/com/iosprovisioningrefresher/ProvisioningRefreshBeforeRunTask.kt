package com.iosprovisioningrefresher

import com.intellij.execution.BeforeRunTask
import com.intellij.openapi.util.Key

/**
 * Before-launch task shown in the run configuration's "Before launch" list.
 * The work itself happens in [ProvisioningRefreshBeforeRunTaskProvider].
 */
class ProvisioningRefreshBeforeRunTask : BeforeRunTask<ProvisioningRefreshBeforeRunTask>(ID) {

    init {
        // Enabled by default: the platform attaches such tasks to run configurations
        // automatically (see RunManager.getHardcodedBeforeRunTasks).
        isEnabled = true
    }

    companion object {
        val ID: Key<ProvisioningRefreshBeforeRunTask> =
            Key.create("com.iosprovisioningrefresher.refreshProvisioning")
    }
}
