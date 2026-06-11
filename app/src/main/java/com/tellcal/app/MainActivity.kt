package com.tellcal.app

import android.os.Bundle
import android.view.inputmethod.EditorInfo
import android.widget.Button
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
import java.time.YearMonth
import java.time.format.DateTimeFormatter

class MainActivity : AppCompatActivity() {

    private lateinit var store: EventStore
    private lateinit var adapter: EventAdapter
    private lateinit var monthView: MonthView
    private lateinit var monthLabel: TextView
    private lateinit var dayHeader: TextView
    private lateinit var emptyView: TextView
    private lateinit var input: EditText

    private var currentMonth: YearMonth = YearMonth.now()
    private var selectedDate: LocalDate = LocalDate.now()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        store = EventStore(this)

        monthView = findViewById(R.id.monthView)
        monthLabel = findViewById(R.id.monthLabel)
        dayHeader = findViewById(R.id.dayHeader)
        emptyView = findViewById(R.id.emptyView)
        input = findViewById(R.id.eventInput)
        val prevMonth: Button = findViewById(R.id.prevMonth)
        val nextMonth: Button = findViewById(R.id.nextMonth)
        val addButton: Button = findViewById(R.id.addButton)
        val recycler: RecyclerView = findViewById(R.id.eventList)

        adapter = EventAdapter(::confirmDelete)
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        monthView.onDateSelected = { date ->
            selectedDate = date
            currentMonth = YearMonth.from(date)
            refresh()
        }
        prevMonth.setOnClickListener {
            currentMonth = currentMonth.minusMonths(1)
            refresh()
        }
        nextMonth.setOnClickListener {
            currentMonth = currentMonth.plusMonths(1)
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
        currentMonth = YearMonth.from(selectedDate)
        refresh()

        Snackbar.make(
            input,
            getString(R.string.added_event, parsed.title, describeWhen(parsed)),
            Snackbar.LENGTH_LONG
        ).show()
    }

    private fun describeWhen(parsed: ParsedEvent): String {
        val day = DAY_FORMAT.format(parsed.start)
        return when {
            parsed.allDay && parsed.end.toLocalDate().isAfter(parsed.start.toLocalDate()) ->
                getString(R.string.when_multi_day, day, DAY_FORMAT.format(parsed.end))
            parsed.allDay -> getString(R.string.when_all_day, day)
            else -> getString(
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
        monthLabel.text = MONTH_FORMAT.format(currentMonth)
        // A week of slack on both sides covers the leading/trailing days of
        // adjacent months shown in the grid.
        val monthEvents = store.eventsBetween(
            currentMonth.atDay(1).minusDays(7),
            currentMonth.atEndOfMonth().plusDays(8)
        )
        monthView.setData(currentMonth, selectedDate, monthEvents)

        dayHeader.text = HEADER_FORMAT.format(selectedDate)
        val events = store.eventsOn(selectedDate)
        adapter.submit(events)
        emptyView.visibility = if (events.isEmpty()) TextView.VISIBLE else TextView.GONE
    }

    companion object {
        private val MONTH_FORMAT = DateTimeFormatter.ofPattern("MMMM yyyy")
        private val HEADER_FORMAT = DateTimeFormatter.ofPattern("EEEE, MMMM d")
        private val DAY_FORMAT = DateTimeFormatter.ofPattern("EEE, MMM d")
        private val TIME_FORMAT = DateTimeFormatter.ofPattern("h:mm a")
    }
}
