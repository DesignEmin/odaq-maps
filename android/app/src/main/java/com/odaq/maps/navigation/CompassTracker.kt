package com.odaq.maps.navigation

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.WindowManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * F20: Pure JVM helper resolving display/map heading cleanly between GPS course and real compass sensor.
 * Never fabricates a compass bearing when stationary without a hardware sensor.
 */
object HeadingResolver {
    const val MIN_GPS_COURSE_SPEED_KMH = 5.0f

    /**
     * Circular shortest angular delta in [-180, 180].
     */
    fun shortestAngleDelta(fromDeg: Float, toDeg: Float): Float {
        var delta = ((toDeg - fromDeg) % 360f + 540f) % 360f - 180f
        if (delta == -180f) delta = 180f
        return delta
    }

    /**
     * Circular EMA smoothing that handles 359° -> 1° wraparound without snapping backwards.
     */
    fun smoothAzimuth(previousDeg: Float?, rawDeg: Float, alpha: Float = 0.22f, deadbandDeg: Float = 1.5f): Float {
        val normRaw = ((rawDeg % 360f) + 360f) % 360f
        if (previousDeg == null) return normRaw
        val delta = shortestAngleDelta(previousDeg, normRaw)
        if (abs(delta) < deadbandDeg) return previousDeg
        val prevRad = Math.toRadians(previousDeg.toDouble())
        val rawRad = Math.toRadians(normRaw.toDouble())
        val x = (1.0 - alpha) * cos(prevRad) + alpha * cos(rawRad)
        val y = (1.0 - alpha) * sin(prevRad) + alpha * sin(rawRad)
        val result = Math.toDegrees(atan2(y, x)).toFloat()
        return ((result % 360f) + 360f) % 360f
    }

    /**
     * Resolves trustworthy user heading:
     * - Moving >= 5 km/h with valid GPS bearing -> GPS course (avoids magnetic interference inside vehicles).
     * - Stationary / slow -> real hardware compass azimuth if available.
     * - No movement bearing & no compass sensor -> null (never fake North!).
     */
    fun resolveHeading(gpsFix: GpsFix?, compassAzimuthDeg: Float?): Float? {
        val speed = gpsFix?.speedKmh
        val gpsBearing = gpsFix?.bearing
        if (gpsFix != null && !gpsFix.isCached && speed != null && speed >= MIN_GPS_COURSE_SPEED_KMH && gpsBearing != null) {
            return ((gpsBearing % 360f) + 360f) % 360f
        }
        return compassAzimuthDeg?.let { ((it % 360f) + 360f) % 360f }
    }
}

/**
 * F20: Real hardware compass tracker using TYPE_ROTATION_VECTOR (fallback: ACCELEROMETER + MAGNETIC_FIELD).
 * Reports null when no compass hardware is present or accuracy is unreliable — never fakes azimuth.
 */
class CompassTracker(context: Context) : SensorEventListener {
    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotationSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    val hasCompassSensor: Boolean = rotationSensor != null || (accelSensor != null && magnetSensor != null)

    private val _azimuthDegrees = MutableStateFlow<Float?>(null)
    val azimuthDegrees: StateFlow<Float?> = _azimuthDegrees.asStateFlow()

    private val _isReliable = MutableStateFlow(false)
    val isReliable: StateFlow<Boolean> = _isReliable.asStateFlow()

    private var isStarted = false
    private val rotationMatrix = FloatArray(9)
    private val remappedMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private var lastAccel: FloatArray? = null
    private var lastMagnet: FloatArray? = null
    private var lastEmitMs = 0L

    fun start(batterySaver: Boolean = false) {
        if (!hasCompassSensor || isStarted) return
        val sm = sensorManager ?: return
        val delay = if (batterySaver) SensorManager.SENSOR_DELAY_NORMAL else SensorManager.SENSOR_DELAY_UI
        if (rotationSensor != null) {
            sm.registerListener(this, rotationSensor, delay)
        } else if (accelSensor != null && magnetSensor != null) {
            sm.registerListener(this, accelSensor, delay)
            sm.registerListener(this, magnetSensor, delay)
        }
        isStarted = true
    }

    fun stop() {
        if (!isStarted) return
        sensorManager?.unregisterListener(this)
        isStarted = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        val now = System.currentTimeMillis()
        if (now - lastEmitMs < 60L) return

        var computedAzimuth: Float? = null
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                computedAzimuth = extractAzimuth(rotationMatrix)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                lastAccel = event.values.clone()
                computedAzimuth = computeFallbackAzimuth()
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                lastMagnet = event.values.clone()
                computedAzimuth = computeFallbackAzimuth()
            }
        }

        val rawDeg = computedAzimuth ?: return
        if (!rawDeg.isFinite()) return
        lastEmitMs = now
        _isReliable.value = true
        _azimuthDegrees.value = HeadingResolver.smoothAzimuth(_azimuthDegrees.value, rawDeg)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD && accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE) {
            _isReliable.value = false
        }
    }

    private fun computeFallbackAzimuth(): Float? {
        val a = lastAccel ?: return null
        val m = lastMagnet ?: return null
        if (!SensorManager.getRotationMatrix(rotationMatrix, null, a, m)) return null
        return extractAzimuth(rotationMatrix)
    }

    private fun extractAzimuth(matrix: FloatArray): Float {
        val displayRotation = runCatching {
            val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            @Suppress("DEPRECATION")
            wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        }.getOrDefault(Surface.ROTATION_0)

        val (axisX, axisY) = when (displayRotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        SensorManager.remapCoordinateSystem(matrix, axisX, axisY, remappedMatrix)
        SensorManager.getOrientation(remappedMatrix, orientation)
        val deg = Math.toDegrees(orientation[0].toDouble()).toFloat()
        return ((deg % 360f) + 360f) % 360f
    }
}
