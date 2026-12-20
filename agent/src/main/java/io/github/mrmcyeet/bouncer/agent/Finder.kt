package io.github.mrmcyeet.bouncer.agent

import android.Manifest
import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Location
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.CancellationSignal
import android.os.UserManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Where the phone is, and the "find my phone" alarm (ring, flashlight, vibrate). */
@SuppressLint("MissingPermission") // granted by the device owner in grantSelfPermissions()
class Finder(private val ctx: Context) {
    private val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
    private val admin = AdminReceiver.component(ctx)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var alarm: Job? = null

    /** A device owner may grant itself these, so she is never asked and can't refuse. */
    fun grantSelfPermissions() {
        for (p in listOf(
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION, Manifest.permission.POST_NOTIFICATIONS,
        )) {
            // Android posts a "has location access" notice on every grant, so only grant what's missing.
            if (ctx.checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED) continue
            runCatching { dpm.setPermissionGrantState(admin, ctx.packageName, p, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED) }
                .onFailure { Log.w(TAG, "grant $p", it) }
        }
    }

    /**
     * Best current position, or the last known one. [forceOn] switches location on first
     * (used when a parent asks; routine check-ins respect the current setting).
     */
    suspend fun locate(forceOn: Boolean): Location? {
        val lm = ctx.getSystemService(LocationManager::class.java)
        if (forceOn && !lm.isLocationEnabled) runCatching { dpm.setLocationEnabled(admin, true); delay(1500) }
        if (!lm.isLocationEnabled) return null
        val providers = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        for (provider in providers) {
            val fix = withTimeoutOrNull(20_000) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val signal = CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    try {
                        lm.getCurrentLocation(provider, signal, ctx.mainExecutor) { loc -> if (cont.isActive) cont.resume(loc) }
                    } catch (e: Exception) {
                        Log.w(TAG, "getCurrentLocation $provider", e)
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
            if (fix != null) return fix
        }
        return providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
    }

    val alarmRunning: Boolean get() = alarm?.isActive == true

    /** Starts the alarm for [seconds]. Returns notes about anything that couldn't be switched on. */
    fun startAlarm(ring: Boolean, flash: Boolean, vibrate: Boolean, seconds: Int = 120, onStop: () -> Unit): List<String> {
        stopAlarm()
        val notes = mutableListOf<String>()
        val audio = ctx.getSystemService(AudioManager::class.java)
        var player: MediaPlayer? = null
        var oldVolume = -1
        var volumeLockLifted = false

        if (ring) try {
            // A volume lock would keep it quiet, so lift it for the duration.
            if (ctx.getSystemService(UserManager::class.java).hasUserRestriction(UserManager.DISALLOW_ADJUST_VOLUME)) {
                dpm.clearUserRestriction(admin, UserManager.DISALLOW_ADJUST_VOLUME); volumeLockLifted = true
            }
            oldVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(ctx, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (e: Throwable) { Log.w(TAG, "ring", e); notes += "couldn't ring (${e.javaClass.simpleName})" }

        val vibrator = ctx.getSystemService(VibratorManager::class.java).defaultVibrator
        if (vibrate) try {
            if (!vibrator.hasVibrator()) notes += "no vibration motor"
            else vibrator.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 700, 150, 200, 150), intArrayOf(0, 255, 0, 255, 0), 0),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
            )
        } catch (e: Throwable) { Log.w(TAG, "vibrate", e); notes += "couldn't vibrate" }

        val cameras = ctx.getSystemService(CameraManager::class.java)
        val torchId = if (!flash) null else runCatching {
            cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        }.getOrNull()
        if (flash && torchId == null) notes += "no flashlight"

        alarm = scope.launch {
            try {
                val end = System.currentTimeMillis() + seconds * 1000L
                var on = false
                var torchFailed = false
                while (isActive && System.currentTimeMillis() < end) {
                    if (torchId != null && !torchFailed) {
                        on = !on
                        // Fails when the camera is in use or switched off by the Camera lock.
                        try { cameras.setTorchMode(torchId, on) } catch (e: Throwable) { Log.w(TAG, "torch", e); torchFailed = true }
                    }
                    delay(400)
                }
            } finally {
                withContext(NonCancellable) {
                    runCatching { if (torchId != null) cameras.setTorchMode(torchId, false) }
                    runCatching { vibrator.cancel() }
                    runCatching { player?.stop(); player?.release() }
                    if (oldVolume >= 0) runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, oldVolume, 0) }
                    if (volumeLockLifted) runCatching { dpm.addUserRestriction(admin, UserManager.DISALLOW_ADJUST_VOLUME) }
                    onStop()
                }
            }
        }
        return notes
    }

    fun stopAlarm() { alarm?.cancel(); alarm = null }

    private companion object { const val TAG = "Finder" }
}
