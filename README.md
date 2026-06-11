# TellCal

A fully offline Android calendar app: type an event in plain English and it
lands on the right day at the right time.

```
Lunch with Sam tomorrow at 1pm
Dentist next friday at 3:30pm for 45 minutes
Yoga from 6pm to 7:30pm
Party on the 4th of July
Conference all day on 3/15
Offsite June 15-17
Team retreat monday to wednesday
```

## No internet, by design

The manifest at `app/src/main/AndroidManifest.xml` declares **zero
permissions** — in particular there is **no `android.permission.INTERNET`**,
and it must never be added. Parsing is rule-based Kotlin running entirely
on-device, and events are stored in a local SQLite database. Nothing ever
leaves the phone.

You can verify the built APK yourself:

```sh
aapt dump permissions app/build/outputs/apk/debug/app-debug.apk
# prints only the package name — no permissions
```

## Features

- **Natural language input** — type "Coffee with Ana tomorrow at 9" and tap
  Add; the parser extracts the title, date, time, and duration.
- **Month grid with event bars** — every event shows up in its day cell with
  its (truncated) name; multi-day events render as a single bar spanning all
  the days they cover, wrapping across week rows. Days with more events than
  fit show "+N".
- **Per-day event list** below the grid; tap a day to see its events,
  long-press an event to delete it.
- All-day events, multi-day ranges ("June 15-17", "monday to wednesday",
  "dec 30 to jan 2"), time ranges ("from 2pm to 4pm"), durations ("for 45
  minutes", "for an hour and a half"), relative dates ("in 3 days",
  "next week"), weekdays ("next friday"), month names ("June 15",
  "4th of July"), and numeric dates ("3/15", "2026-07-04").

## Parsing conventions

| Input | Meaning |
|---|---|
| `at 5` (no am/pm) | Hours 1–7 are PM, 8–12 are AM |
| `friday` / `this friday` | The soonest Friday, today included |
| `next friday` | One week after the soonest Friday |
| `June 15` (no year) | This year, or next year if already past |
| date but no time | All-day event |
| time but no date | Today, or tomorrow if the event already ended |
| no duration given | One hour |

The grammar lives in
`app/src/main/java/com/tellcal/app/parser/NaturalLanguageParser.kt` and is
covered by JUnit tests in `app/src/test/`.

## Building

Requires JDK 17+ and the Android SDK (compileSdk 35). Min SDK is 26
(Android 8.0).

```sh
./gradlew assembleDebug      # build the APK
./gradlew test               # run the parser unit tests
```

## Not supported (yet)

Recurring events ("every monday") and non-English input.
