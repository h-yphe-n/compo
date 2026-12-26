# compo

**Tasks, calendar and notes for Android, synced with your own Nextcloud (CalDAV) or kept on the device.**

compo is a personal fork of [TaskDav](https://github.com/TechPonzo/TaskDav) by Juan Curti (TechPonzo). The app was renamed to *compo*. The Android package name (application ID) is `app.compo`, so compo installs as its own app next to the original TaskDav. 

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-8.0%2B-green.svg)](#requirements)

> ## ⚠️ Read this first
>
> - **This fork was modified with an AI.** All changes compared with upstream TaskDav were written by **Claude** (Anthropic, Claude Sonnet 5.5).
> - **The code is unreviewed.** 
> - **Not all features have been tested.** I use the app with a **Nextcloud** server. Other CalDAV servers (Radicale, Baïkal, …) should work because the sync uses standard CalDAV, but I have not tried them.
> - **Use it at your own risk.** Bugs, sync problems and data loss are possible. Keep a backup of your Nextcloud data, and do not rely on this app for anything important without checking it yourself.

## What is it for?

compo is for people who want their tasks, appointments and notes in one app, stored on a server they control instead of a proprietary cloud:

- Plan your day with a calendar, a task list and quick notes in one place.
- Sync with Nextcloud (or another CalDAV server) so the same data shows up in Nextcloud Tasks, Calendar and Notes, and in other CalDAV apps such as DAVx⁵.
- Or skip the server entirely and keep everything on the phone (local mode).
- No Google account, no Google Play Services, no ads, no analytics.

<p align="center">
  <img src="screenshots/01-home.jpg" width="160" alt="Home — today, overdue, and upcoming" />
  <img src="screenshots/02-calendar-view1.jpg" width="160" alt="Calendar — month grid and today’s events" />
  <img src="screenshots/03a-calendar-view2-monthly.jpg" width="160" alt="Calendar — month grid, inspired by google calendar" />
  <img src="screenshots/03b-calendar-view2-daily.jpg" width="160" alt="Calendar — day, inspired by google calendar" />
  <img src="screenshots/04a-tasks.jpg" width="160" alt="Tasks — categories, subtasks, due dates" />
  <img src="screenshots/05a-notes.jpg" width="160" alt="Notes — recent journals" />
  <img src="screenshots/06-settings.jpg" width="160" alt="Settings — server, language, brand color, ..." />
</p>

## Features

"Upstream" means the feature already existed in TaskDav, "Fork" means it was added or reworked in this fork.

| Area | Feature | Origin |
|---|---|---|
| **Storage and sync** | Local-only mode without any account | Upstream |
| | CalDAV sync (tasks `VTODO`, events `VEVENT`, notes `VJOURNAL`), offline-first | Upstream |
| | First-start setup wizard: local or cloud, server login, choice of calendars, default calendar and task list | Fork |
| | Default calendar / task list for new entries; editors only offer suitable lists | Fork |
| | Plain-language error messages | Fork |
| **Tasks** | Categories, subtasks, tags, due dates, priorities | Upstream |
| | Subtask progress bar, quick-add subtasks, "depends on" dependencies | Fork |
| | Swipe gestures on task rows | Fork |
| | Task templates | Fork |
| **Calendar** | Day, week, month, year and list views | Upstream |
| | Google-style month view; readable and scrollable in landscape | Fork |
| | Full recurrence rules (daily, weekly, monthly, yearly, n-th weekday, n-th workday, skip holidays) | Fork |
| | Change or delete a single occurrence, this and following, or the whole series | Fork |
| | Drag an event to move it; drag the dots at its top and bottom edge to change its length | Fork |
| | Duplicate event, event filter, event templates | Fork |
| | Tap a location to open it in your maps app | Fork |
| | Public holidays for the next 5 years, by country and region (optional download from date.nager.at) | Fork |
| | Birthdays from your address book (CardDAV) with an on/off switch | Fork |
| | Calendar subscriptions by URL (webcal / ICS, read-only) | Fork |
| | Mirror to / import from the phone calendar | Upstream |
| **Notes** | Notes with tags, synced as `VJOURNAL` | Upstream |
| | Word-like list continuation in the editor (bullets, numbers, checklists) | Fork |
| | Note templates | Fork |
| **Everywhere** | Global search across tasks, events and notes | Fork |
| | Reminders and snooze | Fork |
| | Home dashboard (overdue, today, agenda, recent notes) | Upstream |
| | Home-screen widgets (tasks, notes, today, week/month agenda, quick add) | Upstream / Fork |
| | Share tasks, events and notes as text or `.ics`, export collections | Upstream |
| | Backup and restore of settings, templates, subscriptions (no passwords) | Fork |
| | Reorganised settings | Fork |
| **Look and languages** | Theme from one brand colour (default: plum), light and dark | Upstream / Fork |
| | English, German, Spanish, Italian, French (all translated by AI) | Fork |

Templates are stored on the device only (they are not synced to Nextcloud), but they are part of the settings backup.

## Install

### Download a release

This app is only availabe on github (not on e.g. F-Droid). If you want to use this app download `compo-<version>.apk` from the [Releases](../../releases) page and install it. You may have to allow installing apps from this source.

Releases and CI builds are signed with a fixed key, so a newer build installs over an older one without uninstalling. 

## Quick start

1. Open the app. The setup wizard asks: **local** or **cloud**.
2. For Nextcloud choose cloud and enter the server address (for example `https://cloud.example.com/remote.php/dav`), your user name and an **app password** (Nextcloud → Settings → Security → Devices & sessions).
3. Pick the calendars and task lists to sync, and set your default calendar and task list.

## Requirements

- Android 8.0 (API 26) or newer
- Optional: a CalDAV server such as Nextcloud

## Privacy

Credentials are stored encrypted on the phone. Data is sent only to the server you configure. The optional holiday download sends only a country code and a year to date.nager.at, and calendar subscriptions fetch exactly the addresses you add. There is no analytics, advertising or crash reporting. Details are in the app under Settings → Privacy.

## Credits and license

- Original app: [TaskDav](https://github.com/TechPonzo/TaskDav) by Juan Curti (TechPonzo), thank you for the foundation.
- Changes in this fork: written by Claude (Anthropic).
- Libraries: dav4jvm, ical4j, AndroidX (Compose, Room, WorkManager, DataStore, Glance), OkHttp, Kotlin Coroutines, Reorderable. Holiday data: date.nager.at.

Licensed under the **GNU General Public License v3.0** (GPLv3), the same license as upstream. See [LICENSE](LICENSE).
