package com.tellcal.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.tellcal.app.data.Event
import java.time.format.DateTimeFormatter

class EventAdapter(
    private val onLongPress: (Event) -> Unit
) : RecyclerView.Adapter<EventAdapter.ViewHolder>() {

    private val events = mutableListOf<Event>()

    fun submit(newEvents: List<Event>) {
        events.clear()
        events.addAll(newEvents)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_event, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(events[position])
    }

    override fun getItemCount(): Int = events.size

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val title: TextView = view.findViewById(R.id.eventTitle)
        private val time: TextView = view.findViewById(R.id.eventTime)

        fun bind(event: Event) {
            title.text = event.title
            time.text = if (event.allDay) {
                itemView.context.getString(R.string.all_day)
            } else {
                itemView.context.getString(
                    R.string.time_range,
                    TIME_FORMAT.format(event.start),
                    TIME_FORMAT.format(event.end)
                )
            }
            itemView.setOnLongClickListener {
                onLongPress(event)
                true
            }
        }
    }

    companion object {
        private val TIME_FORMAT = DateTimeFormatter.ofPattern("h:mm a")
    }
}
