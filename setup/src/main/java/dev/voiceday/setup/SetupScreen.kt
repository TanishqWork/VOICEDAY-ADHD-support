package dev.voiceday.setup

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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

@Composable
fun SetupScreen(
    access: SetupAccess,
    status: SetupStatus,
    calendar: CalendarSelection,
    firstRun: Boolean,
    onAccess: (SetupAccess) -> Unit,
    onSelectCalendar: (Long) -> Unit,
    onAddGoogle: () -> Unit,
    onCalendarSync: () -> Unit,
    onRefreshCalendar: () -> Unit,
    onCalendarSound: () -> Unit,
    onTryMicrophone: () -> Unit,
    popupAlertsEnabled: Boolean,
    onPopupAlertsChanged: (Boolean) -> Unit,
    onBack: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().padding(horizontal = 22.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = "Back" }) {
                VoiceGlyph(Glyph.Back, Modifier.size(24.dp))
            }
            VoiceDayWordmark(Modifier.weight(1f))
        }
        if (firstRun) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                SetupAccess.entries.forEach { step ->
                    Box(
                        Modifier.weight(1f).height(4.dp)
                            .background(if (step.ordinal <= access.ordinal) Ink else Lavender, CircleShape),
                    )
                }
            }
        }
        AnimatedContent(
            targetState = access,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "Permission page",
        ) { page ->
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val pageEnabled = status.enabled(page, calendar)
                PermissionArt(page, pageEnabled)
                Text(page.heading, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black)
                Text(page.detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (page == SetupAccess.Calendar && calendar.hasAccess) {
                    CalendarPicker(calendar, onSelectCalendar, onAddGoogle, onCalendarSync, onRefreshCalendar)
                    TextButton(onClick = onCalendarSound) { Text("Use Daybreak in Calendar") }
                } else if (page == SetupAccess.FloatingMic && pageEnabled) {
                    Row(
                        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Show pop-up alerts", modifier = Modifier.weight(1f))
                        Switch(
                            checked = popupAlertsEnabled,
                            onCheckedChange = onPopupAlertsChanged,
                            modifier = Modifier.semantics { contentDescription = "Show pop-up alerts" },
                        )
                    }
                } else if (page == SetupAccess.Microphone && pageEnabled) {
                    TextButton(onClick = onTryMicrophone) { Text("Try microphone") }
                }
            }
        }
        val enabled = status.enabled(access, calendar)
        val chooseCalendar = access == SetupAccess.Calendar && calendar.hasAccess
        val advance = enabled || chooseCalendar && calendar.calendars.isNotEmpty()
        Button(
            onClick = {
                when {
                    advance -> onContinue()
                    chooseCalendar -> onAddGoogle()
                    else -> onAccess(access)
                }
            },
            enabled = !chooseCalendar || calendar.calendars.isEmpty() || enabled,
            modifier = Modifier.fillMaxWidth().padding(bottom = if (firstRun && !enabled) 0.dp else 12.dp).height(54.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Ink),
        ) {
            Text(
                when {
                    enabled -> if (firstRun) "Continue" else "Done"
                    chooseCalendar && calendar.calendars.isNotEmpty() -> "Choose a calendar"
                    chooseCalendar -> "Add Google account"
                    else -> access.enableLabel
                },
            )
        }
        if (firstRun && !enabled) {
            TextButton(
                onClick = onContinue,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
            ) { Text("Not now") }
        } else if (!firstRun && access == SetupAccess.FloatingMic && enabled) {
            TextButton(
                onClick = { onAccess(access) },
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
            ) { Text("Hide floating mic") }
        }
    }
}

