package io.github.mrmcyeet.bouncer.agent.knox

import android.content.Context
import android.util.Log
import io.github.mrmcyeet.bouncer.core.Control
import io.github.mrmcyeet.bouncer.core.KnoxTarget
import java.lang.reflect.InvocationTargetException

/**
 * Talks to Samsung Knox through reflection. The Knox SDK classes live in the phone's firmware,
 * so no Samsung library is bundled: on non-Samsung phones every check simply returns false.
 */
object KnoxBridge {
    private const val TAG = "KnoxBridge"
    private const val EDM = "com.samsung.android.knox.EnterpriseDeviceManager"
    private const val RESTRICTION = "com.samsung.android.knox.restriction.RestrictionPolicy"
    private const val KIOSK = "com.samsung.android.knox.kiosk.KioskMode"
    private const val LICENSE = "com.samsung.android.knox.license.KnoxEnterpriseLicenseManager"

    private fun cls(name: String): Class<*>? = try { Class.forName(name) } catch (_: Throwable) { null }

    val available: Boolean by lazy { cls(EDM) != null }

    val apiLevel: Int by lazy {
        try { cls(EDM)?.getMethod("getAPILevel")?.invoke(null) as? Int ?: 0 } catch (_: Throwable) { 0 }
    }

    private fun className(t: KnoxTarget) = when (t) {
        KnoxTarget.RESTRICTION -> RESTRICTION
        KnoxTarget.KIOSK -> KIOSK
    }

    /** True when this phone's Knox has the method behind [c]. */
    fun supports(c: Control): Boolean {
        val t = c.knoxTarget ?: return false
        val m = c.knoxMethod ?: return false
        return cls(className(t))?.methods?.any { it.name == m && it.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType)) } == true
    }

    private fun target(ctx: Context, t: KnoxTarget): Any? = when (t) {
        KnoxTarget.RESTRICTION -> {
            val edm = cls(EDM)!!.getMethod("getInstance", Context::class.java).invoke(null, ctx)
            edm.javaClass.getMethod("getRestrictionPolicy").invoke(edm)
        }
        KnoxTarget.KIOSK -> cls(KIOSK)!!.getMethod("getInstance", Context::class.java).invoke(null, ctx)
    }

    /**
     * Applies one Knox control. All Bouncer's Knox methods take "allow"; restricted = !allow.
     * Returns null on success or a short reason.
     */
    fun apply(ctx: Context, c: Control, restricted: Boolean): String? {
        return try {
            val obj = target(ctx, c.knoxTarget!!) ?: return "Knox not available"
            val r = obj.javaClass.getMethod(c.knoxMethod!!, Boolean::class.javaPrimitiveType).invoke(obj, !restricted)
            if (r == false) "Knox refused the change" else null
        } catch (e: InvocationTargetException) {
            val cause = e.targetException
            Log.w(TAG, "${c.key} failed", cause)
            if (cause is SecurityException) "Knox license not active" else cause?.javaClass?.simpleName ?: "error"
        } catch (e: Throwable) {
            Log.w(TAG, "${c.key} failed", e)
            e.javaClass.simpleName
        }
    }

    /** Starts license activation. The result arrives in [KnoxLicenseReceiver]. */
    fun activateLicense(ctx: Context, key: String): String? = try {
        val lm = cls(LICENSE)!!.getMethod("getInstance", Context::class.java).invoke(null, ctx)
        lm.javaClass.getMethod("activateLicense", String::class.java).invoke(lm, key)
        null
    } catch (e: Throwable) {
        Log.w(TAG, "activateLicense failed", e)
        (if (e is InvocationTargetException) e.targetException else e)?.message ?: "activation failed"
    }
}
