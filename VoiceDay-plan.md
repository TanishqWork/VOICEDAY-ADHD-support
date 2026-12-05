# VoiceDay implementation plan

VoiceDay captures a meeting, reminder, or timer while you’re using another app. The capture panel asks for the minimum information it needs, shows where each request went, and returns you to your work.

The first release is ready when you can **capture a meeting and a reminder from another app, receive the reminder with your phone locked, and mark it Done from the notification**. The proposed starting point is an English-language pilot on Android 12 and newer, with your phone as the primary test device.

The APK includes the speech model and request parser. Capture and reminder scheduling run on the phone.

## 1. User flow

```mermaid
flowchart TD
    Start["Open VoiceDay for the first time"] --> Setup["One page for each permission<br/>Enable access or skip the step"]
    Setup --> Today["Open Today"]
    Today --> Capture["Tap the floating mic in another app or Capture in VoiceDay"]
    Capture --> Input["Speak or type in the capture panel"]
    Input --> Check{"Any required detail missing?"}
    Check -->|Yes| Choices["Tap an option, speak, or type an answer"]
    Choices -->|Within question limit| Check
    Choices -->|Still incomplete at the limit| Draft["Offer a draft for the incomplete request"]
    Check -->|Ready| Apply["Apply ready requests to Calendar, VoiceDay, or Clock"]
    Draft --> Apply
    Apply --> Result["Show what happened and return to your work"]
    Result --> Review["Review meetings and reminders in Today"]
    Result --> Alert["At reminder time, show a lock-screen notification"]
    Alert --> Action["Tap Done or Snooze, or dismiss"]
    Action --> Review
```

There are three places to interact with VoiceDay during everyday use.

| Surface | What you can do |
| --- | --- |
| **Today** | See meetings and reminders on one timeline. Items with the same start time share a row, overlapping meetings stay visible, and overdue tasks appear under **Missed**. Linked calendar and reminder entries appear as one item per occurrence. |
| **Capture panel** | Speak or type, see the transcript, tap a short follow-up choice, and see a result for each request. The panel opens over your current app and closes when you’re ready to return. |
| **Reminder notification** | Read what's due and tap **Done** or **Snooze**. A swipe leaves it pending and easy to find in **Missed**. Open the reminder in VoiceDay or speak a command to pause its repeat. |

**Settings** contains the floating mic switch, calendar selection, and permission status. The in-app capture button gives you access on screens that block overlays.

### Visual direction

- Base the VoiceDay mark on the reference’s cream folded note, burgundy waveform, and coral background. Use warm off-white surfaces, dark ink, coral accents, and light lavender for calendar details.
- Use the capture reference for the compact bottom panel. Make the transcript and tappable follow-up choices the focus, with a separate result for each saved action.
- Give the mic the subdued idle behavior of Apple’s floating accessibility control and the VoiceDay waveform mark. The idle mic is translucent and legible. On a tap or the start of a drag, it brightens gradually to full color over **3.5 seconds**. Capture and dragging respond immediately. Return the mic to its dim state after a short idle period once capture is closed.
- Snap the mic to the nearest screen edge on release, remember its position, and offer **Hide mic** on press-and-hold.

### Dedicated permission pages

On first launch, step through the floating mic, microphone, notifications, precise reminders, and Google Calendar. Each has its own page, explanation, and permission action. **Not now** skips the current page. **Continue** advances after access is enabled. Settings opens the same individual pages so you can revisit any permission or change calendars.

| Access | What the setup row does |
| --- | --- |
| **Floating mic** | Open Android’s **Display over other apps** settings. On return, check access and show the mic when enabled. |
| **Microphone** | Open the microphone permission prompt for voice capture. The panel listens while it is in the foreground. |
| **Notifications** | Request notification permission where Android requires it so reminders can appear on the lock screen. |
| **Precise reminders** | Open **Alarms & reminders** access where available. Show the timing status if access is skipped. |
| **Google Calendar** | Request Android calendar access and list the writable Google calendars synced to the phone. Offer Android’s account and sync settings when none are available. |

