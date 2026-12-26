package com.example.mssgr

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.util.Log

/** Keeps the communication route stable for the whole call, independent of the visible screen. */
object CallAudioRouter {
    private const val TAG = "CallAudioRouter"

    @Volatile
    private var speakerphoneEnabled: Boolean = false

    fun start(context: Context, useSpeakerphone: Boolean = false) {
        val audioManager = context.applicationContext
            .getSystemService(Context.AUDIO_SERVICE) as AudioManager
        speakerphoneEnabled = useSpeakerphone

        runCatching {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            applyRoute(audioManager, useSpeakerphone)
        }.onFailure { error ->
            Log.e(TAG, "Could not initialize call audio routing", error)
        }
    }

    fun setSpeakerphoneEnabled(context: Context, enabled: Boolean) {
        speakerphoneEnabled = enabled
        val audioManager = context.applicationContext
            .getSystemService(Context.AUDIO_SERVICE) as AudioManager

        runCatching {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            applyRoute(audioManager, enabled)
        }.onFailure { error ->
            Log.e(TAG, "Could not change speakerphone route", error)
        }
    }

    /** Re-apply after WebRTC initializes its own audio device module. */
    fun reapply(context: Context) {
        setSpeakerphoneEnabled(context, speakerphoneEnabled)
    }

    fun stop(context: Context) {
        val audioManager = context.applicationContext
            .getSystemService(Context.AUDIO_SERVICE) as AudioManager

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                run { audioManager.isSpeakerphoneOn = false }
            }
            audioManager.mode = AudioManager.MODE_NORMAL
        }.onFailure { error ->
            Log.w(TAG, "Could not reset call audio routing", error)
        }
        speakerphoneEnabled = false
    }

    private fun applyRoute(audioManager: AudioManager, enabled: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (enabled) {
                val speaker = audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                if (speaker != null && !audioManager.setCommunicationDevice(speaker)) {
                    @Suppress("DEPRECATION")
                    run { audioManager.isSpeakerphoneOn = true }
                }
            } else {
                // Clearing the explicit speaker route lets Android use the earpiece,
                // headset, or Bluetooth device selected by the user/system.
                audioManager.clearCommunicationDevice()
                @Suppress("DEPRECATION")
                run { audioManager.isSpeakerphoneOn = false }
            }
        } else {
            @Suppress("DEPRECATION")
            run { audioManager.isSpeakerphoneOn = enabled }
        }
    }
}
