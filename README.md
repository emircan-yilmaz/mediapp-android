# MediApp Android

Android app for MediApp, a medication reminder and dose tracker for people who take several medications and keep asking themselves "did I already take that one?". The backend lives in its own repository, `mediapp-api`.

Built with Kotlin, Jetpack Compose and Room.

## Where it stands

Early, but the medication flow works on the phone:

- Medications: list, add and edit forms, archiving and deletion, with five schedule kinds
- The schedule rule model, in the same JSON form as the API and the shared fixtures
- The schedule engine in Kotlin, checked against those fixtures
- Reminders: one alarm for the next dose or appointment, a full screen alarm over the lock screen, snooze, a notification fallback, and the alarm is set again after a reboot or a clock change
- Samsung battery guidance, since sleeping apps can delay an alarm
- Dose answers: Taken and Skip are stored as events, and the Today tab lists today's planned doses with their state
- Schedule versions: changing the time or dose ends the current schedule before the chosen day and starts a new one on it. The change starts today unless a dose was already answered today, then the earliest day is tomorrow. A saved schedule's start can move as long as no answered dose changes plan; in a version, the plan before it ends a day earlier. Past doses keep the plan they were taken under
- The calendar: a month view with a mark for each day, the chosen day's planned and off-plan doses, and as-needed medications with their next allowed time
- Appointments: single or as a series, on the calendar and in a list of their own, with the nearest one on the Today tab. Each can have an alarm, a notification or both, set to come a chosen time before it
- A local database for medications, schedules, dose events and appointments
- The theme: warm beige with a dusty rose accent, in light and dark, with a setting to follow the phone or pick one
- An optional account on the Profile tab, with email and password. Signed in, the phone's records sync with the backend, so they come back after a reinstall and show up on another phone

The app is meant to work fully without an account. Reminders are set on the phone so they fire without a connection; the backend is there for backup, syncing between devices and, later on, sharing with family.

## Building

You need Android Studio 2026.2 or newer. Open the folder and run the `app` configuration, or from the command line:

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Gradle needs a JDK; the one that ships with Android Studio works (`/Applications/Android Studio.app/Contents/jbr/Contents/Home` on macOS).

The app finds the API at `mediapp.apiUrl` in `local.properties`. Without it, it uses `http://10.0.2.2:5080`, the host machine as the emulator sees it; a phone needs the computer's address on the same network, for example `mediapp.apiUrl=http://192.168.1.20:5080`. Debug builds allow plain HTTP and ask for local network access, which Android 17 requires for that.

## Backups

Medication data is health data, so none of it goes to Google Drive backups. Moving to a new phone with Android's device-to-device transfer still brings everything over on Android 12 and newer; older versions can't tell the two apart, so both are off there. The rules are in `app/src/main/res/xml/`.

## The fixtures folder

`fixtures/` is a copy of the folder in the backend repository, which has the original. Each JSON file is a small case: a schedule, a date range and the dose times it should produce, or a medication taken when needed and its state at a given moment. The backend, Android and iOS engines all run every file in their tests, so they can't drift apart and ring at different times. When a file is added or changed there, copy it here as well.

## Layout

| Path | What's in it |
| --- | --- |
| `app/src/main/java/app/mediapp/` | The app, by feature (`medications`, `appointments`, `scheduling`, ...) |
| `app/src/main/java/app/mediapp/ui/theme/` | Colors, type and the theme |
| `app/src/test/` | Unit tests |
| `app/schemas/` | The Room schema for each database version |
| `fixtures/` | Shared test cases for the schedule engines |
| `licenses/` | Licenses for the bundled font and icons |

## Licenses

The Figtree font is under the SIL Open Font License 1.1 and the Phosphor icons under the MIT License. Their texts are in `licenses/`. The bundled Health Icons are in the public domain under CC0 1.0 Universal; their source and license link are in `licenses/healthicons-CC0.txt`.
