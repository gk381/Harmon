package com.nimaa.hidara.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build

/** Requests an exact USB mixer format; acceptance is not proof of end-to-end bit perfection. */
internal class UsbFidelity(context: Context) {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private var device: AudioDeviceInfo? = null
    private var key: String? = null
    private var status = "Not requested"
    fun clear() {
        if (Build.VERSION.SDK_INT >= 34) device?.let { runCatching { manager?.clearPreferredMixerAttributes(attrs, it) } }
        device = null; key = null; status = "Not requested"
    }
    fun request(rate: Int, channels: Int, bits: Int?): String {
        if (Build.VERSION.SDK_INT < 34) return "Requires Android 14+"
        val m = manager ?: return "Audio manager unavailable"
        val usb = m.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }.singleOrNull() ?: run { clear(); return "Connect one USB DAC" }
        val next = "${usb.id}:$rate:$channels:$bits"
        if (key == next) return status
        clear(); key = next
        status = runCatching {
            val match = m.getSupportedMixerAttributes(usb).firstOrNull {
                val f = it.format
                it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT &&
                    f.sampleRate == rate && f.channelCount == channels && AudioQuality.bitsOf(f.encoding) == bits
            }
            if (match == null) "No exact USB mixer format"
            else if (m.setPreferredMixerAttributes(attrs, usb, match)) {
                device = usb; "Exact USB mixer requested; route not verified"
            } else "USB mixer request rejected"
        }.getOrDefault("USB mixer request unavailable")
        return status
    }
}