@Composable
fun SettingsScreen(
    status: SetupStatus,
    calendar: CalendarSelection,
    onOpen: (SetupAccess) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TextButton(onClick = onBack) { Text("Back to Today") }
        Text("Settings", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black)
        SetupAccess.entries.forEach { access ->
            Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(access) }.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlyphTile(access)
                    Column(Modifier.weight(1f)) {
                        Text(access.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (access == SetupAccess.Calendar) calendar.selected?.name ?: "Choose a calendar"
                            else if (status.enabled(access, calendar)) "Enabled" else access.purpose,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    VoiceGlyph(Glyph.Arrow, Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun PermissionArt(access: SetupAccess, enabled: Boolean) {
    val shape = RoundedCornerShape(25.dp)
    Box(
        Modifier.fillMaxWidth().height(156.dp).background(access.accent, shape),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.height(98.dp).aspectRatio(1.32f).rotate(-8f),
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.5.dp, Ink),
            shadowElevation = 5.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                VoiceGlyph(access.glyph, Modifier.size(52.dp))
            }
        }
        if (enabled) {
            Box(
                Modifier.align(Alignment.BottomCenter).padding(start = 130.dp, bottom = 23.dp)
                    .size(32.dp).background(Mint, CircleShape).border(1.4.dp, Ink, CircleShape)
                    .semantics { contentDescription = "Enabled" },
                contentAlignment = Alignment.Center,
            ) { VoiceGlyph(Glyph.Check, Modifier.size(16.dp)) }
        }
    }
}

@Composable
private fun GlyphTile(access: SetupAccess) {
    Box(Modifier.size(44.dp).background(access.accent, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
        VoiceGlyph(access.glyph, Modifier.size(23.dp))
    }
}

@Composable
private fun CalendarPicker(
    calendar: CalendarSelection,
    onSelect: (Long) -> Unit,
    onAddGoogle: () -> Unit,
    onCalendarSync: () -> Unit,
    onRefresh: () -> Unit,
) {
    if (calendar.calendars.isEmpty()) {
        Text(
            if (calendar.unavailable) "Android couldn’t load your calendars. Try refreshing."
            else "Add a Google account on this phone or turn on Calendar sync for an existing account.",
        )
        Row {
            TextButton(onClick = onRefresh) { Text("Refresh calendars") }
            TextButton(onClick = onCalendarSync) { Text("Sync settings") }
        }
        return
    }

    calendar.calendars.forEach { option ->
        val selected = option.id == calendar.selected?.id
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (selected) Lavender else MaterialTheme.colorScheme.surface,
        ) {
            Row(
                Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = { onSelect(option.id) })
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(option.name, fontWeight = FontWeight.SemiBold)
                    Text(option.account, style = MaterialTheme.typography.bodySmall)
                }
                RadioButton(selected, onClick = null)
            }
        }
    }
    TextButton(onClick = onAddGoogle) { Text("Add another account") }
}

private fun SetupStatus.enabled(access: SetupAccess, calendar: CalendarSelection): Boolean = when (access) {
    SetupAccess.FloatingMic -> floatingMicEnabled
    SetupAccess.Microphone -> microphoneAllowed
    SetupAccess.Notifications -> notificationsAllowed
    SetupAccess.ExactReminders -> preciseRemindersAllowed
    SetupAccess.Calendar -> calendar.selected != null
}

private val SetupAccess.glyph: Glyph
    get() = when (this) {
        SetupAccess.FloatingMic -> Glyph.Overlay
        SetupAccess.Microphone -> Glyph.Mic
        SetupAccess.Notifications -> Glyph.Bell
        SetupAccess.ExactReminders -> Glyph.Timer
        SetupAccess.Calendar -> Glyph.Calendar
    }

private val SetupAccess.accent: Color
    get() = when (this) {
        SetupAccess.FloatingMic -> Peach
        SetupAccess.Microphone -> Lemon
        SetupAccess.Notifications -> Mint
        SetupAccess.ExactReminders -> Peach
        SetupAccess.Calendar -> Lavender
    }

private val SetupAccess.heading: String
    get() = when (this) {
        SetupAccess.FloatingMic -> "Capture from anywhere."
        SetupAccess.Microphone -> "Say it out loud."
        SetupAccess.Notifications -> "See what’s due."
        SetupAccess.ExactReminders -> "Get the timing right."
        SetupAccess.Calendar -> "Bring your calendar."
    }

private val SetupAccess.detail: String
    get() = when (this) {
        SetupAccess.FloatingMic -> "Give VoiceDay a place at the edge of your screen. Tap it to capture a thought over another app."
        SetupAccess.Microphone -> "Talk to VoiceDay and see the words appear as you speak. Your audio is processed on this phone."
        SetupAccess.Notifications -> "See reminders with your phone locked. Tap Done or Snooze right from the alert."
        SetupAccess.ExactReminders -> "Allow precise alarms to get an alert at the time you ask for."
        SetupAccess.Calendar -> "Choose a Google calendar synced to this phone. VoiceDay can show your meetings and add events to the calendar you select."
    }

private val SetupAccess.enableLabel: String
    get() = when (this) {
        SetupAccess.FloatingMic -> "Enable floating mic"
        SetupAccess.Microphone -> "Allow microphone"
        SetupAccess.Notifications -> "Allow notifications"
        SetupAccess.ExactReminders -> "Open alarm settings"
        SetupAccess.Calendar -> "Allow calendar access"
    }
