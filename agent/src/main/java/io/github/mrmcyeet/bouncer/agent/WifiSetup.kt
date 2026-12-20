package io.github.mrmcyeet.bouncer.agent

import android.content.Context
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import org.json.JSONObject

/** Saves a Wi-Fi network on the phone on a parent's behalf (allowed for the device owner even when Wi-Fi settings are locked). */
object WifiSetup {
    /** [json] is {"ssid": "...", "password": "...", "hidden": false}. Returns the network name. */
    @Suppress("DEPRECATION") // WifiConfiguration is the only way to add a saved network; device owners may still use it.
    fun add(ctx: Context, json: String): String {
        val o = JSONObject(json)
        val ssid = o.getString("ssid")
        val password = o.optString("password")
        require(ssid.isNotBlank()) { "The network name is empty" }
        require(password.isEmpty() || password.length in 8..63) { "Wi-Fi passwords are 8 to 63 characters" }
        val config = WifiConfiguration().apply {
            SSID = "\"" + ssid.replace("\"", "\\\"") + "\""
            hiddenSSID = o.optBoolean("hidden", false)
            if (password.isEmpty()) {
                setSecurityParams(WifiConfiguration.SECURITY_TYPE_OPEN)
            } else {
                setSecurityParams(WifiConfiguration.SECURITY_TYPE_PSK) // Android also tries WPA3 when the router offers it
                preSharedKey = "\"" + password + "\""
            }
        }
        val wifi = ctx.getSystemService(WifiManager::class.java)
        val result = wifi.addNetworkPrivileged(config)
        if (result.statusCode != WifiManager.AddNetworkResult.STATUS_SUCCESS) error("Android refused the network (code ${result.statusCode})")
        runCatching { wifi.enableNetwork(result.networkId, false) }
        return ssid
    }
}
