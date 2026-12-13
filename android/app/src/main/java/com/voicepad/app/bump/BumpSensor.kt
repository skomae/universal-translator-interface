package com.voicepad.app.bump

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import kotlin.math.sqrt

/**
 * The phone's part of bump pairing: listening for the knock, and — only when
 * the user has already allowed location — the coarsest possible idea of where
 * it happened.
 *
 * Nothing here asks for a permission. Location is a matching hint the app can
 * live without: the relay pairs on timing first, and two phones bumped
 * together are already in the same place.
 */
class BumpSensor(private val context: Context) {
    private val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val detector = BumpDetector()
    private var onJolt: ((BumpDetector.Jolt) -> Unit)? = null
    private var registered = false

    /** Whether this phone has an accelerometer to feel the bump with. */
    val available: Boolean get() = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val a = event.values
            val magnitude = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
            detector.onSample(magnitude, System.currentTimeMillis())?.let { jolt -> onJolt?.invoke(jolt) }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    /** Starts listening for a knock. Safe to call twice. */
    fun start(onJolt: (BumpDetector.Jolt) -> Unit) {
        this.onJolt = onJolt
        if (registered) return
        if (sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) == null) return
        detector.reset()
        // GAME is 20 ms: a knock lasts a few milliseconds longer than that, and this
        // is cheap next to the speech models running beside it.
        registered = sensors.registerListener(
            listener, sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_GAME,
        )
    }

    fun stop() {
        onJolt = null
        registered = false
        runCatching { sensors?.unregisterListener(listener) }
    }

    /**
     * A synthetic knock of [strength] m/s² above rest, through the detector a real
     * accelerometer spike goes through — same threshold, same debounce — and then
     * the same callback. Debug builds only. Returns the jolt if one was recognised.
     */
    fun inject(strength: Float): BumpDetector.Jolt? {
        val jolt = detector.synthetic(strength, System.currentTimeMillis()) ?: return null
        onJolt?.invoke(jolt)
        return jolt
    }

    /**
     * Where the phone is, rounded to two decimals (~1 km), from the last fix any
     * app already got — no fix is requested, nothing is turned on. Null when
     * location isn't allowed or nothing is known.
     */
    fun coarseLocation(): Pair<Double, Double>? {
        val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!allowed) return null
        val locations = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val last = runCatching {
            locations.getProviders(true)
                .mapNotNull { provider -> runCatching { locations.getLastKnownLocation(provider) }.getOrNull() }
                .maxByOrNull { it.time }
        }.getOrNull() ?: return null
        return last.latitude to last.longitude
    }
}
