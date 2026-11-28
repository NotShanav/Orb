package com.example.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI

data class TiltState(
    val tiltX: Float = 0f,
    val tiltY: Float = 0f
)

class DeviceTiltSensor(context: Context) : SensorEventListener {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val rotationSensor: Sensor? = sensorManager?.let { sm ->
        sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    }

    private val _tiltFlow = MutableStateFlow(TiltState())
    val tiltFlow: StateFlow<TiltState> = _tiltFlow.asStateFlow()

    private var smoothedX = 0f
    private var smoothedY = 0f
    private var isListening = false

    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    // Natural handheld resting pitch (~38 degrees tilted toward user)
    private val restingPitchRad = 0.65f
    // Natural handheld resting accelerometer Y (~6.5 m/s^2 when tilted back)
    private val restingAccelY = 6.5f

    fun startListening() {
        if (isListening || rotationSensor == null || sensorManager == null) return
        isListening = true
        sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stopListening() {
        if (!isListening || sensorManager == null) return
        isListening = false
        sensorManager.unregisterListener(this)
        smoothedX = 0f
        smoothedY = 0f
        _tiltFlow.value = TiltState(0f, 0f)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return

        var targetX = 0f
        var targetY = 0f

        try {
            when (event.sensor.type) {
                Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                    // Safe vector truncation if vendor driver provides extra elements
                    val vec = if (event.values.size >= 4) event.values.copyOf(4) else event.values
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, vec)
                    SensorManager.getOrientation(rotationMatrix, orientationAngles)

                    val pitch = orientationAngles[1] // Rotation around X-axis (tilt forward/back)
                    val roll = orientationAngles[2]  // Rotation around Y-axis (tilt left/right)

                    // Offset by natural handheld reading angle so it does not peg at max clamp
                    val deltaPitch = pitch - restingPitchRad
                    targetX = (roll / (PI / 5.0).toFloat()).coerceIn(-1f, 1f)
                    targetY = (deltaPitch / (PI / 5.0).toFloat()).coerceIn(-1f, 1f)
                }
                Sensor.TYPE_ACCELEROMETER -> {
                    val ax = event.values[0]
                    val ay = event.values[1]
                    targetX = (-ax / 4.5f).coerceIn(-1f, 1f)
                    targetY = ((ay - restingAccelY) / 4.5f).coerceIn(-1f, 1f)
                }
            }
        } catch (_: Exception) {
            return
        }

        // Responsive low-pass filter (smooth damping, eliminates micro-jitter)
        val alpha = 0.16f
        smoothedX += (targetX - smoothedX) * alpha
        smoothedY += (targetY - smoothedY) * alpha

        _tiltFlow.value = TiltState(
            tiltX = smoothedX,
            tiltY = smoothedY
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op
    }
}
