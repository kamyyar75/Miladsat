package com.example.hardware

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.math.roundToInt

data class CompassReading(
    val azimuthDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val hasSensors: Boolean = true
)

class CompassSensorManager(context: Context) {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    fun observeOrientation(): Flow<CompassReading> = callbackFlow {
        val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val magSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

        if (rotationSensor == null && (accelSensor == null || magSensor == null)) {
            trySend(CompassReading(azimuthDeg = 0f, pitchDeg = 0f, hasSensors = false))
            awaitClose {}
            return@callbackFlow
        }

        val accelValues = FloatArray(3)
        val magValues = FloatArray(3)
        val rotationMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        var hasAccel = false
        var hasMag = false
        var smoothedAzimuth = 0f
        var initialized = false

        fun emitAngles(azDegRaw: Float, pitchDegRaw: Float) {
            val az = ((azDegRaw % 360f) + 360f) % 360f
            if (!initialized) {
                smoothedAzimuth = az
                initialized = true
            } else {
                // Circular shortest-angle low-pass smoothing
                var diff = az - smoothedAzimuth
                if (diff > 180f) diff -= 360f
                if (diff < -180f) diff += 360f
                smoothedAzimuth = ((smoothedAzimuth + 0.18f * diff) % 360f + 360f) % 360f
            }
            trySend(
                CompassReading(
                    azimuthDeg = (smoothedAzimuth * 10f).roundToInt() / 10f,
                    pitchDeg = (pitchDegRaw * 10f).roundToInt() / 10f,
                    hasSensors = true
                )
            )
        }

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> {
                        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                        SensorManager.getOrientation(rotationMatrix, orientation)
                        val az = Math.toDegrees(orientation[0].toDouble()).toFloat()
                        val pitch = Math.toDegrees(-orientation[1].toDouble()).toFloat()
                        emitAngles(az, pitch)
                    }

                    Sensor.TYPE_ACCELEROMETER -> {
                        System.arraycopy(event.values, 0, accelValues, 0, 3)
                        hasAccel = true
                        if (hasMag && SensorManager.getRotationMatrix(rotationMatrix, null, accelValues, magValues)) {
                            SensorManager.getOrientation(rotationMatrix, orientation)
                            emitAngles(
                                Math.toDegrees(orientation[0].toDouble()).toFloat(),
                                Math.toDegrees(-orientation[1].toDouble()).toFloat()
                            )
                        }
                    }

                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        System.arraycopy(event.values, 0, magValues, 0, 3)
                        hasMag = true
                        if (hasAccel && SensorManager.getRotationMatrix(rotationMatrix, null, accelValues, magValues)) {
                            SensorManager.getOrientation(rotationMatrix, orientation)
                            emitAngles(
                                Math.toDegrees(orientation[0].toDouble()).toFloat(),
                                Math.toDegrees(-orientation[1].toDouble()).toFloat()
                            )
                        }
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        if (rotationSensor != null) {
            sensorManager.registerListener(listener, rotationSensor, SensorManager.SENSOR_DELAY_UI)
        } else {
            sensorManager.registerListener(listener, accelSensor, SensorManager.SENSOR_DELAY_UI)
            sensorManager.registerListener(listener, magSensor, SensorManager.SENSOR_DELAY_UI)
        }

        awaitClose {
            sensorManager.unregisterListener(listener)
        }
    }
}
