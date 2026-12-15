# LifeTrack – Productivity & Habit Tracker

A native Android app (Kotlin + Jetpack Compose + Material 3) for building habits, managing tasks,
detecting what you missed, and seeing whether you are getting more consistent over time.
All data is stored locally on the phone (Room/SQLite + DataStore). No account, no internet.

## Install the APK on your phone
1. Copy `LifeTrack-debug.apk` to your phone (USB, Google Drive, WhatsApp to yourself, etc.).
2. Open it. Android asks to allow installing from that app ("Install unknown apps"). Allow it, then tap Install.
3. Open LifeTrack and allow notifications when asked.
4. For exact reminder times on Android 12+: Settings tab → "Precise reminder timing is off" → Allow
   (this opens the system "Alarms & reminders" page). Without it, reminders still work but may be a few minutes late.
5. Some phones (Xiaomi, Oppo, Vivo, Samsung with battery optimisation) kill background apps. If reminders stop,
   set LifeTrack's battery usage to "Unrestricted" in system settings.
6. Then open **Settings → Reminders when the app is closed**, fix every item marked with a warning, tap **Test alarm**,
   lock the phone and wait 10 seconds. If nothing rings, **Recent reminder activity** on the same screen says why.

Requires Android 8.0 (API 26) or newer.

> **Upgrading to 1.5.0 from 1.1.0 – 1.4.0:** just install over it. Your data is kept (the database upgrades automatically, and
> this is tested).
>
> **Upgrading from the first build (v1.0.0):** that APK was signed with a temporary key. From v1.1.0 every build
> uses the fixed key in `keystore/`, so Android can't install v1.1.0 over v1.0.0. Uninstall the old version first.
> After that, future versions install over each other and keep your data.

## Open in Android Studio
1. Unzip `LifeTrack-project.zip` and choose **File → Open** on the `LifeTrack` folder.
2. Let Gradle sync (Android Studio Ladybug 2024.2 or newer recommended; JDK 17+).
3. Run on a device or emulator with the green ▶ button.

Command line:
```
./gradlew assembleDebug          # APK at app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # all 138 tests (JVM + Robolectric, no emulator needed)
```

## Features
- **Home dashboard**: today's date, progress ring (%), completed / pending counts, missed yesterday,
  best current streak, overdue tasks, today's habits (complete / skip) and tasks, quick "New habit" / "New task" buttons.
  Updates instantly from the database (Kotlin Flow) and rolls over automatically at midnight.
- **Habits**: unlimited habits with name, description, frequency (every day, specific weekdays,
  or custom "every N days"), reminder time, colour. Edit, delete, pause, archive, resume.
  Active / Paused / Archived tabs.
- **Habit detail**: current streak, longest streak, completion %, completed / missed / skipped days,
  last-7-days strip, month calendar (tap a past day to correct it), year heatmap and month-by-month completion.
- **Tasks**: unlimited tasks with title, description, priority (Low/Medium/High), due date, optional due time,
  reminder. Tabs: Today, Upcoming, Overdue, Completed. Edit, delete, complete, move to today, reschedule.
- **Missed detection**: after a day ends, every scheduled habit occurrence without a record becomes *Missed*
  and every unfinished task becomes *Overdue* and is recorded as missed on its due date. Missed history
  (Settings → Missed history) lets you review, mark a habit as done after all, or reschedule/complete a task.
- **Statuses**: Completed, Pending (today, not done yet), Missed, Skipped (excluded from percentages).
- **Notifications**: habit reminders, task reminders, upcoming-deadline alerts (configurable lead time),
  morning plan, missed-habit alert, evening pending reminder, end-of-day productivity report.
  Each can be switched off, and times are configurable. "Mark done" action on reminder notifications.
- **Analytics**: Weekly / Monthly / Yearly with previous/next navigation. Overall completion, habit rate,
  trend (improving / declining / stable), change vs previous period, line charts, completed-vs-missed bar charts,
  calendar heatmap (month) and year heatmap, best and worst days, per-habit consistency,
  month-by-month comparison with change from the previous month. All computed from saved records.
- **Settings**: System / Light / Dark theme, optional dynamic colour (Android 12+), all reminder toggles and times,
  permission status with shortcuts.
