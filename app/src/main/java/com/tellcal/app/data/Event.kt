package com.tellcal.app.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

data class Event(
    val id: Long,
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean
) {
    companion object {
        fun toEpochMillis(dt: LocalDateTime): Long =
            dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        fun fromEpochMillis(millis: Long): LocalDateTime =
            LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
    }
}
