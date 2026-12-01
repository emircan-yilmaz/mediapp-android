# MediApp Android

Android app for MediApp, a medication reminder and dose tracker for people who take several medications and keep asking themselves "did I already take that one?". The backend lives in its own repository, `mediapp-api`.

Built with Kotlin, Jetpack Compose and Room.

## Where it stands

Early. So far there is:

- The theme: warm beige with a dusty rose accent, in light and dark, with a setting to follow the phone or pick one
- A local database for medications and their schedules
- The schedule rule model, in the same JSON form as the API and the shared fixtures

The medication screens, the schedule engine in Kotlin and the reminders come next.

The app is meant to work fully without an account. Reminders are set on the phone so they fire without a connection; the backend is there for backup, syncing between devices and, later on, sharing with family.

## Building

You need Android Studio 2026.2 or newer. Open the folder and run the `app` configuration, or from the command line:

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Gradle needs a JDK; the one that ships with Android Studio works (`/Applications/Android Studio.app/Contents/jbr/Contents/Home` on macOS).

## Backups

Medication data is health data, so none of it goes to Google Drive backups. Moving to a new phone with Android's device-to-device transfer still brings everything over on Android 12 and newer; older versions can't tell the two apart, so both are off there. The rules are in `app/src/main/res/xml/`.

## The fixtures folder

`fixtures/` is a copy of the folder in the backend repository, which has the original. Each JSON file is a small case: a schedule, a date range and the dose times it should produce, or a medication taken when needed and its state at a given moment. The backend, Android and iOS engines all run every file in their tests, so they can't drift apart and ring at different times. When a file is added or changed there, copy it here as well.

## Layout

| Path | What's in it |
| --- | --- |
| `app/src/main/java/app/mediapp/` | The app, by feature (`medications`, `profile`, `scheduling`, ...) |
| `app/src/main/java/app/mediapp/ui/theme/` | Colors, type and the theme |
| `app/src/test/` | Unit tests |
| `app/schemas/` | The Room schema for each database version |
| `fixtures/` | Shared test cases for the schedule engines |
| `licenses/` | Licenses for the bundled font and icons |

## Licenses

The Figtree font is under the SIL Open Font License 1.1 and the Phosphor icons under the MIT License. Their texts are in `licenses/`.
