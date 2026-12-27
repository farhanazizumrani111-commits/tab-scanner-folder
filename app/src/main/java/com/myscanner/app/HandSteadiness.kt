package com.myscanner.app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/** How fast the device turns in the hand, in radians a second. Turning is what makes photos blurred. */
class HandSteadiness(context: Context) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)

    /** Stays 0 on a device that cannot measure it. */
    @Volatile
    var turning = 0f
        private set

    fun start() {
        val gyroscope = sensors?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: return
        sensors.registerListener(this, gyroscope, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        sensors?.unregisterListener(this)
        turning = 0f
    }

    override fun onSensorChanged(event: SensorEvent) {
        val (x, y, z) = event.values
        turning += (sqrt(x * x + y * y + z * z) - turning) * 0.3f
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
