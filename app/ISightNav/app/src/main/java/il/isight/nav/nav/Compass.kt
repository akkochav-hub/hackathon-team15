package il.isight.nav.nav

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock

/**
 * Which way the phone points (degrees, 0 = north). Reliable when the phone is held in the hand;
 * in a pocket the guide learns the direction from walking instead.
 */
class Compass(context: Context) : SensorEventListener {

    private val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val rotation = FloatArray(9)
    private val orientation = FloatArray(3)

    @Volatile private var lastHeading: Double? = null
    @Volatile private var lastAt = 0L

    fun start() {
        sensor?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun stop() {
        sensors.unregisterListener(this)
    }

    /** null when there is no fresh reading. */
    fun heading(maxAgeMs: Long = 3000): Double? =
        lastHeading?.takeIf { SystemClock.elapsedRealtime() - lastAt < maxAgeMs }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rotation, event.values)
        SensorManager.getOrientation(rotation, orientation)
        lastHeading = (Math.toDegrees(orientation[0].toDouble()) + 360) % 360
        lastAt = SystemClock.elapsedRealtime()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