- **New in 1.2: reminders that ring when the app is closed.** Any habit or task can be set to **Ring like an alarm**:
  it opens full screen over the lock screen and repeats the alarm sound until you tap *Mark as done*, *Snooze* (5–30 min,
  set in Settings) or *Dismiss*, just like the Clock app. Alarms use Android's `setAlarmClock`, which fires on time in
  Doze and with the app closed or swiped away. Normal reminders now use exact alarms (`USE_EXACT_ALARM`), so they're no
  longer delayed on Android 14. They're also restored after a reboot.
  **Settings → Reminders when the app is closed** checks notifications, exact alarms, full-screen alarms and battery
  optimisation, with a **Fix** button for each, plus **Test alarm / Test reminder** buttons (they ring 10 s later, so close
  the app and wait). On Xiaomi/Infinix/Tecno/Oppo/Vivo/Samsung phones, also allow *Autostart* / *No restrictions*
  for LifeTrack in app info. The dashboard warns you if something is blocking reminders.
- **Study tracker** (Study tab): courses (code, instructor, credit hours, weekly study goal, colour); assignments,
  quizzes, exams, midterms, finals, projects, labs and presentations linked to a course, each with its own reminder
  (on the day or 1, 2, 3 or 7 days before) and an optional alarm; marks (obtained/total) with an average per course; a
  study timer that keeps running when the app is closed (with a live notification); manual time logging; study streak;
  and charts for this week and the last 8 weeks per course.
- **Progress trackers** (Home → Study & trackers): track anything with a number, either a current value (body weight,
  CGPA, lower or higher is better) or a running total (savings, pages read), with a goal, progress bar and chart.
- **Analytics** (chart icon on Home) now also shows study time and marks for the period. **Settings** is the gear icon on Home.
- **Dashboard cards are tappable**: Completed and Pending open a list of today's items (tick them off right there),
  Best streak shows every habit's current streak, Missed yesterday opens the missed history.
- **Home-screen widget** ("LifeTrack today"): date, progress %, "x of y done", and up to four items still to do.
  Tap a circle to complete it straight from the home screen; tap the widget to open the app. Updates instantly.
  Add it with a long-press on the home screen → Widgets → LifeTrack.
