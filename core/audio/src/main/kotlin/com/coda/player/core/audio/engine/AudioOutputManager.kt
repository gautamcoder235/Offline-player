package com.coda.player.core.audio.engine

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter2
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.coda.player.core.model.AudioOutputDevice
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Enumerates Android audio output devices, listens for hot-plug updates via [AudioDeviceCallback],
 * inspects MediaRouter2 routes on API 30+, and resolves [AudioDeviceInfo] for ExoPlayer routing.
 */
@Singleton
open class AudioOutputManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val _audioDevices = MutableStateFlow<List<AudioOutputDevice>>(emptyList())
    open val audioDevices: StateFlow<List<AudioOutputDevice>> = _audioDevices.asStateFlow()

    private val _activeDeviceId = MutableStateFlow<String?>(null)
    open val activeDeviceId: StateFlow<String?> = _activeDeviceId.asStateFlow()

    private var callbackRegistered = false

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices()
        }
    }

    open fun startMonitoring() {
        val manager = audioManager ?: return
        if (!callbackRegistered) {
            runCatching {
                manager.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
                callbackRegistered = true
            }
        }
        refreshDevices()
    }

    open fun stopMonitoring() {
        val manager = audioManager ?: return
        if (callbackRegistered) {
            runCatching {
                manager.unregisterAudioDeviceCallback(deviceCallback)
            }
            callbackRegistered = false
        }
    }

    open fun refreshDevices() {
        val devices = enumerateOutputDevices()
        val selectedId = _activeDeviceId.value
        val validSelection = if (selectedId != null && devices.any { it.id == selectedId }) {
            selectedId
        } else {
            _activeDeviceId.value = null
            null
        }
        _audioDevices.value = devices.map { device ->
            val active = if (validSelection != null) {
                device.id == validSelection
            } else {
                device.id == DEFAULT_DEVICE_ID
            }
            device.copy(isActive = active)
        }
    }

    open fun selectDevice(deviceId: String?): AudioDeviceInfo? {
        val normalizedId = deviceId?.takeIf { it.isNotBlank() && it != DEFAULT_DEVICE_ID }
        _activeDeviceId.value = normalizedId
        refreshDevices()
        return findAudioDeviceInfo(normalizedId)
    }

    open fun findAudioDeviceInfo(deviceId: String?): AudioDeviceInfo? {
        val idInt = deviceId?.toIntOrNull() ?: return null
        val manager = audioManager ?: return null
        return runCatching {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.id == idInt }
        }.getOrNull()
    }

    private fun enumerateOutputDevices(): List<AudioOutputDevice> {
        val list = mutableListOf(
            AudioOutputDevice(
                id = DEFAULT_DEVICE_ID,
                name = "System Default",
                type = "default",
                isActive = _activeDeviceId.value == null,
            ),
        )

        val manager = audioManager
        if (manager != null) {
            val hardwareDevices = runCatching {
                manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
            }.getOrDefault(emptyList())

            for (info in hardwareDevices) {
                if (!isSupportedOutputType(info.type)) continue
                val name = info.productName?.toString()?.takeIf { it.isNotBlank() }
                    ?: defaultNameForType(info.type)
                list.add(
                    AudioOutputDevice(
                        id = info.id.toString(),
                        name = name,
                        type = mapDeviceType(info.type),
                        isActive = _activeDeviceId.value == info.id.toString(),
                    ),
                )
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val router = MediaRouter2.getInstance(context)
                for (route in router.routes) {
                    if (route.isSystemRoute) continue
                    val routeId = "mr2:${route.id}"
                    if (list.none { it.id == routeId }) {
                        list.add(
                            AudioOutputDevice(
                                id = routeId,
                                name = route.name.toString(),
                                type = "cast",
                                isActive = _activeDeviceId.value == routeId,
                            ),
                        )
                    }
                }
            }
        }

        return list.distinctBy { it.id }
    }

    companion object {
        const val DEFAULT_DEVICE_ID = "default"

        private fun isSupportedOutputType(type: Int): Boolean {
            return when (type) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_HDMI,
                AudioDeviceInfo.TYPE_LINE_ANALOG,
                AudioDeviceInfo.TYPE_LINE_DIGITAL,
                -> true
                else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    (type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
        }

        private fun mapDeviceType(type: Int): String {
            return when (type) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_LINE_ANALOG,
                AudioDeviceInfo.TYPE_LINE_DIGITAL,
                -> "wired"
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                -> "bluetooth"
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                -> "usb"
                AudioDeviceInfo.TYPE_HDMI -> "hdmi"
                else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    (type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
                ) {
                    "bluetooth"
                } else {
                    "other"
                }
            }
        }

        private fun defaultNameForType(type: Int): String {
            return when (mapDeviceType(type)) {
                "speaker" -> "Phone Speaker"
                "wired" -> "Wired Headphones"
                "bluetooth" -> "Bluetooth Audio"
                "usb" -> "USB Audio"
                "hdmi" -> "HDMI Audio"
                else -> "Audio Output"
            }
        }
    }
}
