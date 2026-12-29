@file:Suppress("MissingPermission")

package app.hishab

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.hardware.fingerprint.FingerprintManager
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.core.content.getSystemService

/**
 * Listens for the finger without Android's own window over the screen, so the lock can look like the rest of Capful. Android calls
 * this old and took it away in 17, but the newer way always brings its window. There, and where it is [Heard.BROKEN], that is what is asked.
 */
internal object Finger {
    enum class Heard { YES, WRONG, TIRED, BROKEN }

    private fun reader(context: Context): FingerprintManager? =
        if (Build.VERSION.SDK_INT <= 36 && context.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)) context.getSystemService<FingerprintManager>() else null

    /** Whether there is a finger to open it with. */
    fun known(context: Context): Boolean = runCatching { reader(context)?.let { it.isHardwareDetected && it.hasEnrolledFingerprints() } }.getOrNull() == true

    fun listen(context: Context, on: (Heard) -> Unit): CancellationSignal {
        val stop = CancellationSignal()
        runCatching { reader(context)!!.authenticate(null, stop, 0, Answer(stop, on), null) }.onFailure { on(Heard.BROKEN) }
        return stop
    }

    class Answer(private val stop: CancellationSignal, private val on: (Heard) -> Unit) : FingerprintManager.AuthenticationCallback() {
        private fun say(what: Heard) { if (!stop.isCanceled) on(what) }
        override fun onAuthenticationSucceeded(result: FingerprintManager.AuthenticationResult?) = say(Heard.YES)
        override fun onAuthenticationFailed() = say(Heard.WRONG)
        /** 5: something else wanted the sensor. 7 and 9: too many wrong ones. */
        override fun onAuthenticationError(code: Int, message: CharSequence?) = when (code) { 5 -> Unit; 7, 9 -> say(Heard.TIRED); else -> say(Heard.BROKEN) }
    }

    /** How far down the glass the sensor is, from 0 to 1, if it is under the glass and the phone says so. */
    fun under(context: Context): Float? = runCatching {
        val all = Resources.getSystem(); val (x, y, r) = all.getIntArray(all.getIdentifier("config_udfps_sensor_props", "array", "android")).toList()
        @Suppress("DEPRECATION") val screen = context.getSystemService<WindowManager>()!!.defaultDisplay.mode
        (y.toFloat() / screen.physicalHeight).takeIf { r > 0 && x.toFloat() / screen.physicalWidth in 0.42f..0.58f && it in 0.6f..0.95f }
    }.getOrNull()
}
