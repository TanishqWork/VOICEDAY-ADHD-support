package dev.voiceday.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dev.voiceday.calendar.CalendarSelection
import dev.voiceday.calendar.GoogleCalendars
import dev.voiceday.capture.FloatingMic
import dev.voiceday.design.VoiceDayTheme
import dev.voiceday.reminders.DaybreakSound
import dev.voiceday.reminders.Reminders
import dev.voiceday.setup.SettingsScreen
import dev.voiceday.setup.SetupAccess
import dev.voiceday.setup.SetupScreen
import dev.voiceday.setup.SetupStatus
import dev.voiceday.setup.readSetupStatus
import dev.voiceday.setup.runtimePermission
import dev.voiceday.setup.settingsIntent
import dev.voiceday.today.TodayScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val reminders by lazy { Reminders.get(this) }
    private val calendars by lazy { GoogleCalendars(this) }
    private val preferences by lazy { getSharedPreferences("voiceday", MODE_PRIVATE) }
    private var onboarding by mutableStateOf(false)
    private var popupAlertsEnabled by mutableStateOf(true)
    private var showingSettings by mutableStateOf(false)
    private var permissionPage by mutableStateOf<SetupAccess?>(null)
    private var status by mutableStateOf<SetupStatus?>(null)
    private var calendar by mutableStateOf(CalendarSelection())
    private var calendarRead: Job? = null
    private var daybreakSetup: Job? = null
    private var floatingMicScreen: AutoCloseable? = null

    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshStatus()
    }
    private val askCalendar = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refreshCalendar()
    }
    private val overlaySettings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (readSetupStatus(this, false).overlayAllowed && !FloatingMic.enable(this)) {
            showMessage("VoiceDay couldn’t show the floating mic.")
        }
        refreshStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        onboarding = savedInstanceState?.getBoolean("onboarding") ?: !preferences.getBoolean(SETUP_KEY, false)
        showingSettings = savedInstanceState?.getBoolean("settings") ?: false
        permissionPage = if (savedInstanceState != null) {
            savedInstanceState.getString("permission-page")?.let(SetupAccess::valueOf)
        } else if (onboarding) {
            SetupAccess.FloatingMic
        } else {
            null
        }
        if (intent.action == OPEN_CALENDAR) openCalendar()
        refreshStatus()
        setContent {
            VoiceDayTheme {
                BackHandler(enabled = permissionPage != null || showingSettings, onBack = ::navigateBack)
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    val screen = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                    val current = permissionPage
                    val permissions = requireNotNull(status)
                    when {
                        current != null -> SetupScreen(
                            access = current,
                            status = permissions,
                            calendar = calendar,
                            firstRun = onboarding,
                            onAccess = ::chooseAccess,
                            onSelectCalendar = ::selectCalendar,
                            onAddGoogle = ::addGoogleAccount,
                            onCalendarSync = ::calendarSyncSettings,
                            onRefreshCalendar = ::refreshCalendar,
                            onCalendarSound = ::calendarSoundSettings,
                            onTryMicrophone = { capture(true) },
                            popupAlertsEnabled = popupAlertsEnabled,
                            onPopupAlertsChanged = { enabled ->
                                FloatingMic.setPopupAlertsEnabled(this, enabled)
                                refreshStatus()
                            },
                            onBack = ::navigateBack,
                            onContinue = ::advance,
                            modifier = screen,
                        )
                        showingSettings -> SettingsScreen(
                            status = permissions,
                            calendar = calendar,
                            onOpen = { permissionPage = it },
                            onBack = { showingSettings = false },
                            modifier = screen,
                        )
                        else -> {
                            val items by reminders.items.collectAsStateWithLifecycle(emptyList())
                            val paused by reminders.pausedRepeats.collectAsStateWithLifecycle(emptyList())
                            TodayScreen(
                                reminders = items,
                                pausedRepeats = paused,
                                calendar = calendar,
                                onCapture = ::capture,
                                onSettings = {
                                    refreshStatus()
                                    showingSettings = true
                                },
                                onCalendar = ::openCalendar,
                                onOpenMeeting = { event ->
                                    try {
                                        startActivity(GoogleCalendars.viewMeetingIntent(event))
                                    } catch (_: ActivityNotFoundException) {
                                        showMessage("Open Google Calendar to view this event.")
                                    }
                                },
                                onDone = { id -> updateReminders { reminders.done(id) } },
                                onPause = { id -> updateReminders { reminders.setPaused(id, true) } },
                                onResume = { id -> updateReminders { reminders.setPaused(id, false) } },
                                modifier = screen,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == OPEN_CALENDAR) openCalendar()
    }

    override fun onStart() {
        super.onStart()
        floatingMicScreen = FloatingMic.bindToday(this)
    }

    override fun onStop() {
        floatingMicScreen?.close()
        floatingMicScreen = null
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        FloatingMic.restore(this)
        refreshStatus()
        refreshCalendar()
        updateReminders { reminders.refreshSchedule() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("onboarding", onboarding)
        outState.putBoolean("settings", showingSettings)
        outState.putString("permission-page", permissionPage?.name)
        super.onSaveInstanceState(outState)
    }

    private fun advance() {
        if (onboarding) {
            val next = (permissionPage?.ordinal ?: -1) + 1
            permissionPage = SetupAccess.entries.getOrNull(next)
            if (permissionPage == null) {
                preferences.edit().putBoolean(SETUP_KEY, true).apply()
                onboarding = false
            }
        } else {
            permissionPage = null
        }
    }

    private fun navigateBack() {
        val current = permissionPage
        when {
            onboarding && current != null -> {
                val previous = SetupAccess.entries.getOrNull(current.ordinal - 1)
                if (previous == null) finish() else permissionPage = previous
            }
            current != null -> permissionPage = null
            else -> showingSettings = false
        }
    }

    private fun capture(voice: Boolean) {
        startActivity(Intent(this, CaptureActivity::class.java).putExtra(CaptureActivity.AUTO_LISTEN, voice))
    }

    private fun openCalendar() {
        permissionPage = SetupAccess.Calendar
        refreshCalendar()
    }

    private fun selectCalendar(id: Long) = runCalendarAction {
        if (!calendars.select(id)) showMessage("That calendar is no longer writable. Refresh the list.")
        refreshCalendar()
    }

    private fun refreshCalendar() {
        (application as VoiceDayApplication).calendarPopups.refresh()
        calendarRead?.cancel()
        calendarRead = lifecycleScope.launch {
            calendar = calendars.readSelection()
        }
    }

    private fun addGoogleAccount() {
        try {
            startActivity(GoogleCalendars.addGoogleAccountIntent())
        } catch (_: ActivityNotFoundException) {
            showMessage("Open Android Settings to add a Google account and enable Calendar sync.")
        }
    }

    private fun calendarSyncSettings() {
        try {
            startActivity(Intent(Settings.ACTION_SYNC_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            showMessage("Open Android Settings and enable sync for your Google account.")
        }
    }

    private fun calendarSoundSettings() {
        if (daybreakSetup?.isActive == true) return
        daybreakSetup = lifecycleScope.launch {
            try {
                DaybreakSound.addToAndroidSounds(this@MainActivity)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage("VoiceDay couldn’t add Daybreak to Android sounds. Try again.")
                return@launch
            }
            try {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, "com.google.android.calendar"))
                showMessage("Choose Daybreak under Calendar notifications → Sound.")
            } catch (_: ActivityNotFoundException) {
                showMessage("Open Google Calendar notification settings and choose Daybreak.")
            }
        }
    }

    private fun chooseAccess(access: SetupAccess) {
        try {
            when (access) {
                SetupAccess.FloatingMic -> {
                    when {
                        FloatingMic.isEnabled(this) -> FloatingMic.disable(this)
                        status?.overlayAllowed == true -> {
                            if (!FloatingMic.enable(this)) showMessage("VoiceDay couldn’t show the floating mic.")
                        }
                        else -> overlaySettings.launch(settingsIntent(this, access))
                    }
                    refreshStatus()
                }
                SetupAccess.Microphone, SetupAccess.Notifications -> {
                    val permission = runtimePermission(access)
                    val askedKey = "asked-$access"
                    if (permission == null || preferences.getBoolean(askedKey, false) &&
                        !shouldShowRequestPermissionRationale(permission)
                    ) {
                        startActivity(settingsIntent(this, access))
                    } else {
                        preferences.edit().putBoolean(askedKey, true).apply()
                        askPermission.launch(permission)
                    }
                }
                SetupAccess.ExactReminders -> startActivity(settingsIntent(this, access))
                SetupAccess.Calendar -> {
                    val askedKey = "asked-calendar"
                    if (preferences.getBoolean(askedKey, false) &&
                        GoogleCalendars.PERMISSIONS.none { shouldShowRequestPermissionRationale(it) }
                    ) {
                        startActivity(settingsIntent(this, access))
                    } else {
                        preferences.edit().putBoolean(askedKey, true).apply()
                        askCalendar.launch(GoogleCalendars.PERMISSIONS)
                    }
                }
            }
        } catch (_: ActivityNotFoundException) {
            showMessage("Open Android Settings to manage this access.")
        }
    }

    private fun refreshStatus() {
        status = readSetupStatus(this, FloatingMic.isEnabled(this))
        popupAlertsEnabled = FloatingMic.popupAlertsEnabled(this)
        (application as VoiceDayApplication).calendarPopups.refresh()
    }

    private fun runCalendarAction(action: suspend () -> Unit) {
        lifecycleScope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage("VoiceDay couldn’t update Calendar. Refresh calendars and try again.")
            }
        }
    }

    private fun updateReminders(action: suspend () -> Unit) {
        lifecycleScope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage("VoiceDay couldn’t update reminders. Try again.")
            }
        }
    }

    private fun showMessage(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        const val OPEN_CALENDAR = "dev.voiceday.app.OPEN_CALENDAR"
        private const val SETUP_KEY = "setup-wizard-complete"
    }
}
