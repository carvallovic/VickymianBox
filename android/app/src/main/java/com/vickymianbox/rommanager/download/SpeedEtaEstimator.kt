package com.vickymianbox.rommanager.download

import kotlin.math.ceil

data class SpeedEstimate(
    val downloadSpeed: Long,
    val etaSeconds: Long?,
    val stalled: Boolean
)

class SpeedEtaEstimator(
    private val windowMs: Long = SPEED_WINDOW_MS,
    private val stallDisplayMs: Long = STALL_DISPLAY_MS
) {
    private data class Sample(val timeMs: Long, val bytes: Long)

    private val samples = ArrayDeque<Sample>()
    private var lastByteIncreaseMs: Long = 0L
    private var highestBytes: Long = 0L

    @Synchronized
    fun sample(downloadedBytes: Long, totalBytes: Long, nowMs: Long = System.currentTimeMillis()): SpeedEstimate {
        val safeBytes = downloadedBytes.coerceAtLeast(0L)
        if (samples.isEmpty() || safeBytes < highestBytes) {
            samples.clear()
            samples.addLast(Sample(nowMs, safeBytes))
            highestBytes = safeBytes
            lastByteIncreaseMs = nowMs
        } else {
            if (safeBytes > highestBytes) {
                highestBytes = safeBytes
                lastByteIncreaseMs = nowMs
            }
            val tail = samples.last()
            if (samples.size > 1 && nowMs - tail.timeMs < 200L) {
                samples.removeLast()
            }
            samples.addLast(Sample(nowMs, safeBytes))
        }
        return compute(safeBytes, totalBytes, nowMs)
    }

    @Synchronized
    fun peek(downloadedBytes: Long, totalBytes: Long, nowMs: Long = System.currentTimeMillis()): SpeedEstimate {
        val safeBytes = downloadedBytes.coerceAtLeast(0L)
        if (samples.isEmpty()) {
            return SpeedEstimate(0L, null, false)
        }
        return compute(safeBytes, totalBytes, nowMs)
    }

    private fun compute(currentBytes: Long, totalBytes: Long, nowMs: Long): SpeedEstimate {
        val cutoff = nowMs - windowMs
        while (samples.size > 2 && samples[1].timeMs <= cutoff) {
            samples.removeFirst()
        }

        val oldest = samples.first()
        val elapsedMs = (nowMs - oldest.timeMs).coerceAtLeast(0L)
        val deltaBytes = (currentBytes - oldest.bytes).coerceAtLeast(0L)
        val idleMs = (nowMs - lastByteIncreaseMs).coerceAtLeast(0L)
        val stalled = totalBytes != currentBytes && idleMs >= stallDisplayMs

        val speed = if (elapsedMs >= 400L && deltaBytes > 0L && !stalled) {
            ((deltaBytes * 1000.0) / elapsedMs.toDouble()).toLong().coerceAtLeast(0L)
        } else {
            0L
        }

        val etaSeconds: Long? = when {
            totalBytes <= 0L -> null
            currentBytes >= totalBytes -> 0L
            stalled || speed <= 0L -> null
            else -> ceil((totalBytes - currentBytes).toDouble() / speed.toDouble()).toLong().coerceAtLeast(1L)
        }

        return SpeedEstimate(
            downloadSpeed = if (stalled) 0L else speed,
            etaSeconds = etaSeconds,
            stalled = stalled
        )
    }

    companion object {
        const val SPEED_WINDOW_MS = 10_000L
        const val STALL_DISPLAY_MS = 5_000L
    }
}
