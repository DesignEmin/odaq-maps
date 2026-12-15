package com.odaq.maps.navigation

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.odaq.maps.data.model.AppLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

enum class TtsLanguageStatus {
    CHECKING,
    READY,
    MISSING_DATA,
    NOT_SUPPORTED,
    ENGINE_UNAVAILABLE
}

/**
 * F21: Pure JVM maneuver announcement gate preventing duplicate or stale cues across route recalculations.
 */
class ManeuverAnnouncementGate {
    private var lastRouteId: String = ""
    private var lastAnnouncedManeuverIndex: Int = -1
    private var lastAnnouncedStage: Int = 0 // 0=none, 1=far(600m), 2=mid(200m), 3=near(60m)

    fun reset() {
        lastRouteId = ""
        lastAnnouncedManeuverIndex = -1
        lastAnnouncedStage = 0
    }

    /**
     * Returns the announcement stage (1=600m, 2=200m, 3=60m) if a cue should fire now, or null if suppressed.
     */
    fun evaluateStage(routeId: String, maneuverIndex: Int, distanceAlongRouteMeters: Double): Int? {
        if (routeId != lastRouteId) {
            lastRouteId = routeId
            lastAnnouncedManeuverIndex = -1
            lastAnnouncedStage = 0
        }
        if (maneuverIndex < lastAnnouncedManeuverIndex) {
            // Stale backward jump on same route — do not re-announce passed maneuvers
            return null
        }
        if (maneuverIndex > lastAnnouncedManeuverIndex) {
            lastAnnouncedManeuverIndex = maneuverIndex
            lastAnnouncedStage = 0
        }

        val targetStage = when {
            distanceAlongRouteMeters <= 75.0 -> 3
            distanceAlongRouteMeters <= 240.0 -> 2
            distanceAlongRouteMeters <= 650.0 -> 1
            else -> 0
        }
        if (targetStage > lastAnnouncedStage) {
            lastAnnouncedStage = targetStage
            return targetStage
        }
        return null
    }
}

/**
 * F21: Voice navigator with proper AudioFocus request/abandon lifecycle, immediate mute cancellation,
 * Turkish/English voice pack status detection, and Android TTS data install helper.
 */
class VoiceNavigator(context: Context) : TextToSpeech.OnInitListener {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var tts: TextToSpeech? = runCatching { TextToSpeech(appContext, this) }.getOrNull()
    private var isReady = false
    private var currentLanguage = AppLanguage.TURKISH
    private var activeFocusRequest: AudioFocusRequest? = null
    private val activeUtterances = AtomicInteger(0)
    private val utteranceCounter = AtomicInteger(0)

    val announcementGate = ManeuverAnnouncementGate()

    private val _languageStatus = MutableStateFlow(
        if (tts == null) TtsLanguageStatus.ENGINE_UNAVAILABLE else TtsLanguageStatus.CHECKING
    )
    val languageStatus: StateFlow<TtsLanguageStatus> = _languageStatus.asStateFlow()

    @Volatile
    var isEnabled: Boolean = true
        set(value) {
            field = value
            if (!value) {
                // F21: Muting immediately halts current speech, clears queue, and abandons audio focus
                stop()
            }
        }

    private val navAudioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            stop()
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isReady = true
            tts?.setAudioAttributes(navAudioAttributes)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    onUtteranceFinished()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    onUtteranceFinished()
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    onUtteranceFinished()
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    onUtteranceFinished()
                }
            })
            applyLanguage(currentLanguage)
        } else {
            _languageStatus.value = TtsLanguageStatus.ENGINE_UNAVAILABLE
        }
    }

    fun applyLanguage(language: AppLanguage) {
        currentLanguage = language
        if (!isReady) return
        val locale = if (language == AppLanguage.TURKISH) Locale("tr", "TR") else Locale.US
        val res = tts?.setLanguage(locale) ?: TextToSpeech.LANG_NOT_SUPPORTED
        _languageStatus.value = when (res) {
            TextToSpeech.LANG_MISSING_DATA -> TtsLanguageStatus.MISSING_DATA
            TextToSpeech.LANG_NOT_SUPPORTED -> TtsLanguageStatus.NOT_SUPPORTED
            else -> TtsLanguageStatus.READY
        }
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            // Keep default voice usable only for non-missing fallback, while surfacing status honestly
            runCatching { tts?.setLanguage(Locale.getDefault()) }
        }
        tts?.setSpeechRate(1.02f)
    }

    fun speak(text: String, flush: Boolean = true) {
        if (!isEnabled || !isReady || text.isBlank()) return
        if (!requestDuckingFocus()) return

        if (flush) {
            activeUtterances.set(0)
        }
        activeUtterances.incrementAndGet()
        val mode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val id = "odaq_nav_${utteranceCounter.incrementAndGet()}"
        val res = tts?.speak(text, mode, null, id) ?: TextToSpeech.ERROR
        if (res != TextToSpeech.SUCCESS) {
            onUtteranceFinished()
        }
    }

    private fun onUtteranceFinished() {
        if (activeUtterances.decrementAndGet() <= 0) {
            activeUtterances.set(0)
            abandonDuckingFocus()
        }
    }

    private fun requestDuckingFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = activeFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(navAudioAttributes)
                .setOnAudioFocusChangeListener(focusChangeListener)
                .setWillPauseWhenDucked(false)
                .build()
                .also { activeFocusRequest = it }
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                focusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonDuckingFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activeFocusRequest?.let { req ->
                runCatching { audioManager.abandonAudioFocusRequest(req) }
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching { audioManager.abandonAudioFocus(focusChangeListener) }
        }
    }

    fun stop() {
        activeUtterances.set(0)
        runCatching { tts?.stop() }
        abandonDuckingFocus()
    }

    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        isReady = false
    }

    companion object {
        fun buildInstallTtsDataIntent(): Intent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
    }
}
