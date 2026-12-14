package com.fitpulse.link

import java.util.Locale
import kotlin.math.abs

enum class Phase { IDLE, SET, REST, READY }

/** Both devices render from one timestamp. No one-second messages over Bluetooth. */
data class WorkoutTimer(
    val session: Long,
    val phase: Phase = Phase.IDLE,
    val since: Long = session,
    val targetSec: Int = 0,
    val changedAt: Long = since,
    val readyBpm: Int = 0
) {
    fun elapsed(now: Long): Int {
        val end = if (phase == Phase.READY) changedAt else now
        return ((end - since).coerceAtLeast(0) / 1000).toInt()
    }

    val timedRest get() = phase == Phase.REST && targetSec > 0

    fun display(now: Long): String {
        val seconds = elapsed(now)
        val delta = if (timedRest) targetSec - seconds else seconds
        return (if (delta < 0) "+" else "") + clock(abs(delta))
    }

    fun progress(now: Long): Float? =
        if (timedRest) (elapsed(now).toFloat() / targetSec).coerceIn(0f, 1f) else null

    // A target duration is a guideline. Only a fresh sample from this rest can finish it.
    fun checkRest(now: Long, sample: Reading?): WorkoutTimer {
        if (phase != Phase.REST) return this
        val bpm = sample?.current(now, since) ?: return this
        return if (bpm in 1 until HR_TARGET) copy(phase = Phase.READY, changedAt = now, readyBpm = bpm)
        else this
    }

    fun encode() = "$session/${phase.name}/$since/$targetSec/$changedAt/$readyBpm".toByteArray()

    companion object {
        const val HR_TARGET = 120
        fun clock(seconds: Int) = String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)

        fun receive(data: ByteArray, session: Long, previous: WorkoutTimer?, now: Long): WorkoutTimer? {
            if (data.size !in 1..128) return null
            val parts = data.decodeToString().split('/')
            if (parts.size != 6 || parts[0].toLongOrNull() != session) return null
            val phase = Phase.entries.find { it.name == parts[1] } ?: return null
            val since = parts[2].toLongOrNull() ?: return null
            val target = parts[3].toIntOrNull() ?: return null
            val changed = parts[4].toLongOrNull() ?: return null
            val bpm = parts[5].toIntOrNull() ?: return null
            if (since < session || changed !in since..now + 2000 || target !in 0..600) return null
            if (previous != null && changed <= previous.changedAt) return null
            if (phase == Phase.READY && bpm !in 1 until HR_TARGET) return null
            return WorkoutTimer(session, phase, since, target, changed, bpm)
        }
    }
}
