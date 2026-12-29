package com.aruncharak.gamestream

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

class AudioRouter(
    private val context: Context,
    private val onActiveMicChanged: (String) -> Unit
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isStarted = false

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            updateActiveMicLabel()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            updateActiveMicLabel()
        }
    }

    fun start() {
        if (isStarted) return
        isStarted = true
        try {
            audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
            updateActiveMicLabel()
        } catch (_: Exception) {
            onActiveMicChanged("Built-in Mic")
        }
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        try {
            audioManager.unregisterAudioDeviceCallback(deviceCallback)
        } catch (_: Exception) {
        }
    }

    private fun updateActiveMicLabel() {
        try {
            val inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            val label = when {
                inputs.any {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                            it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                } -> "Bluetooth Mic"
                inputs.any {
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                            it.type == AudioDeviceInfo.TYPE_USB_DEVICE
                } -> "USB Mic / Headset"
                inputs.any { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET } -> "Wired Headset Mic"
                else -> "Built-in Mic"
            }
            mainHandler.post { onActiveMicChanged(label) }
        } catch (_: Exception) {
            mainHandler.post { onActiveMicChanged("Built-in Mic") }
        }
    }
}