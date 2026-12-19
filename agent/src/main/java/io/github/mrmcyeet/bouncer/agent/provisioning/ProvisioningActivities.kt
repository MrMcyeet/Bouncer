package io.github.mrmcyeet.bouncer.agent.provisioning

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Bundle
import io.github.mrmcyeet.bouncer.agent.AgentService
import io.github.mrmcyeet.bouncer.agent.Provisioning

/** Android asks which kind of setup we want: always a fully managed phone. */
class GetProvisioningModeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Provisioning.saveExtras(intent)
        val result = Intent()
            .putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE, DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE)
        intent.getParcelableExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, android.os.PersistableBundle::class.java)?.let {
            result.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, it)
        }
        setResult(RESULT_OK, result)
        finish()
    }
}

/** Last step of setup: Bouncer is now device owner, so start enforcing. */
class PolicyComplianceActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Provisioning.saveExtras(intent)
        AgentService.start(this)
        setResult(RESULT_OK)
        finish()
    }
}
