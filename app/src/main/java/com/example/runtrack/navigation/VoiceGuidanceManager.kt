package com.example.runtrack.navigation

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class VoiceGuidanceManager(
    context: Context,
    initialEnabled: Boolean = true
) {

    private val appContext: Context = context.applicationContext
    private val audioManager: AudioManager =
        appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var tts: TextToSpeech? = null
    private var isReady: Boolean = false
    private var pendingMessage: String? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var utteranceCounter: Int = 0

    var isEnabled: Boolean = initialEnabled
        set(value) {
            field = value
            if (!value) {
                pendingMessage = null
                tts?.stop()
                abandonAudioFocus()
            }
        }

    init {
        tts = TextToSpeech(appContext) { status ->
            handleTtsInit(status)
        }
    }

    fun toggle(): Boolean {
        isEnabled = !isEnabled
        return isEnabled
    }

    fun speak(message: String, priority: Boolean = false) {
        if (!isEnabled || message.isBlank()) return
        if (!isReady) {
            pendingMessage = message
            return
        }
        requestAudioFocus()
        val queueMode = if (priority) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val utteranceId = "runtrack_nav_${++utteranceCounter}"
        tts?.speak(message, queueMode, null, utteranceId)
    }

    fun speakStartNavigation(routeName: String?, totalMeters: Double) {
        val distanceText = RouteNavigationEngine.formatDistanceVn(totalMeters)
        val routeLabel = if (!routeName.isNullOrBlank()) "tuyến $routeName" else "tuyến đường"
        speak("Bắt đầu dẫn đường $routeLabel, dài $distanceText", priority = true)
    }

    fun shutdown() {
        pendingMessage = null
        isReady = false
        tts?.stop()
        tts?.shutdown()
        tts = null
        abandonAudioFocus()
    }

    private fun handleTtsInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        val engine = tts ?: return
        engine.setAudioAttributes(buildNavAudioAttributes())

        val viResult = engine.setLanguage(Locale("vi", "VN"))
        if (viResult == TextToSpeech.LANG_MISSING_DATA || viResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.getDefault())
        }

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                abandonAudioFocus()
            }

            override fun onError(utteranceId: String?) {
                abandonAudioFocus()
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                abandonAudioFocus()
            }
        })

        isReady = true
        val queued = pendingMessage
        pendingMessage = null
        if (isEnabled && !queued.isNullOrBlank()) {
            speak(queued, priority = true)
        }
    }

    private fun buildNavAudioAttributes(): AudioAttributes {
        return AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    private fun requestAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(buildNavAudioAttributes())
                .setOnAudioFocusChangeListener {}
                .build()
            audioFocusRequest = request
            audioManager.requestAudioFocus(request)
        } else {
            audioManager.requestAudioFocus(
                null,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            )
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            audioFocusRequest = null
        } else {
            audioManager.abandonAudioFocus(null)
        }
    }
}
