# VoiceDay

Native Android app in Kotlin and Jetpack Compose for Android 12 and newer. Capture by voice or text, see meetings from a synced Google calendar, and complete offline reminders from notifications.

## Build

Open the project in Android Studio with JDK 17 and Android SDK 36, or run the Gradle wrapper from the project folder. Install Android NDK 28.2.13676358 and CMake 3.22.1 through SDK Manager to build the bundled Whisper engine.

```sh
./gradlew :app:assembleDebug :capture:testDebugUnitTest
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.

## Where to change things

| Module | Responsibility |
| --- | --- |
| `app` | App entry points and connections between features. |
| `design` | VoiceDay logo, colors, and shared visual style. |
| `setup` | Separate permission pages, Calendar picker, and Android settings links. |
| `capture` | Floating mic, voice and text capture screens, and local request parsing. |
| `speech` | Microphone recording and the bundled English speech-to-text model. |
| `calendar` | Selection, event reads, and writes to Android’s synced Google calendars. |
| `reminders` | Room storage, repeat rules, alarm scheduling, and notification actions. |
| `today` | One agenda for meetings, upcoming reminders, and missed tasks. |
| `clock` | Android Clock handoff for alarms and countdowns. |

The app passes callbacks and data to the feature modules. Capture produces a request, and the app sends it to Calendar, Reminders, or Clock.

## Try VoiceDay

1. Review each permission on its own setup page. After granting microphone access, tap **Try microphone** to test voice capture. The English recognizer ships with the APK and works offline.
2. On the Google Calendar page, grant calendar access and choose a synced calendar. If the list is empty, add your Google account in Android or turn on its Calendar sync, then refresh the list.
3. Try **Schedule design review tomorrow at 10 AM**. VoiceDay creates a 30-minute meeting in the selected calendar. Android syncs the change back to Google. Open meeting details from Today to make further edits.
4. Open another app, tap the edge mic, and say or type **Remind me in two minutes to drink water**. Save it, lock the phone, and tap **Done** on the reminder.
5. For a repeating habit, capture **Drink water every 30 minutes**. Completion and snoozing apply to individual occurrences. **Pause repeat** and **Resume** are available in Today.

The Android 15 emulator smoke test verified edge docking, typed capture over Clock in airplane mode, reminder delivery with the screen locked, **Done** directly from the notification, and the next occurrence after pausing and resuming a 30-minute repeat.

The updated build was also tested through the individual permission pages, against an emulator calendar fixture, and with a recording fed into the virtual microphone in airplane mode. The live transcript appeared in the floating capture panel over Clock.

Dated one-time reminders can be added to the selected Google calendar. Interval repeats run on the phone. Interval calendar mirroring is tracked in the [implementation plan](VoiceDay-plan.md).

Dictation and request understanding run on the phone. You can tap **Type** to edit the transcript before saving. Common compound requests work offline, such as “Schedule design review tomorrow at 10 AM and remind me to call in ten minutes.” Any existing `.env` in the project folder stays private and is excluded from the APK.

Dictation keeps earlier phrases through pauses. **Save request** works while listening and submits the finalized transcript. The floating mic runs independently of the main screen and can recover its saved position when Android restarts the enabled service.

See the [product requirements](VoiceDay-requirements.md) for the rest of the release scope.
