package app.ytmdesk.android.core

import com.metrolist.innertubex.extraction.AudioQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import java.io.EOFException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

enum class NetworkQuality {
    GOOD,
    POOR,
    OFFLINE,
}

internal class NetworkQualityTracker(
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private var hasInternet: Boolean = true
    private var validated: Boolean = true
    private var downstreamKbps: Int = 0
    private var manualOffline: Boolean = false
    private var degradedUntilMs: Long = 0L
    private val rebufferTimes = ArrayDeque<Long>()

    fun updateConnectivity(hasInternet: Boolean, validated: Boolean, downstreamKbps: Int): NetworkQuality =
        synchronized(lock) {
            this.hasInternet = hasInternet
            this.validated = validated
            this.downstreamKbps = downstreamKbps
            if (!hasInternet) {
                rebufferTimes.clear()
            }
            evaluateLocked(clockMs())
        }

    fun updateManualOffline(manualOffline: Boolean): NetworkQuality =
        synchronized(lock) {
            this.manualOffline = manualOffline
            evaluateLocked(clockMs())
        }

    fun recordFailure(): NetworkQuality =
        synchronized(lock) {
            val now = clockMs()
            degradedUntilMs = maxOf(degradedUntilMs, now + POOR_COOLDOWN_MS)
            evaluateLocked(now)
        }

    fun recordSuccess(elapsedMs: Long): NetworkQuality =
        synchronized(lock) {
            val now = clockMs()
            when {
                elapsedMs >= SLOW_REQUEST_MS -> {
                    degradedUntilMs = maxOf(degradedUntilMs, now + POOR_COOLDOWN_MS)
                }
                elapsedMs in 0..FAST_RECOVERY_MS -> {
                    degradedUntilMs = 0L
                    rebufferTimes.clear()
                }
            }
            evaluateLocked(now)
        }

    fun recordRebuffer(): NetworkQuality =
        synchronized(lock) {
            val now = clockMs()
            rebufferTimes.addLast(now)
            while (rebufferTimes.isNotEmpty() && now - rebufferTimes.first() > REBUFFER_WINDOW_MS) {
                rebufferTimes.removeFirst()
            }
            if (rebufferTimes.size >= REBUFFER_THRESHOLD) {
                degradedUntilMs = maxOf(degradedUntilMs, now + POOR_COOLDOWN_MS)
            }
            evaluateLocked(now)
        }

    fun hasPhysicalInternet(): Boolean = synchronized(lock) { hasInternet }

    fun current(): NetworkQuality = synchronized(lock) { evaluateLocked(clockMs()) }

    private fun evaluateLocked(now: Long): NetworkQuality {
        if (manualOffline || !hasInternet) return NetworkQuality.OFFLINE
        val lowBandwidth = downstreamKbps in 1..LOW_BANDWIDTH_KBPS
        val inCooldown = now < degradedUntilMs
        if (!validated || lowBandwidth || inCooldown) return NetworkQuality.POOR
        return NetworkQuality.GOOD
    }

    companion object {
        const val LOW_BANDWIDTH_KBPS = 1500
        const val POOR_COOLDOWN_MS = 45_000L
        const val SLOW_REQUEST_MS = 3_500L
        const val FAST_RECOVERY_MS = 1_500L
        const val REBUFFER_WINDOW_MS = 20_000L
        const val REBUFFER_THRESHOLD = 2

        fun selectAdaptiveStreamQuality(preferred: AudioQuality, quality: NetworkQuality): AudioQuality =
            if (preferred == AudioQuality.AUTO && quality == NetworkQuality.POOR) AudioQuality.LOW else preferred

        fun isTransientNetworkError(error: Throwable): Boolean {
            val chain = generateSequence(error) { it.cause }
            return chain.any { cause ->
                cause is SocketTimeoutException ||
                    cause is SocketException ||
                    cause is UnknownHostException ||
                    cause is ConnectException ||
                    cause is EOFException ||
                    cause is InterruptedIOException ||
                    cause is TimeoutCancellationException ||
                    (cause.message?.let { msg ->
                        msg.contains("HTTP 429") ||
                            msg.contains("HTTP 500") ||
                            msg.contains("HTTP 502") ||
                            msg.contains("HTTP 503") ||
                            msg.contains("HTTP 504") ||
                            msg.contains("timeout", ignoreCase = true)
                    } == true)
            }
        }

        suspend fun <T> retryTransient(
            maxRetries: Int = 2,
            baseDelayMs: Long = 500L,
            isTransient: (Throwable) -> Boolean = ::isTransientNetworkError,
            delayFn: suspend (Long) -> Unit = { delay(it) },
            block: suspend (attempt: Int) -> T,
        ): T {
            var attempt = 0
            while (true) {
                try {
                    return block(attempt)
                } catch (cancelled: CancellationException) {
                    if (cancelled is TimeoutCancellationException && attempt < maxRetries && isTransient(cancelled)) {
                        attempt++
                        delayFn(baseDelayMs * attempt)
                        continue
                    }
                    throw cancelled
                } catch (error: Throwable) {
                    if (attempt >= maxRetries || !isTransient(error)) throw error
                    attempt++
                    delayFn(baseDelayMs * attempt)
                }
            }
        }
    }
}