[Overlay settings](https://developer.android.com/about/versions/11/privacy/permissions#manage-overlay-permission) · [Overlay restrictions](https://developer.android.com/about/versions/15/behavior-changes-15#background-foreground-service-launch-restrictions) · [Notification permission](https://developer.android.com/develop/ui/compose/notifications/notification-permission) · [Alarm scheduling](https://developer.android.com/develop/background-work/services/alarms)

### How VoiceDay chooses where a request goes

| What you say | Result |
| --- | --- |
| “Schedule a dentist appointment Friday at 4 PM.” | **Google Calendar event.** Google Calendar handles its meeting alert. |
| “Push my design review back an hour.” | **Google Calendar edit.** Match the existing event and move its start and end together. |
| “Remind me about the dentist at 4 PM.” | **VoiceDay reminder linked to Google Calendar.** The time appears on your calendar, and VoiceDay provides the actionable alert. |
| “Remind me to drink water every 30 minutes.” | **Repeating VoiceDay reminder linked to Google Calendar.** Each occurrence has its own completion state. |
| “Remind me to check the laundry in five minutes.” | **VoiceDay reminder** with a five-minute delay, visible in Today. |
| “Give me ten minutes” or “Set an alarm for 7 AM.” | **Android Clock** countdown or alarm. |

Follow an explicitly requested destination when it supports the action. Interpret calls to set an alarm, start a timer, or edit an existing event by their intent. This makes “set an alarm for 7 AM” a Clock action and “move my meeting back an hour” a Calendar action. [Android Clock actions](https://developer.android.com/guide/components/intents-common#Clock)

### Follow-ups and results

- Split compound requests into individually tracked actions. Ask one short question at a time only when it affects the action. “Remind me at one” gets **1 AM** and **1 PM** buttons. Two matching meetings get buttons with their dates and times.
- Ask at most **three questions per capture** across all actions. Allow a fourth only when a required detail is still missing. At the limit, save ready actions and offer an editable draft for incomplete ones.
- Show the actual date, time, destination, and outcome for each action. Use **Pending calendar sync** for queued changes and **Opened Clock** when the request was handed to Android Clock. After a sync conflict, show the current event details for review.

## 2. Architecture

```mermaid
flowchart TD
    subgraph Phone["VoiceDay on Android"]
        Input["Floating mic and capture panel<br/>Kotlin and Jetpack Compose"]
        Speech["On-device speech to text<br/>Whisper"]
        Commands["Request controller<br/>Follow-ups, validation, offline reminders"]
        Room["Room database<br/>Reminders, cached meetings, pending edits"]
        Timeline["Today timeline"]
        Sync["Calendar integration<br/>Android Calendar Provider"]
        Input -->|Voice| Speech
        Speech --> Commands
        Input -->|Typed text or choice| Commands
        Commands --> Room
        Room --> Timeline
        Room <--> Sync
    end
    Sync <--> Google["Google Calendar"]
    Commands --> Clock["Android Clock"]
    Room --> Scheduler["Android alarm scheduler"]
    Scheduler --> Notice["Reminder notification"]
    Notice -->|Done or Snooze| Commands
```

The app on the phone owns drafts, request interpretation, reminder state, and changes to your schedule. It checks the details and applies them through the appropriate Android or Calendar interface.

| Part | Implementation |
| --- | --- |
| **Android app** | Kotlin and Jetpack Compose for Today and the capture panel. Use a `WindowManager` application overlay for the small draggable mic. Keep its enabled state and edge position in DataStore. |
| **Transcription** | Bundle quantized Whisper Tiny English with whisper.cpp. Record during active capture in the foreground panel, update the draft locally, and pass the finalized transcript into the same controller as typed text. |
| **Understanding** | Parse supported requests locally. Resolve each action with the phone’s date and time, then show tap choices for ambiguous details. |
| **Offline understanding** | Recognize common personal reminder phrases on the phone, including “in five minutes,” “at 4 PM,” “every 30 minutes,” and actions such as **Done**, **Snooze**, and **Pause**. Offer editable time and repeat controls for requests the offline parser needs help with. |
| **Local storage** | Use Room for repeat rules, individual occurrences, calendar links, cached meetings, drafts, and queued edits. Keep a stable ID for each occurrence and queued action so a retry or repeated tap can resolve to the same record. |
| **Reminder delivery** | Use `AlarmManager` for due times and a notification receiver for **Done** and **Snooze**. Rebuild pending alarms from Room after reboot and when timing permissions change. |
| **Calendar** | Use Android’s Calendar Provider for synced Google calendars. The Android Google sync adapter handles network synchronization. Store the selected account and calendar ID on the phone. |
| **Clock** | Use Android’s alarm and timer intents when the request explicitly calls for those actions. |

[On-device speech recognition](https://github.com/ggml-org/whisper.cpp) · [Android offline-first architecture](https://developer.android.com/topic/architecture/data-layer/offline-first) · [Android Calendar Provider](https://developer.android.com/identity/providers/calendar-provider)

### What happens when a request runs

**Voice and text.** Resolve the transcript or typed text using the phone’s current time and time zone. The controller validates dates, times, supported actions, and event IDs. When matching an existing event, it resolves candidates against the selected calendar and offers them as buttons when needed. The app confirms each successful save when Android accepts it.

**Reminders.** Store the repeat rule separately from each occurrence. Schedule the next due time through Android and give each occurrence a stable notification action. **Done** completes that occurrence. **Snooze** changes when that occurrence next alerts. **Pause** stops future alerts for the series and queues corresponding updates for its future calendar entries. Each new occurrence follows the repeat schedule independently. Dismissed alerts stay pending. Group multiple missed occurrences of one habit so they remain easy to find.

**Calendar sync.** Save personal reminders locally. Create meetings and linked dated reminders in the selected Android calendar. The phone’s Google account sync sends those changes to Google when connected. Today reads instances from that calendar and shows linked reminders once, using the VoiceDay occurrence. Calendar-linked reminder entries are **Available** with VoiceDay as their alert source. Account selection applies to new requests. [Android Calendar Provider](https://developer.android.com/identity/providers/calendar-provider)

**Short intervals in Google Calendar.** The phone owns the full repeat schedule. Verify that a 30-minute repeat displays at the intended times in a test Google Calendar. If the native repeat rule can’t represent it, sync a rolling 24-hour window of individual **Available** entries with stable IDs and extend the window on sync. Show separate status for calendar sync and reminder delivery. The 24-hour window is the proposed fallback and needs real-calendar verification. [Calendar recurrence API](https://developers.google.com/workspace/calendar/api/v3/reference/events/insert) · [Calendar usage limits](https://developers.google.com/workspace/calendar/api/guides/quotas)

## Calendar and reminder update

| Request | Behavior | Verification |
| --- | --- | --- |
| Remind me every 30 minutes to drink water today | Save the first alert for 30 minutes from now. Keep repeating locally until midnight. | Check the first due time and make sure the rule never creates an occurrence at or after midnight. |
| Starting tomorrow, remind me every morning at 7 to go to the gym | Save a single daily series in the selected Google calendar. The first entry starts tomorrow at 7 AM with a Calendar alert at the start. | Read the first date, recurrence, and reminder offset from Android Calendar. |
| Schedule a meeting in 30 minutes | Keep the 30- and 10-minute advance alerts whose times are in the future. If both are due, post one Daybreak heads-up. | Check both alert boundaries and confirm which offsets were saved. |
| Move or cancel several existing events | Match the named upcoming events in the selected calendar and show the proposed changes before applying them together. Use Calendar to edit recurring and all-day entries. | Verify two confirmed changes and verify a stale match leaves the batch unapplied. |

VoiceDay uses Daybreak for its own reminder notifications and the late meeting cue. **Use Daybreak in Calendar** adds the sound to Android so you can select it for Google Calendar notifications.

## 3. Build sequence

| Milestone | Work | Pass condition |
| --- | --- | --- |
| **1. Prove capture and lock-screen delivery** | Build the Android shell, dedicated permission pages, responsive floating mic with idle dimming, typed capture panel, local reminder storage, exact timing access, and notification actions. | From another app on your phone, set a typed reminder, lock the phone, receive the alert, and tap **Done**. |
| **2. Add voice and guided follow-ups** | Integrate streaming speech recognition, local parsing, and tappable follow-ups. | A spoken request shows its transcript. Two supported actions in one sentence both resolve. An ambiguous time offers **AM** and **PM**, and the question cap is enforced. |
| **3. Connect Calendar and Clock** | Add account and calendar selection, event reads and changes, offline queue, calendar link for dated reminders, and Android Clock handoff. Test the short-interval calendar format. | Create and move events in the chosen test calendar. Queue one edit offline, reconnect, and see it apply once. A timed task, delayed reminder, and countdown each reach the right destination. |
| **4. Finish reminders and Today** | Add recurring occurrences, snoozing, pausing, voice completion, missed tasks, overlap handling, and the offline command path. | Complete one 30-minute occurrence and see the next one scheduled. Dismiss a different alert and find it under **Missed**. Meetings with the same start time and partial overlaps stay visible. |
| **5. Test the release end to end** | Use the real phone with the planned settings. Exercise capture from another app, connectivity changes, process restart, and notification actions. | The first-release walkthrough below succeeds, with the meeting visible in Google Calendar and the reminder marked **Done** in Today. |

### First-release walkthrough

1. In a supported app, tap the floating mic and say “Schedule Design Review tomorrow at 10 AM and remind me in two minutes to drink water.”
2. Tap an answer if a required detail is missing. Check the result for the Calendar event and the VoiceDay reminder, then return to your app.
3. Lock the phone before the reminder is due. When it appears, tap **Done** directly in the notification.
4. Check that Today shows the completed occurrence and that Design Review appears in the selected Google Calendar.

Before shipping the pilot, also run the same reminder path in airplane mode. Verify that a dated reminder can be scheduled on the phone and its calendar entry syncs on reconnect. Exercise calendar permission loss, a calendar edit made elsewhere, repeat **Pause**, and timing after reboot and unlock. Check these on the target phone because Android settings and idle behavior affect notification visibility and timing. [Android notification actions](https://developer.android.com/develop/ui/compose/notifications) · [Android idle behavior](https://developer.android.com/training/monitoring-device-state/doze-standby)

Calendar testing requires an Android test device and a Google account with a writable calendar.
