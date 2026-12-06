# VoiceDay

VoiceDay is a personal Android assistant for capturing reminders and meetings while you’re doing something else.

![A thought becomes a saved VoiceDay reminder and comes back as a notification when it is due.](docs/media/voiceday-thought-to-reminder.gif)

[Install on Android](#install-on-android) · [Try your first reminder](#try-your-first-reminder) · [Build from source](#build-from-source)

## How VoiceDay can help with ADHD

Staying organized and keeping up with daily tasks can be harder with ADHD. VoiceDay gives you a way to capture a task in the moment and a cue when it’s time to act. [CDC on ADHD in adults](https://www.cdc.gov/adhd/about/adhd-in-adults.html)

- **You remember something mid-task.** Tap the edge mic over a supported app. Save “Remind me in 10 minutes to send the slides,” then return to your screen.
- **You’re keeping a habit going.** Set a repeat and let Daybreak cue you. Tap **Done** on one occurrence and the next one stays scheduled.
- **You miss an alert.** Find the pending reminder under **Missed** in Today. Meetings and reminders share the same timeline, so you can see what’s coming up.

## Install on Android

VoiceDay runs on **Android 12 and newer**. Use the debug APK you received or [build it from this repository](#build-from-source). New voice and text requests need internet access to OpenAI.

1. On your computer, put your OpenAI key in the project's local `.env` as `OPENAI_API_KEY`.
2. Enable USB debugging on your phone, connect it by USB, and accept its debugging prompt. Install Android SDK Platform-Tools so `adb` is available on the computer.
3. From the project folder, run `python3 tools/install-voiceday.py`. If the APK is in a different folder, pass its path with `--apk`.
4. Open VoiceDay on your phone. The setup command installs the APK and puts the key in private app storage on that device. Keep this setup for personal development. [OpenAI API key safety](https://help.openai.com/en/articles/5112595-best-practices-for-api-key-safety)

### Set up VoiceDay

The app takes you through one permission per page. Tap **Not now** to skip a permission and turn it on later in VoiceDay **Settings**.

| Setup page | What it enables |
| --- | --- |
| **Floating mic** | Tap **Enable floating mic**, then allow VoiceDay to display over other apps in Android. Drag the bubble to either edge. It returns after unlock, including after a restart. To turn it off, open VoiceDay **Settings → Floating mic → Hide floating mic**. |
| **Microphone** | Speak in the capture panel. Tap **Try microphone** to test it. English dictation runs on the phone, and **Type** is available anytime. |
| **Notifications** | Receive alerts with **Done** and **Snooze 10m**. To see alerts on the lock screen, allow them in your phone’s notification settings. |
| **Precise reminders** | Tap **Open alarm settings** and enable **Alarms & reminders** for more precise delivery. [Android alarm permissions](https://developer.android.com/about/versions/14/changes/schedule-exact-alarms) |
| **Google Calendar** | Grant access and choose a writable calendar already synced to the phone. |

## Try your first reminder

![The VoiceDay bubble opens a capture panel over Android Clock. Saving the request schedules a reminder with a Done button.](docs/media/voiceday-android-walkthrough.gif)

1. Open another app, such as **Clock**, and tap the floating VoiceDay bubble. You can also use **Speak** or **Type** on the **Today** screen.
2. Say or type **“Remind me in one minute to send the slides.”** Use **Type** to edit the transcript if needed. If VoiceDay shows a follow-up with choices, tap the one you mean.
3. Tap **Save request** and check the saved time. Tap **Back to what I was doing**.
4. Lock your phone. When the reminder arrives, expand the notification if needed and tap **Done**. You can also tap **Snooze 10m** or find an unfinished reminder in **Today**.

### More things to try

| Say or type | What happens |
| --- | --- |
| “Remind me every 30 minutes to drink water today.” | VoiceDay reminds you on the phone every 30 minutes until midnight. Pause the repeat in **Today**. |
| “Schedule design review tomorrow at 10 AM and remind me to call in ten minutes.” | VoiceDay saves a Google Calendar event and a personal reminder from one request. |
| “Remind me to go to the gym every morning at 7 starting tomorrow.” | Your selected calendar gets a daily event with an alert at 7 AM. |
| “Push design review back an hour and move dentist earlier by thirty minutes.” | VoiceDay shows the proposed changes to matching upcoming one-time events. Tap **Apply Calendar changes** to confirm. |
| “Remove the meeting on 8 December.” | VoiceDay looks for an existing event on that date. Pick the right event if several match, then confirm the cancellation. |
| “Start a five-minute timer.” | Android Clock handles the countdown. |

### Use Google Calendar and Daybreak

If your calendar list is empty, add your Google account in Android and turn on Calendar sync. Return to VoiceDay **Settings → Google Calendar** and tap **Refresh calendars**. Whisper transcribes on the phone. On **Save request**, VoiceDay sends the transcript to OpenAI, then checks and previews any Calendar change locally. Saved reminders still ring offline. Calendar changes sync through Android when the phone is connected.

VoiceDay uses **Daybreak** for its own reminder alerts. To use it for meetings too, tap **VoiceDay → Settings → Google Calendar → Use Daybreak in Calendar**. Then select **Daybreak** in Google Calendar under **Settings → General → Calendar notifications → Sound**. [Google Calendar notification settings](https://support.google.com/calendar/answer/37242?co=GENIE.Platform%3DAndroid)

### Use illustrated pop-ups

With the floating mic enabled, turn **Show pop-up alerts** on or off in **Settings → Floating mic**. It starts on when the mic is enabled. A pop-up shows an illustration, the saved title, and a time cue. Tap **Snooze** or **Done** on reminders, or **Open** on Calendar events. Dismissing the pop-up leaves a reminder pending.

The 19 illustrations include Medicine, Dr. Visit, Shopping, Meals, Water, Walking, Workout, Gym, Work, Meeting, Date, and Study. Existing reminders use the default bell. The artwork works offline, and notifications are still available on the lock screen. Pop-ups for your selected Calendar follow its timed event alerts. Google Calendar continues to handle its notification sound.

## Build from source

VoiceDay uses Kotlin and Jetpack Compose. In Android Studio, install **JDK 17**, **Android SDK 36**, **NDK 28.2.13676358**, and **CMake 3.22.1**. Build from the project folder.

```sh
./gradlew :app:assembleDebug
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk` and includes the English Whisper model. Follow [Install on Android](#install-on-android) to set up the build on your phone.

<details>
<summary>Project modules</summary>

| Module | Responsibility |
| --- | --- |
| `app` | App entry points and connections between features. |
| `design` | Logo, colors, and shared visual style. |
| `setup` | Individual permission pages and calendar selection. |
| `capture` | Floating mic, capture sheets, OpenAI request understanding, and validation of proposed actions. |
| `speech` | Audio recording and on-device Whisper transcription. |
| `calendar` | Google calendar selection, event reads, and writes through Android. |
| `reminders` | Local storage, repeat rules, alarms, and notification actions. |
| `today` | Meetings and reminders in one agenda. |
| `clock` | Android Clock handoff for alarms and timers. |

```sh
./gradlew :capture:testDebugUnitTest :calendar:testDebugUnitTest :reminders:testDebugUnitTest
```

[Implementation plan](VoiceDay-plan.md) · [Product requirements](VoiceDay-requirements.md)

</details>
