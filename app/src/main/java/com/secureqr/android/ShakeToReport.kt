package com.secureqr.android

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.secureqr.core.ShakeDetector

@Composable
internal fun ShakeToReport(enabled: Boolean, onShake: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val callback by rememberUpdatedState(onShake)
    val detector = remember { ShakeDetector() }
    DisposableEffect(owner, enabled) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var registered = false
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(event: SensorEvent) {
                if (enabled && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    detector.sample(event.timestamp / 1_000_000, event.values[0], event.values[1], event.values[2])) callback()
            }
        }
        fun update() {
            val wanted = enabled && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && sensor != null
            if (wanted && !registered) registered = manager?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI) == true
            else if (!wanted && registered) { manager?.unregisterListener(listener); registered = false; detector.reset() }
        }
        val observer = LifecycleEventObserver { _, _ -> update() }
        owner.lifecycle.addObserver(observer); update()
        onDispose { owner.lifecycle.removeObserver(observer); manager?.unregisterListener(listener); detector.reset() }
    }
}
