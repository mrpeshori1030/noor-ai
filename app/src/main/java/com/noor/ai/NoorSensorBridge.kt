package com.noor.ai

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

class NoorSensorBridge(
    context: Context,
    private val onAlert: (String) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private var lastAlertTime = 0L

    fun startMonitoring() {
        proximitySensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    fun stopMonitoring() {
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event ?: return
        if (event.sensor.type == Sensor.TYPE_PROXIMITY) {
            val isNear = event.values.firstOrNull()?.let { it < (proximitySensor?.maximumRange ?: 5f) } ?: false
            val now = System.currentTimeMillis()
            if (isNear && now - lastAlertTime > 4000L) {
                lastAlertTime = now
                onAlert("Aage qareeb rukawat hai, sambhal kar chalein.")
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
