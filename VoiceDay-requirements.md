# VoiceDay requirements

## Visual direction and onboarding

- Use the cream folded note and burgundy waveform on coral as the logo reference. Use warm surfaces, rounded panels, and a compact capture sheet with tappable choices.
- Keep the floating VoiceDay mic translucent while idle. Tapping or dragging begins a 3.5-second brightening animation, with capture or movement responding immediately. Fade back to the idle state after interaction and capture have ended. Snap to the screen edge and remember the position.
- Keep the enabled floating mic running when the main VoiceDay screen leaves Recents. If Android restarts the service after reclaiming its process, restore the mic at its saved position. Respect Hide mic and Android’s explicit stop controls.
- Give the floating mic, microphone, notifications, precise reminders, and Google Calendar their own onboarding pages. Each page opens its own Android prompt or settings screen, with **Not now** to skip that step. Settings opens the same dedicated pages.
- Bundle an English speech model so the capture panel can listen offline on a phone without a preinstalled recognizer. Show when the microphone is preparing or listening, display live transcription, and let the user review the words before saving.
- Keep dictation open through pauses while the capture panel is active. Preserve earlier words, and let the user tap **Save request** while listening to finish the transcript and submit it. Temporarily leaving the foreground pauses recording and keeps the draft.
- Let the user grant Android calendar access and choose a writable Google calendar synced to the phone. Provide an account and sync setup path when Android hasn’t downloaded any Google calendars.

## Follow-ups in the capture panel

People use VoiceDay while doing something else. Make follow-ups quick to read and answer with one tap.

- Ask one short question at a time when a detail affects the requested action.
- Show tappable choices first when the likely answers are clear. Use **Yes** and **No** for simple confirmations and specific labels for multiple-choice questions.
- Let the user speak or type an answer when the choices are insufficient.
- Use the selected answer to continue the original request. Once the required details are clear, save the change and show what happened.
- Ask up to three follow-up questions per capture, counting all requests in that capture. Allow a fourth only when a required detail is still missing.
- If the limit is reached, save the requests that are ready and offer an editable draft for any incomplete request.

For “Remind me at one,” ask “1 AM or 1 PM?” and offer **1 AM** and **1 PM** buttons.

If two meetings match “design review,” show the date and time of each as selectable options.

## Choosing where a request goes

| What the user wants | Destination | Example |
| --- | --- | --- |
| Schedule, move, or cancel a meeting, appointment, or time block | Selected Google Calendar | “Push my design review back an hour.” |
| Set a reminder for a specific time, day, or date | VoiceDay reminder linked to the selected Google Calendar | “Remind me about the dentist at 4 PM” or “Remind me on Friday to send the form.” |
| Schedule a recurring habit or routine | VoiceDay reminder linked to the selected Google Calendar | “Remind me to drink water every 30 minutes.” |
| Get a reminder after a delay | VoiceDay reminder, visible in Today | “Remind me to check the laundry in five minutes.” |
| Set an alarm or run a countdown | Android Clock | “Set an alarm for 7 AM,” “Start a ten-minute timer,” or “Give me ten minutes.” |

Use the destination the user explicitly names when it supports the request. Recognize alarms, timers, and changes to calendar events before interpreting the time as a schedule or a delay. If the destination or scheduled time is genuinely unclear, show the relevant choices and count the question toward the same follow-up limit.

For a calendar-linked reminder, save and schedule it on the phone immediately and sync it to Google Calendar when connected. Show a single item for each occurrence in Today. The calendar entry shows the time as **Available** while VoiceDay handles notifications, snoozing, pausing, and completion. Confirm the saved destination and show **Pending sync** when the calendar update is queued.
