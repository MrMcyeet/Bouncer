package io.github.mrmcyeet.bouncer.agent.knox

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.mrmcyeet.bouncer.agent.Agent

/** Receives the result of a Knox license activation. */
class KnoxLicenseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val extras = intent.extras ?: return
        Log.i("KnoxLicense", "status: " + extras.keySet().joinToString { "$it=${extras.get(it)}" })
        val status = extras.keySet().firstOrNull { it.endsWith("LICENSE_STATUS") }?.let { extras.getString(it) }
        val code = extras.keySet().firstOrNull { it.endsWith("LICENSE_ERROR_CODE") }?.let { extras.getInt(it, -1) } ?: -1
        val ok = status.equals("success", ignoreCase = true) || code == 0
        Agent.onKnoxLicenseResult(context, ok, if (ok) null else "error code $code")
    }
}