- **Backup & sync** (Settings → Backup & sync), three layers:
  1. *Google Drive sync*: tap **Connect Google account**. Data is saved in a private, hidden LifeTrack folder in your own
     Drive, automatically every day and shortly after you leave the app. After reinstalling, tap Connect again and
     everything (habits, full history, streaks, tasks, settings) comes back automatically. Needs the one-time Google Cloud setup below.
  2. *Backup file*: **Save backup** writes one `.json` file wherever you choose (pick Google Drive in the picker);
     **Restore file** brings it back. Works with no setup.
  3. *Android Auto Backup*: Android also backs the app up to your Google account automatically (if Backup is on in your phone's settings).
- Phones use a bottom navigation bar; tablets/landscape (≥600dp wide) use a navigation rail.

## New in 1.5: home-screen widgets
Five new widgets (plus the original "LifeTrack today" list). All show real data from the app's database and update
by themselves when anything changes in the app, after each widget tap, every 30 minutes and just after midnight.

| Widget | Shows | Buttons |
|---|---|---|
| **LifeTrack dashboard** | 2×2: progress ring + "x of y done". 4×2: ring + habits, tasks (late ones in red), study time vs goal, best streak. 4×4: adds a study-goal bar and an "Up next" list | Tick items in Up next, + Task, Study, Open |
| **LifeTrack habits** | Today's habits with colour checkboxes, streaks, "5 / 8 glasses" for countable habits, % ring | Tap a circle to complete (tap again later to undo; countable habits add 1 per tap), tap a name for its details, Add, Open |
| **LifeTrack study** | Study-goal ring, time left, streak, live timer with subject, today's study tasks | Start / Pause / Resume / Stop the real study timer, Open |
| **LifeTrack tasks** | Today's and overdue tasks with priority colour, due time, overdue count | Tap a circle to complete (or undo), tap a task to edit it, Add, Open |
| **LifeTrack stats** | Today's and this week's productivity, up/down vs last week, 7-day bar chart, best streak, study this week, 7-day habit rate, overdue tasks | Refresh; tap to open Analytics |

**Add one:** long-press an empty spot on the home screen → **Widgets** → scroll to **LifeTrack** → drag a widget out.
Resize it by long-pressing it and dragging the handles (the dashboard changes layout at 2×2, 4×2 and 4×4).

**Widget settings:** a settings screen opens when you add a widget (on Android 12+ you can skip it). Change it later
with long-press → the pencil / **Reconfigure** (on some launchers: remove and add the widget again). Per widget:
theme (System / Light / Dark), accent colour (6), background (Solid / See-through), layout (Detailed / Compact),
streaks on/off, which habits (habits widget), which subject the Start button studies (study widget). Each widget
keeps its own settings, so you can have two habit widgets with different habits.

Double taps are safe: a second tap within a second is ignored, so a habit or task can't be completed and undone by
accident. Widgets don't poll in the background; they redraw when data changes and after phone restarts.
Live seconds are shown only by the study timer (a system chronometer); everything else refreshes on changes.

## New in 1.4
**Gym/workout tracker removed.** The Gym tab, workout plans, rest timer and gym reminders are gone. Any gym data you
already logged is *kept* in the database and in backups (nothing is deleted), it just isn't shown any more.

**Reminders and alarms that work while the phone is asleep**
- Alarm-style reminders now ring through a foreground service on Android's **alarm** sound stream with a wake lock,
  instead of relying on the notification sound (which many phones silence when the screen is off). They ring for up to
  10 minutes or until you tap Done / Snooze / Dismiss. If the service can't start, an insistent notification is used instead.
- **Settings → Reminders when the app is closed** now detects: notifications blocked (the Fix button opens the phone's
  notification settings when Android stops showing the permission prompt), individual notification categories turned
  off, exact alarms, full-screen alarms, battery optimisation, and has an **Autostart** shortcut for Xiaomi, Oppo/Realme/OnePlus,
  Vivo, Huawei/Honor, Infinix/Tecno, Samsung and Asus. The Home warning about blocked notifications can't be dismissed.
- **Next reminders** lists what LifeTrack has scheduled, and **Recent reminder activity** shows each reminder that
  fired, when, how late, and what happened ("Rang as an alarm", "Blocked: notifications are turned off", ...). If a
  reminder doesn't appear on your phone, this tells you why.
- Picking a due time on a task switches its reminder on at that time.

**Habits**
- **Countable habits**: turn on "Count towards a daily target" (e.g. 8 glasses of water, 20 pages). Home and Habits
  show "5 / 8 glasses" with a bar and a **+1** button. Reaching the target completes the habit; going back below it
  undoes that (a past day becomes missed). Ticking the circle fills the target.
- **Reorder habits** with the up/down arrows in the Habits tab.

**Study**
- **Timetable** (Study → Timetable): weekly classes per subject with day, start/end time, room and type (lecture,
  lab, tutorial). Overlapping classes are rejected.
- **Class reminders**: a notification before each class (default 10 min; Settings → Study).
- **Attendance**: when a class ends you get "Were you in class?" with Present / Absent / Cancelled buttons. You can also
  mark Present / Late / Absent / Cancelled on the Study dashboard ("Today's classes") or the timetable. Each subject page
  shows attendance %, and advice against your minimum (default 75%): "you can miss 2 more" or "attend the next 3".
  Late counts as attended; cancelled and unmarked classes don't count.
- **Grades & CGPA**: give each subject a letter grade (A = 4.0 … F = 0, 4.0 scale); GPA per semester and overall CGPA,
  weighted by credit hours. Ungraded subjects don't count.

**Google account sync** is unchanged and now also backs up counts, habit order, timetable, attendance, grades and the new
settings (backup format v4). Reinstall → Connect Google account → everything comes back.

## 1.3 study features (still included)
**Study tab**
- *Dashboard*: daily goal ring and weekly goal bar, today / week / streak, pending study tasks, subjects, links to
  Study tasks, Assignments, Exams and Programming, upcoming deadlines.
- *Subjects*: name, code, instructor, credit hours, description, semester, target completion date, colour, archive.
- *Syllabus*: units → chapters → topics → subtopics, each with a status (Not started, In progress, Completed, Needs
  revision) and notes. Syllabus % per subject.
- *Study timer*: start / pause / resume / stop, choose subject, topic and task, optional **Pomodoro** (lengths in
  Settings, long break every Nth block), manual breaks, notes when stopping. It keeps running when the app is closed,
  with a live notification and an alarm-backed notification when each Pomodoro phase ends.
- *Study tasks*: Today / Upcoming / Overdue / Completed, linked to subject and topic, estimated vs actual time.
- *Assignments & projects*: status Not started / In progress / Completed / Submitted, assigned and due dates.
- *Exams* (quiz, midterm, final, practical, presentation): countdown, pick the syllabus topics it covers, tick each
  as revised, revision % and subject syllabus %.
- *Programming practice*: problems with language, topic (default lists plus your own), difficulty, time, attempts,
  status, link and notes; totals per week/month, by difficulty, topic and language, active days and streak.
- *Study analytics*: week / month / year with study time, sessions, consistency, daily time (bar), time by subject
  (donut), year heatmap, previous-period comparison and hours per month.
- *Reminders*: evening study-goal reminder (with pending study tasks, topics needing revision, exams in the next 3 days).

**Home**: an **Overview** card with Today / Week / Month for habits, tasks, study, plus chips to jump to
each dashboard. **Settings** adds study goals, Pomodoro lengths, study reminder time, week start day (Monday, Sunday or Saturday) and length unit (cm/in).
Backups (file and Drive) now include everything new.

### Counting rules (1.3)
- **Study time** = focus time of the timer plus manually logged time. Paused time and breaks are never study time
  (breaks are saved separately). Less than one minute isn't saved. A day can't exceed 24 h.
- **Syllabus %** counts only leaf items (items with no children). A subject is 100% only when every leaf is
  Completed; until then it shows at most 99%. "Needs revision" is not completed. Finishing one topic never completes
  its chapter or subject, and solving a problem never marks a topic as understood.
- **No double counting**: study items (assignments, exams, study tasks) are counted in Study only, not as general
  tasks; the Overview's "Tasks" counts general tasks. Productive hours = study focus time.
- **Attendance %** = (present + late) ÷ (present + late + absent). Cancelled and unmarked classes are excluded.
- **GPA** = Σ(grade points × credit hours) ÷ Σ credit hours of graded subjects.
- **Countable habits** are completed only when the day's count reaches the target.

## One-time Google Cloud setup (for "Connect Google account")
Google only lets an app use Drive after its owner registers it. This takes about 10 minutes and is free. Use the
same Google account you'll sign in with on the phone.

1. Go to https://console.cloud.google.com/ → project drop-down at the top → **New project** → name it `LifeTrack` → Create, then select it.
2. **APIs & Services → Library** → search **Google Drive API** → **Enable**.
3. **APIs & Services → OAuth consent screen** (called "Google Auth Platform" in newer consoles) → Get started:
   app name `LifeTrack`, your email as support and developer contact, audience **External** → Create.
   Under **Audience / Test users** add your own Gmail address. (Leaving it in "Testing" is fine for personal use.)
4. **Data access / Scopes** → Add scope → `https://www.googleapis.com/auth/drive.appdata` → Save.
5. **Credentials (Clients) → Create credentials → OAuth client ID** → Application type **Android**:
   - Package name: `com.lifetrack.app`
   - SHA-1 certificate fingerprint: `CF:18:ED:52:30:11:DB:63:EB:CE:0B:C3:15:63:9E:0C:A9:C7:2A:24`
   → Create. Nothing needs to be copied back into the app.
6. On the phone: LifeTrack → Settings → Backup & sync → **Connect Google account**, choose your account, allow access.
   (Google may show "Google hasn't verified this app" because it's in testing: tap Continue.)

If you see "Google sign-in isn't set up for this app yet", re-check the package name and SHA-1 in step 5 (it can
take a few minutes to take effect). The SHA-1 belongs to `keystore/lifetrack.jks`; if you ever change the key,
register the new SHA-1 (`keytool -list -v -keystore keystore/lifetrack.jks -storepass lifetrack123`).

**Keep `keystore/lifetrack.jks` safe** (it's in the ZIP). Every future version must be signed with it to install over
the existing app. The password is in `app/build.gradle.kts`; that's fine for a personal app, but don't publish the
keystore if you ever put the app on the Play Store.

## Architecture
```
app/src/main/java/com/lifetrack/app/
├── LifeTrackApp.kt / AppContainer.kt   App start-up and manual dependency injection
├── MainActivity.kt                     Compose host, notification permission, deep links from notifications
├── widget/            Home-screen widgets: WidgetData (reads the DB), Widgets.kt (providers, renderer, button receiver, updater), WidgetStyle (themes, per-widget settings, rings/charts), WidgetConfigActivity
├── ui/screens/study, trackers   Study (incl. timetable, grades) and progress-tracker screens
├── data/
│   ├── sync/          Google Drive sync (Google Identity Services + Drive REST) and daily sync worker
│   ├── db/            Room: entities, DAOs, type converters, AppDatabase
│   ├── prefs/         DataStore settings
│   └── repository/    HabitRepository, TaskRepository, MaintenanceRepository (missed detection, daily snapshots), BackupRepository (JSON export/import), StudyRepository, TimetableRepository, TrackerRepository
├── domain/            Pure Kotlin business logic: Schedule, HabitStats (streaks), Productivity, Analytics, StudyTimer (Pomodoro), StudyAnalytics, StudyPlanner (attendance, GPA), Overview, TimeSource
├── notifications/     NotificationHelper, AlarmScheduler, ReminderScheduler, AlarmRingService, ReminderLog, receivers, MaintenanceWorker
├── ui/                Theme, reusable components, custom Compose charts, navigation, one package per screen (+ ViewModel)
└── util/              Formatting helpers
```
UI → ViewModel (StateFlow) → Repository → Room DAO. Business rules live in `domain/` so they are unit-tested
without Android.

### Database (Room, version 4)
| Table | Purpose |
|---|---|
| `habits` | Habit definition, schedule, reminder, state (ACTIVE/PAUSED/ARCHIVED), `evaluatedThrough` |
| `habit_logs` | One row per habit per date: COMPLETED / SKIPPED / MISSED. **Primary key (habitId, date)** prevents duplicates. FK → habits with CASCADE |
| `tasks` | Task details, due date/time, reminder, completion date |
| `task_misses` | Missed-task history: (taskId, date) PK, kept when a task is rescheduled. FK → tasks with CASCADE |
| `daily_stats` | End-of-day snapshot per date (refreshed for the last 7 days by maintenance) |
| `courses`, `study_sessions` | Subjects and timed/logged study (focus minutes, break minutes, pomodoros, topic, task) |
| `topics`, `exam_topics` | Syllabus tree (parent/child, CASCADE with subject) and the topics each exam covers (revised flag) |
| `gym_days`, `gym_exercises`, `workouts`, `workout_sets` | Plans, plan exercises, workout/skip/rest records and logged sets |
| `exercise_library`, `body_measurements`, `programming_problems` | Exercise library (unique names), measurements (one per date), coding practice |
| `trackers`, `tracker_entries` | Custom progress trackers |
| `habit_counts` | Daily progress of countable habits, (habitId, date) PK |
| `class_slots`, `attendance` | Weekly timetable and attendance per class (unique per subject + date + start time) |

Gym tables are kept (unused by the UI since 1.4) so old data survives.

Upgrades use Room migrations (1→2, 2→3, 3→4, tested from 1, 2 and 3) that keep every row; schemas are exported in `app/schemas`.

Dates are stored as epoch days in the phone's local calendar.

### Key rules and how they are enforced
- Misses are only created for **past** days (`date < today`), only for **ACTIVE** habits, only on **scheduled** days,
  never before the habit's start date. Detection is idempotent (`INSERT … OR IGNORE`) and never overwrites a status you set.
- Pausing/archiving first closes out past days, then stops evaluation; resuming starts again from today, so paused days are never missed.
- Changing a habit's schedule records past misses under the old schedule first, then applies the new one from today.
- Streaks count consecutive completed occurrences; unscheduled days, skipped days and today's pending item don't break them, a miss does.
- Deleting a habit removes only its own logs (cascade). Archive keeps statistics.
- Week = Monday–Sunday by default (Settings → Week starts on), month = calendar month, year = Jan 1 – Dec 31.
- Time/timezone: "today" always comes from the current device timezone. Maintenance runs on app start,
  when the app returns to the foreground, at midnight while open, every ~4 hours via WorkManager, at the morning alarm,
  after reboot and after time/timezone changes. If the clock moves backwards, misses dated today or later are removed.
- Notifications: each alarm has a fixed identity per item (action + request code) so rescheduling replaces it, and
  each notification has a fixed id per item, so nothing is duplicated. Receivers re-check the database before
  showing anything, so a reminder for something already done is not shown. Alarms are re-armed after boot.

## Testing (138 automated tests, all passing)
Run with `./gradlew testDebugUnitTest`. Report: `app/build/reports/tests/testDebugUnitTest/index.html` (in LifeTrack-test-report.zip).
Lint: 0 errors.

| Suite | Tests | Covers |
|---|---|---|
| ScheduleTest, HabitStatsTest, ProductivityAndAnalyticsTest | 20 | schedules, streaks, completion %, week/month/year boundaries, trends |
| ReminderTimingTest | 5 | next reminder times for each schedule |
| RepositoryTest, PersistenceTest | 19 | habits/tasks CRUD, validation, missed detection rules, data survives restart |
| NotificationTest | 8 | channels, scheduling/replacing/cancelling alarms, no duplicates, actions, no notification without permission |
| AlarmTest | 8 | alarm clock scheduling; firing starts the ring service (alarm stream, wake lock held then released, silent channel); fallback insistent notification; snooze/done; reminder log |
| ClassReminderTest (1.4) | 3 | class reminder + attendance alarms scheduled/cancelled; class notification; attendance prompt Present button records attendance; blocked notifications are logged |
| V4Test (1.4) | 11 | countable habits (target, undo, past days, tick fills target, fast repeated taps), validation, reordering, timetable validation/overlaps/cascade, attendance stats and advice numbers, GPA per semester, class reminder times |
| MigrationTest | 5 | real v1, v2 and v3 databases upgrade to v4 keeping all data |
| BackupTest | 7 | export → wipe → import restores everything, incl. 1.4 data and old gym data; bad files rejected |
| StudyTrackerTest, StudyV3Test, StudyAnalyticsTest | 19 | subjects, syllabus, timer, exams, programming, study analytics |
| UiFlowTest, WidgetAndHomeCardsTest, StudyGymUiTest, TrackerPagesUiTest | 12 | main UI flows, dashboard cards, widget, study pages |
| StudyPlannerUiTest (1.4) | 3 | +1 button reaches target; Today's classes attendance, timetable, grades (CGPA 4.00), subject attendance card; Settings study options and reminder diagnostics |
| WidgetsTest (1.5) | 9 | every widget is in the picker; dashboard numbers and 2×2/4×2/4×4 layouts; complete a habit from the widget (and a double tap doesn't undo it, undo later works, countable +1); complete/undo a task, overdue shown; Start/Pause/Stop the real study timer from the widget; stats trend from history; per-widget settings and removal; empty data; widgets refresh after a change in the app |
| WidgetConfigTest (1.5) | 1 | settings screen saves theme, see-through, compact and accent for that widget only |
| Widget gallery | 2 | renders all widgets and sizes in light/dark plus style variants (`screenshots/30_*`) |
| Screenshot tests | 6 | 20 screens × light, dark, small phone, tablet + widget (`screenshots/`; 26–29 are the 1.4 pages) |

Google Drive sync can't be tested here end-to-end because it needs your Google account and your Google Cloud
client; the backup format it uploads is the same one BackupTest verifies. Test it once after the setup above:
Connect → Sync now → uninstall → install → Connect → your data returns.

Limitations of the test environment:
- Widgets were tested with Robolectric's widget host (real RemoteViews, real taps sending the real PendingIntents), not on a
  real launcher. Launchers differ in cell sizes, corner shapes and how often they redraw, so check them once on your phone.
- Real alarm delivery on a locked phone in Doze and OEM battery killers can't be simulated. Use **Test alarm** on your phone.
- Text fields inside pop-up dialogs (add subject, add topic, add class, log problem) can't
  be driven under Robolectric, so those steps are exercised through the same repository calls the dialogs make.
- The Pomodoro phase-end notification, class reminders and study reminders use the same alarm code that is tested, but their
  real delivery on a locked phone still needs a check on your device. there was no Android emulator available (no hardware virtualisation), so
tests ran on the JVM using Robolectric, which runs real Android framework code (Room/SQLite, AlarmManager,
NotificationManager, Compose UI). Real-device behaviour that can't be simulated there – actual alarm delivery
timing under Doze and manufacturer battery savers – should be checked once on your phone: add a habit with a
reminder 2 minutes ahead and lock the screen.

## Tech stack
Kotlin 2.0.21 · AGP 8.7.3 · Gradle 8.14.3 · compileSdk/targetSdk 35 · minSdk 26 · Compose BOM 2024.12.01 (Material 3) ·
Navigation Compose 2.8.5 · Room 2.6.1 (KSP) · Google Play services auth 21.3.0 · WorkManager 2.10.0 · DataStore 1.1.1 · Coroutines/Flow 1.9.0 ·
custom Compose Canvas charts (no third-party chart library) · JUnit 4 · Robolectric 4.14.1 · Compose UI test.
