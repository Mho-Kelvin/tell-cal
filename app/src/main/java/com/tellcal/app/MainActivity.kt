package com.tellcal.app

import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CalendarView
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import com.tellcal.app.data.Event
import com.tellcal.app.data.EventStore
import com.tellcal.app.parser.NaturalLanguageParser
import com.tellcal.app.parser.ParsedEvent
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class MainActivity : AppCompatActivity() {

    private lateinit var store: EventStore
    private lateinit var adapter: EventAdapter
    private lateinit var calendarView: CalendarView
    private lateinit var dayHeader: TextView
    private lateinit var emptyView: TextView
    private lateinit var input: EditText

    private var selectedDate: LocalDate = LocalDate.now()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        store = EventStore(this)

        calendarView = findViewById(R.id.calendarView)
        dayHeader = findViewById(R.id.dayHeader)
        emptyView = findViewById(R.id.emptyView)
        input = findViewById(R.id.eventInput)
        val addButton: Button = findViewById(R.id.addButton)
        val recycler: RecyclerView = findViewById(R.id.eventList)

        adapter = EventAdapter(::confirmDelete)
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        calendarView.setOnDateChangeListener { _, year, month, day ->
            selectedDate = LocalDate.of(year, month + 1, day)
            refresh()
        }

        addButton.setOnClickListener { addFromInput() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                addFromInput()
                true
            } else {
                false
            }
        }

        refresh()
    }

    override fun onDestroy() {
        store.close()
        super.onDestroy()
    }

    private fun addFromInput() {
        val text = input.text.toString()
        val parsed = NaturalLanguageParser.parse(text)
        if (parsed == null) {
            Snackbar.make(input, R.string.parse_hint, Snackbar.LENGTH_LONG).show()
            return
        }

        store.insert(Event(0, parsed.title, parsed.start, parsed.end, parsed.allDay))
        input.setText("")

        selectedDate = parsed.start.toLocalDate()
        calendarView.date = selectedDate
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        refresh()

        Snackbar.make(
            input,
            getString(R.string.added_event, parsed.title, describeWhen(parsed)),
            Snackbar.LENGTH_LONG
        ).show()
    }

    private fun describeWhen(parsed: ParsedEvent): String {
        val day = DAY_FORMAT.format(parsed.start)
        return if (parsed.allDay) {
            getString(R.string.when_all_day, day)
        } else {
            getString(
                R.string.when_timed,
                day,
                TIME_FORMAT.format(parsed.start),
                TIME_FORMAT.format(parsed.end)
            )
        }
    }

    private fun confirmDelete(event: Event) {
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_title)
            .setMessage(getString(R.string.delete_message, event.title))
            .setPositiveButton(R.string.delete) { _, _ ->
                store.delete(event.id)
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun refresh() {
        dayHeader.text = HEADER_FORMAT.format(selectedDate)
        val events = store.eventsOn(selectedDate)
        adapter.submit(events)
        emptyView.visibility = if (events.isEmpty()) TextView.VISIBLE else TextView.GONE
    }

    companion object {
        private val HEADER_FORMAT = DateTimeFormatter.ofPattern("EEEE, MMMM d")
        private val DAY_FORMAT = DateTimeFormatter.ofPattern("EEE, MMM d")
        private val TIME_FORMAT = DateTimeFormatter.ofPattern("h:mm a")
    }
}
