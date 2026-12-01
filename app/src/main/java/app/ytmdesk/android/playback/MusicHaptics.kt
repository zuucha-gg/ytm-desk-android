package app.ytmdesk.android.playback

import android.content.Context
import android.media.audiofx.AudioEffect
import android.media.audiofx.HapticGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi
import app.ytmdesk.android.core.Diagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Called on the player's application thread. The service owns the effect's lifetime. */
internal class MusicHaptics(context: Context) {
    enum class Status { Idle, Enabled, Failed }

    private val richTap: RichTap? by lazy {
        runCatching { RichTap.discover() }
            .onFailure { Diagnostics.record("playback.haptics.mihaptic_unavailable", it) }
            .getOrNull()
    }
    private val vibrator: Vibrator? by lazy {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }.getOrNull()
    }
    private val vibratorSupported: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && vibrator?.hasVibrator() == true
    }
    private val vendorFailed = MutableStateFlow(false)
    val vendorUnavailable = vendorFailed.asStateFlow()
    val useRichTap: Boolean get() = !vendorFailed.value && richTap != null
    private val nativeSupported: Boolean by lazy {
        val available = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { Platform.isAvailable() }
                .onFailure { Diagnostics.record("playback.haptics.check_failed", it) }
                .getOrDefault(false)
        Diagnostics.record(if (available) "playback.haptics.supported" else "playback.haptics.unsupported")
        available
    }
    val useVibrator: Boolean get() = !useRichTap && !nativeSupported && vibratorSupported
    val useBeatEngine: Boolean get() = useRichTap || useVibrator
    val supported: Boolean get() = useRichTap || nativeSupported || vibratorSupported

    private val mutableStatus = MutableStateFlow(Status.Idle)
    val status = mutableStatus.asStateFlow()
    val offlineTimelineActive = MutableStateFlow(false)
    private var effect: AudioEffect? = null
    private var sessionId = 0
    private var lastVibratorPulseAt = 0L

    fun update(requested: Boolean, audioSessionId: Int) {
        if (requested && useBeatEngine) return
        if (!requested || audioSessionId <= 0 || !nativeSupported || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            stop()
            return
        }
        if (effect != null && sessionId == audioSessionId) return

        stop()
        runCatching {
            val generator = checkNotNull(Platform.create(audioSessionId))
            effect = generator
            check(generator.setEnabled(true) == AudioEffect.SUCCESS)
            sessionId = audioSessionId
        }.onSuccess {
            mutableStatus.value = Status.Enabled
            Diagnostics.record("playback.haptics.enabled")
        }.onFailure {
            stop()
            mutableStatus.value = Status.Failed
            Diagnostics.record("playback.haptics.enable_failed", it)
        }
    }

    fun pulse(pulse: BeatPulse, strengthPercent: Int = 100) {
        val scaled = pulse.scaled(strengthPercent)
        if (useRichTap) {
            val player = richTap ?: return
            if (mutableStatus.value == Status.Failed) return
            runCatching { player.pulse(scaled) }
                .onSuccess {
                    if (mutableStatus.value != Status.Enabled) {
                        mutableStatus.value = Status.Enabled
                        Diagnostics.record("playback.haptics.mihaptic_started")
                    }
                }
                .onFailure {
                    runCatching { player.cancel() }
                        .onFailure { Diagnostics.record("playback.haptics.mihaptic_stop_failed", it) }
                    stop()
                    mutableStatus.value = Status.Failed
                    vendorFailed.value = true
                    Diagnostics.record("playback.haptics.mihaptic_failed", it)
                }
            return
        }
        if (useVibrator) {
            pulseVibrator(scaled)
        }
    }

    private fun pulseVibrator(scaled: BeatPulse) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val vib = vibrator ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastVibratorPulseAt < 28L) return
        val hasAmp = vib.hasAmplitudeControl()
        fun toAmp(level: Int): Int = ((level.coerceIn(1, 100) / 100.0) * 255.0).toInt().coerceIn(1, 255)
        val effectToPlay: VibrationEffect = if (hasAmp) {
            when {
                scaled.intensity > 0 && scaled.bodyMs > 0 && scaled.bodyIntensity > 0 ->
                    VibrationEffect.createWaveform(
                        longArrayOf(14L, scaled.bodyMs.coerceIn(15, 90).toLong()),
                        intArrayOf(toAmp(scaled.intensity), toAmp(scaled.bodyIntensity)),
                        -1,
                    )
                scaled.intensity > 0 -> {
                    val dur = when (scaled.kind) {
                        PulseKind.Tick -> 10L
                        PulseKind.Snare -> 18L
                        PulseKind.Kick -> 24L
                        PulseKind.Groove -> 20L
                    }
                    VibrationEffect.createOneShot(dur, toAmp(scaled.intensity))
                }
                scaled.bodyMs > 0 && scaled.bodyIntensity > 0 ->
                    VibrationEffect.createOneShot(scaled.bodyMs.coerceIn(15, 90).toLong(), toAmp(scaled.bodyIntensity))
                else -> return
            }
        } else {
            val peak = maxOf(scaled.intensity, scaled.bodyIntensity)
            if (peak < 28 || scaled.kind == PulseKind.Tick || scaled.kind == PulseKind.Groove) return
            val dur = if (scaled.kind == PulseKind.Kick) 22L else 14L
            VibrationEffect.createOneShot(dur, VibrationEffect.DEFAULT_AMPLITUDE)
        }
        lastVibratorPulseAt = now
        runCatching { vib.vibrate(effectToPlay) }
            .onSuccess {
                if (mutableStatus.value != Status.Enabled) {
                    mutableStatus.value = Status.Enabled
                    Diagnostics.record("playback.haptics.vibrator_started")
                }
            }
            .onFailure {
                mutableStatus.value = Status.Failed
                Diagnostics.record("playback.haptics.vibrator_failed", it)
            }
    }

    fun stop() {
        if (mutableStatus.value == Status.Enabled || mutableStatus.value == Status.Failed) {
            richTap?.let { player ->
                runCatching { player.cancel() }
                    .onFailure { Diagnostics.record("playback.haptics.mihaptic_stop_failed", it) }
            }
            if (useVibrator) {
                runCatching { vibrator?.cancel() }
            }
        }
        effect?.let { generator ->
            runCatching { generator.setEnabled(false) }
                .onFailure { Diagnostics.record("playback.haptics.disable_failed", it) }
            runCatching { generator.release() }
                .onFailure { Diagnostics.record("playback.haptics.release_failed", it) }
        }
        effect = null
        sessionId = 0
        mutableStatus.value = Status.Idle
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private object Platform {
        fun isAvailable() = HapticGenerator.isAvailable()
        fun create(audioSessionId: Int): AudioEffect? = HapticGenerator.create(audioSessionId)
    }
}
