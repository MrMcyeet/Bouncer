package io.github.mrmcyeet.bouncer.agent

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PersistableBundle

class AdminReceiver : DeviceAdminReceiver() {
    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        Provisioning.saveExtras(intent)
        AgentService.start(context)
    }

    override fun onEnabled(context: Context, intent: Intent) = AgentService.start(context)

    companion object {
        fun component(ctx: Context) = ComponentName(ctx, AdminReceiver::class.java)
    }
}

object Provisioning {
    /** Key in the QR code's admin extras bundle holding the parent's setup code. */
    const val EXTRA_ENROLL_CODE = "bouncer.enrollCode"

    fun saveExtras(intent: Intent?) {
        val extras = intent?.getParcelableExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, PersistableBundle::class.java)
        Agent.saveEnrollCode(extras?.getString(EXTRA_ENROLL_CODE))
    }
}
