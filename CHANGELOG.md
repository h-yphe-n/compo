# Changelog

This fork of [TechPonzo/TaskDav](https://github.com/TechPonzo/TaskDav) (Kotlin / Jetpack Compose CalDAV client for tasks, calendar and notes, built for Nextcloud) documents every change compared to the original project.

> Status: most of the changes below were developed without a local device test. They compile via GitHub Actions; behaviour on real devices and servers should be verified before relying on them.

## Database

Room schema version 7 → 11, all with real migrations (no data loss). `fallbackToDestructiveMigration` was removed; only the very old, unsupported schemas 1–6 are still rebuilt.

| Migration | Changes |
|---|---|
| 7 → 8 | `tasks`/`events`: `reminderMinutes`, `reminderSound`; `events`: `attendees` |
| 8 → 9 | `collections`: `accountId`, `lastPulledCtag` |
| 9 → 10 | `collections`: `colorLocked` |
| 10 → 11 | `tasks`: `rrule`; `events`: `tzid`, `floating` |

## Sync and server compatibility

- **Fixed:** VJOURNAL (notes) upload failed with HTTP 400 because DTSTART was missing or invalid.
- **Fixed:** notes were duplicated during sync (sync lock, non-cancellable writes).
- **Cheaper sync:** collections are only fetched when their ctag changed; configurable sync interval; optional "Wi-Fi only" (unmetered network constraint).
- **Android backup disabled** (credentials and data are no longer part of device backups).
- Contacts (CardDAV) are used to resolve attendees; "With …" lines are shown for events with attendees.
- Server status chip showing connection/sync state.

## Calendar

- **All-day events** handled correctly (UTC-midnight dates, exclusive end date).
- **Google-style month view** (new view mode "Month (like Google Calendar)"):
  - fixed 6-row grid with equal rows/columns that stays the same size across months and ends above the "+ New event" button;
  - tapping any part of a day, including events, opens that day's schedule;
  - long-press creates an event;
  - multi-day all-day events are drawn as one continuous bar across the days;
  - overflow is shown as "+N".
- **Week view rebuilt** as a Google-style week grid: seven equally wide columns, 24 equally high hour rows, all-day bars on top, side-by-side overlapping events, now-line, tap on an empty slot creates an event.
- **Day view:** overlapping or parallel events are shown side by side with narrower blocks; the last hours (22–24 h) can be scrolled above the bottom navigation bar.
- **Swipe left/right** switches day/week/month/year depending on the current view.
- Month bars, per-calendar colours (user-chosen colour is kept when the server colour changes) and event type colours.
- Shared overlap/lane layout helpers (`EventLayout.kt`).

- **Duplicate event:** "Duplicate" button in the event editor turns the open event into a new one with the same content.
- **Event filter:** filter button in the calendar header; filters all views by search text (title, place, notes, attendees), all-day / timed, recurring, with attendees, with location, with reminder (in addition to the existing per-calendar chips).
- **Public holidays (optional):** Settings → Holidays. Downloads holidays of a country (and region/state) from the public API date.nager.at only after tapping "Download holidays"; only year and country code are sent. Stored in a local-only calendar (`local://holidays/…`) that is never synced to the CalDAV server and can be removed again. Privacy text updated.

## Recurring events and tasks

- New repeat drop-down in the event and task editor: does not repeat, every day, every weekday (Mon–Fri), Saturday & Sunday, every week, every month, every year, custom.
- Custom repeat dialog: interval in days/weeks/months/years, weekdays, monthly mode (day X, n-th weekday such as "second Tuesday" or "last Friday", last day), end after N times or on a date.
- "n-th workday of the month" (1st–23rd or last, Mon–Fri) in the custom repeat dialog.
- Optional "skip public holidays" for weekday rules and n-th workday rules: holidays from the downloaded holiday calendars are skipped (the n-th workday is counted without them). The option is stored as `X-TASKDAV-SKIP-HOLIDAYS` in the iCalendar item; other clients ignore it and show the plain rule.
- Rules created by other clients that the UI cannot model are preserved and shown read-only.
- **Daylight saving time / time zones:** occurrences keep their local clock time (7:00 stays 7:00 in summer and winter). Recurrence is evaluated on the wall clock, not in UTC. Recurring events created here are written as floating time and follow the device time zone; series with a fixed time zone from other clients keep that zone (`TZID` and `VTIMEZONE`).
- **Recurring tasks** use the same repeat drop-down (requires a due date; the editor shows a hint otherwise): completing a task moves its due date to the next occurrence (end by count or until date supported).
- Known limitation: edits always apply to the whole series; single occurrences cannot be changed or deleted yet.

## Reminders

- Local reminders for events and tasks (silent or with sound) through one `AlarmManager` alarm; survive reboot, time and time-zone changes.
- **Snooze:** notification buttons for 10 minutes, 1 hour and tomorrow 9:00; snoozed reminders survive restarts.

## Notes

- Undo button in the note editor (last 5 steps, history discarded afterwards).
- Search across all notes.
- Markdown preview toggle (bold, headings, checklists).
- Convert a note into a task or an event.

## Widgets

- Calendar and agenda widgets (Glance).
- Quick-capture widget for tasks, events and notes.

## Appearance and settings

- German user interface (new strings exist in English and German; Spanish and Italian fall back to English).
- Light / dark / automatic theme in the settings.
- Sans-serif fonts only (serif font removed from the UI); modern font for the time picker.
- Colour picker with direct selection (hue/saturation/value) and HTML hex input; note, task and event colours adapt to a matching palette.
- Per-calendar colour selection.

## Accounts

- The UI for adding a second sync account was removed (`ExtraAccountsSection.kt` is dead code and can be deleted).

## Fixes

- Fixed build errors caused by a local variable named `app` shadowing the `app.taskdav` package (use imports instead of fully qualified names).
- Fixed ical4j import for `TimeZoneRegistryFactory`.

## Not changed / notes

- Unused `fraunces_*.ttf` font files can be deleted manually.
- Reminders fire locally; Android battery optimisation may delay them on some devices.

## App identity

- **Renamed to "compo"** (from Latin *componere*, "put together / organise"). Only the visible name changed (`app_name`, widget labels, onboarding, privacy text); package/`applicationId` and code names stay `taskdav`, so updates and existing data keep working. Credits keep the reference to the original TaskDav project (GPLv3).
- **New launcher icon:** two nested open rings forming a "c" plus a dot (plum / lavender / pink / yellow). Adaptive icon with separate foreground, background and a monochrome layer for Android 13+ themed icons (`mipmap-anydpi-v26/ic_compo.xml`). The account/authenticator icon uses the same artwork as a plain vector (`drawable/ic_launcher.xml`).
- **Default colour scheme** changed from forest green to the compo plum/violet (seed `#6B21A8`); light/dark palettes, task/event/note accent colours, window background and widget previews follow. A saved custom colour is kept; Appearance → "Reset to compo colours" returns to the new default.

## Editors

- **Target lists:** the event editor only offers calendars that accept events (no pure task lists, no local holiday calendars); the task editor only offers task lists (VTODO). If the account has pure task lists, calendars that merely also allow tasks are hidden there. The list an existing item already lives in always stays selectable (`CollectionKinds.kt`).
- **Defaults for new items:** Settings → Collections has "Default calendar" and "Default task list". New events/tasks preselect them (an active calendar/list filter still wins); the editor dropdown still allows changing it. Stored as hrefs in the appearance DataStore.

## Build and release

- **Updates without uninstalling:** CI builds are signed with a fixed key from GitHub secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) instead of the random per-runner debug key, and `versionCode` is `GITHUB_RUN_NUMBER + 100`. Without the secrets the workflow still builds (with a warning), but with a random key.

