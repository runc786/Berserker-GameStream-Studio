package com.aruncharak.gamestream

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

class AudioRouter(
    context: Context,
    private val onActiveSourceChanged: (String) -> Unit
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            updatePreferredMic()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            updatePreferredMic()
        }
    }

    fun start() {
        audioManager.registerAudioDeviceCallback(deviceCallback, null)
        updatePreferredMic()
    }

    fun stop() {
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.clearCommunicationDevice()
        }
    }

    fun updatePreferredMic() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = audioManager.availableCommunicationDevices
            val headset = devices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
            }

            if (headset != null) {
                audioManager.setCommunicationDevice(headset)
                onActiveSourceChanged("Headset Mic (${headset.productName})")
            } else {
                audioManager.clearCommunicationDevice()
                onActiveSourceChanged("Built-in Mic")
            }
        } else {
            val inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            val hasHeadset = inputs.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
            }
            onActiveSourceChanged(if (hasHeadset) "Headset Mic" else "Built-in Mic")
        }
    }
}