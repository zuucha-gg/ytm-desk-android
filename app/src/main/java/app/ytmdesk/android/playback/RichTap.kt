package app.ytmdesk.android.playback

import android.os.Build
import android.os.SystemClock
import java.lang.reflect.Constructor
import java.lang.reflect.Method

/** Xiaomi's firmware supplies these classes. No vendor JAR is bundled. */
internal class RichTap private constructor(
    private val createEffect: Method,
    private val createPlayer: Constructor<*>,
    private val start: Method,
    private val stop: Method,
) {
    private var currentPlayer: Any? = null
    private var tailEndMs = 0L
    private var bodiesSupported = true

    fun pulse(pulse: BeatPulse) {
        val now = SystemClock.uptimeMillis()
        val tailActive = now < tailEndMs
        // Treble ticks are texture only; never cut a kick body short for one.
        if (pulse.kind == PulseKind.Tick && tailActive) return
        try {
            play(pulse, bodiesSupported, tailActive, now)
        } catch (error: Exception) {
            if (!bodiesSupported || pulse.bodyMs <= 0) throw error
            // Firmware rejected the continuous event: keep working with clicks only.
            bodiesSupported = false
            if (pulse.intensity > 0) play(pulse, false, tailActive, now)
        }
    }

    private fun play(pulse: BeatPulse, withBody: Boolean, tailActive: Boolean, now: Long) {
        val body = withBody && pulse.bodyMs > 0 && pulse.bodyIntensity > 0
        if (pulse.intensity <= 0 && !body) return
        if (tailActive) currentPlayer?.let { stop.invoke(it) }
        val effect = checkNotNull(createEffect.invoke(null, pattern(pulse, body)))
        currentPlayer = createPlayer.newInstance(effect)
        start.invoke(currentPlayer, 1)
        tailEndMs = if (body) now + pulse.bodyMs else 0L
    }

    private fun pattern(pulse: BeatPulse, body: Boolean): String {
        val events = ArrayList<String>(2)
        if (pulse.intensity > 0) {
            events += """{"Event":{"Type":"transient","RelativeTime":0,"Parameters":{"Intensity":${pulse.intensity.coerceIn(1, 100)},"Frequency":${pulse.sharpness.coerceIn(0, 100)}}}}"""
        }
        if (body) {
            val length = pulse.bodyMs.coerceIn(24, 400)
            val rise = minOf(8, length / 4)
            val knee = maxOf(rise + 1, (length * 0.45).toInt())
            val offset = if (pulse.intensity > 0) 4 else 0
            events += """{"Event":{"Type":"continuous","RelativeTime":$offset,"Duration":$length,"Parameters":{"Intensity":${pulse.bodyIntensity.coerceIn(1, 100)},"Frequency":${pulse.bodySharpness.coerceIn(0, 100)},"Curve":[{"Time":0,"Intensity":0.0,"Frequency":0},{"Time":$rise,"Intensity":1.0,"Frequency":0},{"Time":$knee,"Intensity":0.55,"Frequency":0},{"Time":$length,"Intensity":0.0,"Frequency":0}]}}}"""
        }
        return """{"Metadata":{"Version":1,"Created":"2026-11-19","Description":"Music beat"},"Pattern":[${events.joinToString(",")}]}"""
    }

    fun cancel() {
        val player = currentPlayer ?: return
        currentPlayer = null
        tailEndMs = 0L
        stop.invoke(player)
    }

    companion object {
        fun discover(): RichTap? {
            if (!supportsXiaomiHapticsProbe(Build.MANUFACTURER, Build.BRAND)) return null
            val player = Class.forName("android.os.HapticPlayer")
            if (player.getMethod("isAvailable").invoke(null) != true) return null
            val effect = Class.forName("android.os.DynamicEffect")
            return RichTap(
                effect.getMethod("create", String::class.java),
                player.getConstructor(effect),
                player.getMethod("start", Int::class.javaPrimitiveType),
                player.getMethod("stop"),
            )
        }
    }
}

internal fun supportsXiaomiHapticsProbe(manufacturer: String, brand: String): Boolean {
    val vendor = manufacturer.trim().lowercase()
    val identity = if (vendor.isEmpty() || vendor == "unknown") brand.trim().lowercase() else vendor
    return identity in setOf("xiaomi", "redmi", "poco")
}
