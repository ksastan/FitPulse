package com.fitpulse.link

import java.nio.ByteBuffer

/** The Data Layer scopes messages by application ID and signing certificate. */
object Link {
    const val READY = "/fitpulse/ready"
    const val START = "/fitpulse/start"
    const val STOP = "/fitpulse/stop"
    const val TIMER = "/fitpulse/timer"
    const val PULSE = "/fitpulse/pulse"
    const val STATUS = "/fitpulse/status"
    const val BUSY = "/fitpulse/busy"
    const val MAX_BATCH = 256

    fun encode(session: Long, values: List<Reading>): ByteArray {
        require(values.size in 1..MAX_BATCH)
        val buffer = ByteBuffer.allocate(8 + 12 * values.size).putLong(session)
        values.forEach { buffer.putLong(it.time).putInt(it.bpm) }
        return buffer.array()
    }

    fun decode(data: ByteArray, session: Long, now: Long): List<Reading> {
        if (data.size !in 20..(8 + 12 * MAX_BATCH) || (data.size - 8) % 12 != 0) return emptyList()
        val buffer = ByteBuffer.wrap(data)
        if (buffer.long != session) return emptyList()
        return List(buffer.remaining() / 12) { Reading(buffer.long, buffer.int) }
            .filter { it.time in session..now + 2000 && it.bpm in 1..300 }
    }
}

data class Reading(val time: Long, val bpm: Int) {
    fun current(now: Long, since: Long): Int? =
        bpm.takeIf { time >= since && now - time in 0..10_000 }
}

enum class Sport(val title: String, val wire: String) {
    GYM("Силовая", "strength"),
    TENNIS("Теннис", "tennis"),
    SQUASH("Сквош", "squash"),
    VOLLEYBALL("Волейбол", "volleyball"),
    RUNNING("Бег", "running"),
    BIKING("Велосипед", "cycling"),
    WALKING("Ходьба", "walking"),
    CARDIO("Другое кардио", "cardio");

    val cardio get() = this != GYM

    companion object {
        val cardioTypes = entries.filter { it.cardio }
        fun from(code: String?) = entries.firstOrNull { it.name == code }
    }
}

data class Command(val session: Long, val sport: Sport) {
    fun encode() = "$session/${sport.wire}".toByteArray()

    companion object {
        fun parse(bytes: ByteArray): Command? {
            val text = bytes.decodeToString()
            val id = text.substringBefore('/').toLongOrNull()?.takeIf { it > 0 } ?: return null
            return Sport.entries.firstOrNull { it.wire == text.substringAfter('/') }?.let { Command(id, it) }
        }
    }
}
