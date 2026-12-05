package dev.voiceday.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.voiceday.calendar.CalendarMeeting
import dev.voiceday.calendar.CalendarSelection
import dev.voiceday.design.Coral
import dev.voiceday.design.Glyph
import dev.voiceday.design.Ink
import dev.voiceday.design.Lavender
import dev.voiceday.design.Lemon
import dev.voiceday.design.Mint
import dev.voiceday.design.Peach
import dev.voiceday.design.VoiceDayWordmark
import dev.voiceday.design.VoiceGlyph
import dev.voiceday.reminders.ReminderItem
import dev.voiceday.reminders.ReminderRule
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

@Composable
fun TodayScreen(
    reminders: List<ReminderItem>,
    pausedRepeats: List<ReminderRule>,
    calendar: CalendarSelection,
    onCapture: (Boolean) -> Unit,
    onSettings: () -> Unit,
    onCalendar: () -> Unit,
    onOpenMeeting: (CalendarMeeting) -> Unit,
    onDone: (String) -> Unit,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(reminders) {
        while (true) {
            now = System.currentTimeMillis()
            delay(10_000)
        }
    }
    val date = dateOf(now)
    val pending = reminders.filter { it.doneAt == null }
    val missed = pending.filter { it.alertAt <= now }.map(AgendaEntry::Reminder)
    val agenda = pending.filter { it.alertAt > now }.map(AgendaEntry::Reminder) +
        calendar.meetings.filter { it.endsAt >= now }.map(AgendaEntry::Meeting)
    val today = agenda.filter { dateOf(it.start) <= date }
    val later = agenda.filter { dateOf(it.start) > date }
    val completed = reminders.filter { it.doneAt?.let(::dateOf) == date }.map(AgendaEntry::Reminder)

    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 20.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VoiceDayWordmark()
            IconButton(onClick = onSettings, modifier = Modifier.semantics { contentDescription = "Settings" }) {
                VoiceGlyph(Glyph.Settings, Modifier.size(24.dp))
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(13.dp)) {
            item("title") {
                Column(Modifier.padding(top = 10.dp)) {
                    Text(date.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Today", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Black)
                }
            }
            item("capture") { CaptureCard(onCapture) }
            item("calendar") {
                Surface(color = Lavender, shape = RoundedCornerShape(16.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clickable(onClick = onCalendar).padding(13.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        VoiceGlyph(Glyph.Calendar, Modifier.size(22.dp))
                        Text(calendar.selected?.name ?: "Connect Google Calendar", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        VoiceGlyph(Glyph.Arrow, Modifier.size(16.dp))
                    }
                }
            }
            section("Missed", missed, onDone, onPause, onOpenMeeting)
            if (today.isEmpty() && missed.isEmpty()) {
                item("empty") {
                    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Your day is clear", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Capture a reminder or add a meeting to get started.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            section("Schedule", today, onDone, onPause, onOpenMeeting)
            section("Later", later, onDone, onPause, onOpenMeeting, showDate = true)
            section("Done", completed, onDone, onPause, onOpenMeeting)
            if (pausedRepeats.isNotEmpty()) {
                item("paused") { SectionTitle("Paused repeats") }
                items(pausedRepeats, key = { "paused-${it.id}" }) { repeat ->
                    Surface(color = Peach, shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(repeat.title, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = { onResume(repeat.id) }) { Text("Resume") }
                        }
                    }
                }
            }
            item("footer") { Box(Modifier.padding(bottom = 8.dp)) }
        }
    }
}

@Composable
private fun CaptureCard(onCapture: (Boolean) -> Unit) {
    Surface(color = Peach, shape = RoundedCornerShape(23.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Capture a thought", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                    Text("A meeting, a reminder, or a timer.", style = MaterialTheme.typography.bodyMedium)
                }
                Box(Modifier.size(51.dp).background(Coral, CircleShape), contentAlignment = Alignment.Center) {
                    VoiceGlyph(Glyph.Mic, Modifier.size(26.dp))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { onCapture(true) },
                    colors = ButtonDefaults.buttonColors(containerColor = Ink),
                    modifier = Modifier.weight(1f),
                ) { Text("Speak") }
                OutlinedButton(onClick = { onCapture(false) }, modifier = Modifier.weight(1f)) {
                    Text("Type")
                }
            }
        }
    }
}

private sealed interface AgendaEntry {
    val start: Long

    data class Reminder(val item: ReminderItem) : AgendaEntry {
        override val start: Long get() = item.alertAt
    }

    data class Meeting(val item: CalendarMeeting) : AgendaEntry {
        override val start: Long get() = item.startsAt
    }
}

private fun LazyListScope.section(
    title: String,
    entries: List<AgendaEntry>,
    onDone: (String) -> Unit,
    onPause: (String) -> Unit,
    onOpenMeeting: (CalendarMeeting) -> Unit,
    showDate: Boolean = false,
) {
    if (entries.isEmpty()) return
    item(key = "heading-$title") { SectionTitle(title) }
    val groups = entries.sortedBy { it.start }.groupBy { entry ->
        if ((entry as? AgendaEntry.Meeting)?.item?.allDay == true) -1 else entry.start / 60_000
    }.toList()
    items(groups, key = { "$title-${it.first}" }) { (time, group) ->
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.fillMaxWidth()) {
            Text(
                if (time < 0) "All day" else formatTime(time * 60_000, showDate),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(.23f).padding(top = 13.dp),
            )
            Column(Modifier.weight(.77f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                group.forEach { entry ->
                    when (entry) {
                        is AgendaEntry.Reminder -> ReminderCard(entry.item, title == "Missed", onDone, onPause)
                        is AgendaEntry.Meeting -> MeetingCard(entry.item) { onOpenMeeting(entry.item) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable
private fun MeetingCard(meeting: CalendarMeeting, onOpen: () -> Unit) {
    Surface(color = Lavender, shape = RoundedCornerShape(15.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VoiceGlyph(Glyph.Calendar, Modifier.size(19.dp))
            Column(Modifier.weight(1f)) {
                Text(meeting.title, fontWeight = FontWeight.SemiBold)
                val time = if (meeting.allDay) "All day" else "Until " + formatTime(meeting.endsAt, false)
                Text(
                    listOfNotNull(time, meeting.location?.takeIf { it.isNotBlank() }).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun ReminderCard(item: ReminderItem, missed: Boolean, onDone: (String) -> Unit, onPause: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fill = when {
        item.doneAt != null -> Mint
        missed -> Lemon
        else -> colors.surface
    }
    Surface(color = fill, shape = RoundedCornerShape(15.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                VoiceGlyph(if (item.doneAt == null) Glyph.Bell else Glyph.Check, Modifier.size(18.dp))
                Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            item.repeatMinutes?.let { Text("Every $it min", style = MaterialTheme.typography.labelMedium) }
            if (item.doneAt == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(onClick = { onDone(item.id) }) { Text("Done") }
                    if (item.repeatMinutes != null && !item.paused) {
                        TextButton(onClick = { onPause(item.ruleId) }) { Text("Pause repeat") }
                    }
                }
            }
        }
    }
}

private fun dateOf(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

private fun formatTime(millis: Long, showDate: Boolean): String {
    val pattern = if (showDate) "MMM d, h:mm a" else "h:mm a"
    return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern))
}
