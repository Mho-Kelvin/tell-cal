package com.tellcal.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate

/**
 * Local-only event storage backed by SQLite. Nothing ever leaves the device.
 */
class EventStore(context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_TITLE TEXT NOT NULL,
                $COL_START INTEGER NOT NULL,
                $COL_END INTEGER NOT NULL,
                $COL_ALL_DAY INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_events_start ON $TABLE($COL_START)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // First schema version; nothing to migrate yet.
    }

    fun insert(event: Event): Long {
        val values = ContentValues().apply {
            put(COL_TITLE, event.title)
            put(COL_START, Event.toEpochMillis(event.start))
            put(COL_END, Event.toEpochMillis(event.end))
            put(COL_ALL_DAY, if (event.allDay) 1 else 0)
        }
        return writableDatabase.insert(TABLE, null, values)
    }

    fun delete(id: Long) {
        writableDatabase.delete(TABLE, "$COL_ID = ?", arrayOf(id.toString()))
    }

    /** Events overlapping the given calendar day, all-day events first. */
    fun eventsOn(date: LocalDate): List<Event> = eventsBetween(date, date.plusDays(1))

    /** Events overlapping [fromInclusive, toExclusive), all-day events first. */
    fun eventsBetween(fromInclusive: LocalDate, toExclusive: LocalDate): List<Event> {
        val dayStart = Event.toEpochMillis(fromInclusive.atStartOfDay())
        val dayEnd = Event.toEpochMillis(toExclusive.atStartOfDay())
        val events = mutableListOf<Event>()
        readableDatabase.query(
            TABLE,
            arrayOf(COL_ID, COL_TITLE, COL_START, COL_END, COL_ALL_DAY),
            "$COL_START < ? AND $COL_END > ?",
            arrayOf(dayEnd.toString(), dayStart.toString()),
            null, null,
            "$COL_ALL_DAY DESC, $COL_START ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                events.add(
                    Event(
                        id = cursor.getLong(0),
                        title = cursor.getString(1),
                        start = Event.fromEpochMillis(cursor.getLong(2)),
                        end = Event.fromEpochMillis(cursor.getLong(3)),
                        allDay = cursor.getInt(4) == 1
                    )
                )
            }
        }
        return events
    }

    companion object {
        private const val DB_NAME = "events.db"
        private const val DB_VERSION = 1
        private const val TABLE = "events"
        private const val COL_ID = "_id"
        private const val COL_TITLE = "title"
        private const val COL_START = "start_millis"
        private const val COL_END = "end_millis"
        private const val COL_ALL_DAY = "all_day"
    }
}
