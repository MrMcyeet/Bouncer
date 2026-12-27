package io.github.mrmcyeet.bouncer.agent

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log

/** Gets the real outcome of a silent install or uninstall and reports it to the parents. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)
        val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val label = intent.getStringExtra("label") ?: intent.getStringExtra("pkg") ?: "app"
        val install = intent.action == "install"
        Log.i("InstallResult", "${intent.action} ${intent.getStringExtra("pkg")}: $status $msg")
        Agent.init(context)
        if (!install) intent.getStringExtra("pkg")?.let { Updater.uninstallEnded(it, if (status == PackageInstaller.STATUS_SUCCESS) null else msg ?: "error $status") }
        if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) Agent.afterPackageWork()
        val commandId = intent.getStringExtra("commandId") ?: return
        when (status) {
            PackageInstaller.STATUS_SUCCESS -> Agent.reportCommand(commandId, true, if (install) "Installed $label" else "Uninstalled $label")
            PackageInstaller.STATUS_PENDING_USER_ACTION -> Agent.reportCommand(commandId, false, "Android wants this confirmed on the phone, so it wasn't done silently")
            else -> Agent.reportCommand(commandId, false, (if (install) "Couldn't install $label" else "Couldn't uninstall $label") + (msg?.let { ": $it" } ?: "") +
                // What a built-in app gives when the phone's Android version won't let a device manager remove it.
                if (!install && msg?.contains("INTERNAL_ERROR") == true) ". This phone's Android version doesn't let Bouncer remove this built-in app. Hide it instead." else "")
        }
    }
}
