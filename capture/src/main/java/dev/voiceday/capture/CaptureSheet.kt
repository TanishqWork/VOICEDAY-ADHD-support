package dev.voiceday.capture

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import dev.voiceday.design.Coral
import dev.voiceday.design.Glyph
import dev.voiceday.design.Ink
import dev.voiceday.design.Lavender
import dev.voiceday.design.Mint
import dev.voiceday.design.Peach
import dev.voiceday.design.VoiceGlyph
import dev.voiceday.speech.OfflineSpeech
import dev.voiceday.speech.SpeechUpdate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class VoiceState { Ready, Preparing, Listening, Finishing }

private class VoiceSession {
    var stop = AtomicBoolean(false)
    var submitWhenFinished = false
    var job: Job? = null
}

private data class PendingCalendarEdits(
    val summaries: List<String>,
    val apply: (suspend () -> List<CaptureFeedback>)?,
    val remaining: List<CaptureRequest>,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaptureSheet(
    autoListen: Boolean,
    onClose: () -> Unit,
    onCalendar: () -> Unit,
    save: suspend (CaptureRequest) -> CaptureFeedback,
    understand: suspend (String, List<Clarification>) -> CaptureUnderstanding,
    reviewCalendarEdits: suspend (List<CaptureRequest.CalendarEdit>) -> CalendarEditReview,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val speech = remember(context) { OfflineSpeech(context) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var visible by remember { mutableStateOf(false) }
    var typing by rememberSaveable { mutableStateOf(!autoListen) }
    var text by rememberSaveable { mutableStateOf("") }
    var openedMic by rememberSaveable { mutableStateOf(false) }
    var listeningRequested by rememberSaveable { mutableStateOf(false) }
    var voiceState by remember { mutableStateOf(VoiceState.Ready) }
    val voiceFinalizing = voiceState == VoiceState.Finishing
    val voiceSession = remember { VoiceSession() }
    var level by remember { mutableFloatStateOf(0f) }
    var busy by remember { mutableStateOf(false) }
    var answers by remember { mutableStateOf(emptyList<Clarification>()) }
    var question by remember { mutableStateOf<CaptureUnderstanding.Question?>(null) }
    var answerText by remember { mutableStateOf("") }
    var calendarQuestion by remember { mutableStateOf<CalendarEditReview.ChooseEvent?>(null) }
    var selectionCount by remember { mutableStateOf(0) }
    var remainingActions by remember { mutableStateOf(emptyList<CaptureRequest>()) }
    var pendingEdits by remember { mutableStateOf<PendingCalendarEdits?>(null) }
    var feedback by remember { mutableStateOf(emptyList<CaptureFeedback>()) }
    var message by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = busy) { }

    fun clearResponse() {
        answers = emptyList()
        selectionCount = 0
        question = null
        calendarQuestion = null
        answerText = ""
        pendingEdits = null
        feedback = emptyList()
        message = null
    }

    fun submit(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        question = null
        calendarQuestion = null
        answerText = ""
        pendingEdits = null
        message = null
        feedback = emptyList()
        keyboard?.hide()
        scope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("VoiceDayCapture", "Could not save capture", error)
                message = "VoiceDay couldn’t save this request. Try again."
            } finally {
                busy = false
            }
        }
    }

    suspend fun saveRequests(requests: List<CaptureRequest>) {
        for (request in requests) {
            val result = try {
                save(request)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("VoiceDayCapture", "Could not save capture", error)
                CaptureFeedback("One request couldn’t be saved. Try capturing it again.", false)
            }
            feedback = feedback + result
        }
    }

    fun showCalendarReview(review: CalendarEditReview, remaining: List<CaptureRequest>) {
        when (review) {
            is CalendarEditReview.Ready -> pendingEdits = PendingCalendarEdits(
                review.summaries + remaining.mapNotNull(::calendarAddition), review.apply, remaining,
            )
            is CalendarEditReview.Blocked -> feedback = listOf(review.feedback)
            is CalendarEditReview.ChooseEvent -> {
                if (answers.size + selectionCount >= 3) message = "Edit your request to identify the event."
                else {
                    calendarQuestion = review
                    remainingActions = remaining
                }
            }
        }
    }

    suspend fun interpret(draft: String) {
        when (val result = understand(draft, answers)) {
            is CaptureUnderstanding.Message -> message = result.text
            is CaptureUnderstanding.Question -> {
                if (answers.size >= 3) message = "Add the missing details to your request and try again."
                else question = result
            }
            is CaptureUnderstanding.Actions -> {
                val (clock, other) = result.requests.partition { it is CaptureRequest.Timer || it is CaptureRequest.Alarm }
                val (edits, remaining) = other.partition { it is CaptureRequest.CalendarEdit }
                val additions = remaining.mapNotNull(::calendarAddition)
                val actions = remaining + clock
                when {
                    clock.size > 1 -> message = "Capture one Clock action at a time."
                    edits.isNotEmpty() -> showCalendarReview(
                        reviewCalendarEdits(edits.filterIsInstance<CaptureRequest.CalendarEdit>()), actions,
                    )
                    additions.isNotEmpty() -> pendingEdits = PendingCalendarEdits(additions, null, actions)
                    else -> saveRequests(actions)
                }
            }
        }
    }

    fun submitText() {
        val draft = text
        submit { interpret(draft) }
    }

    fun answerQuestion(answer: String) {
        val followUp = question ?: return
        answers = answers + Clarification(followUp.prompt, answer)
        submitText()
    }

    fun startVoice() {
        if (voiceSession.job?.isActive == true || busy) return
        keyboard?.hide()
        typing = false
        clearResponse()
        voiceState = VoiceState.Preparing
        listeningRequested = true
        val draft = text.trimEnd()
        val stop = AtomicBoolean(false)
        voiceSession.stop = stop
        voiceSession.submitWhenFinished = false

        fun updateDraft(transcript: String) {
            text = when {
                transcript.isBlank() -> draft
                draft.isBlank() -> transcript
                else -> "$draft $transcript"
            }
        }

        voiceSession.job = scope.launch {
            var needsReview = false
            try {
                lifecycle.withResumed { }
                speech.listen(stop).collect { update ->
                    if (voiceSession.stop !== stop || !listeningRequested) return@collect
                    when (update) {
                        SpeechUpdate.Listening -> {
                            if (!stop.get()) voiceState = VoiceState.Listening
                        }
                        is SpeechUpdate.Transcript -> {
                            updateDraft(update.text)
                            level = update.level
                        }
                        is SpeechUpdate.Finished -> {
                            updateDraft(update.text)
                            needsReview = update.needsReview
                        }
                    }
                }
                if (voiceSession.stop === stop && listeningRequested) {
                    listeningRequested = false
                    if (text.isBlank()) message = "Try again and speak close to the microphone."
                    else if (voiceSession.submitWhenFinished) {
                        if (needsReview) message = "Review the transcript, then tap Save request again."
                        else submitText()
                    }
                }
            } catch (error: CancellationException) {
                // The draft and listening preference survive a temporary loss of the foreground.
                throw error
            } catch (error: LinkageError) {
                Log.e("VoiceDaySpeech", "Could not load speech runtime", error)
                listeningRequested = false
                message = "Speech couldn’t start on this device. You can type your request."
            } catch (error: Exception) {
                Log.e("VoiceDaySpeech", "Could not run speech capture", error)
                listeningRequested = false
                message = "Check microphone access and try again, or type your request."
            } finally {
                if (voiceSession.stop === stop) {
                    voiceState = VoiceState.Ready
                    level = 0f
                }
            }
        }
    }

    fun finishVoice(submit: Boolean) {
        if (voiceState == VoiceState.Finishing) return
        voiceSession.submitWhenFinished = submit
        voiceState = VoiceState.Finishing
        voiceSession.stop.set(true)
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> if (listeningRequested) startVoice()
                Lifecycle.Event.ON_PAUSE -> voiceSession.job?.cancel()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            voiceSession.job?.cancel()
        }
    }

    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startVoice() else {
            typing = true
            message = "Allow microphone access in VoiceDay Settings to use voice."
        }
    }

    fun requestVoice() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startVoice()
        } else {
            askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(autoListen) {
        visible = true
        if (autoListen && !openedMic) {
            lifecycle.withResumed { }
            openedMic = true
            requestVoice()
        }
    }

    LaunchedEffect(typing, visible) {
        if (typing && visible) {
            lifecycle.withResumed { }
            // Wait until the text field has joined the animated panel.
            kotlinx.coroutines.delay(180)
            focus.requestFocus()
            keyboard?.show()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(Ink.copy(alpha = .43f)).clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = !busy,
                onClickLabel = "Close capture",
                onClick = onClose,
            ),
        )
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            enter = slideInVertically { it / 3 } + fadeIn(),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
                modifier = Modifier.statusBarsPadding().imePadding().navigationBarsPadding(),
            ) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(11.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (feedback.any { it.saved }) "Here’s what changed" else "Capture",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Black,
                        )
                        TextButton(enabled = !busy, onClick = onClose) { Text("Close") }
                    }
                    val edits = pendingEdits
                    if (edits != null) {
                        Text("Review Calendar changes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        edits.summaries.forEach { summary ->
                            Surface(color = Lavender, shape = RoundedCornerShape(14.dp)) {
                                Text(summary, Modifier.fillMaxWidth().padding(12.dp))
                            }
                        }
                        PrimaryButton("Apply Calendar changes", onClick = {
                            submit {
                                feedback = edits.apply?.invoke().orEmpty()
                                if (feedback.all { it.saved }) saveRequests(edits.remaining)
                            }
                        }, enabled = !busy)
                        TextButton(onClick = { clearResponse(); typing = true }, enabled = !busy) {
                            Text("Edit request")
                        }
                    } else if (calendarQuestion != null) {
                        val selection = requireNotNull(calendarQuestion)
                        Text(selection.prompt, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        selection.options.forEach { option ->
                            OutlinedButton(onClick = {
                                val remaining = remainingActions
                                selectionCount++
                                submit { showCalendarReview(option.select(), remaining) }
                            }, modifier = Modifier.fillMaxWidth()) { Text(option.label) }
                        }
                        TextButton(onClick = { clearResponse(); typing = true }) { Text("Edit request") }
                    } else if (feedback.any { it.saved }) {
                        feedback.forEach { result ->
                            Surface(color = if (result.saved) Mint else Peach, shape = RoundedCornerShape(16.dp)) {
                                Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    if (result.saved) VoiceGlyph(Glyph.Check, Modifier.size(22.dp))
                                    Text(result.message)
                                }
                            }
                        }
                        if (feedback.any { it.openCalendar }) {
                            TextButton(onClick = onCalendar, enabled = !busy) { Text("Choose a calendar") }
                        }
                        PrimaryButton("Back to what I was doing", onClose, enabled = !busy)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !typing,
                                enabled = !busy && !voiceFinalizing,
                                onClick = { if (typing) requestVoice() },
                                label = { Text("Voice") },
                                leadingIcon = { VoiceGlyph(Glyph.Mic, Modifier.size(16.dp)) },
                            )
                            FilterChip(
                                selected = typing,
                                enabled = !busy && !voiceFinalizing,
                                onClick = {
                                    listeningRequested = false
                                    voiceSession.job?.cancel()
                                    typing = true
                                    message = null
                                },
                                label = { Text("Type") },
                                leadingIcon = { VoiceGlyph(Glyph.Keyboard, Modifier.size(17.dp)) },
                            )
                        }
                        if (typing) {
                            OutlinedTextField(
                                value = text,
                                onValueChange = {
                                    text = it
                                    clearResponse()
                                },
                                label = { Text("Your request") },
                                placeholder = { Text("Remind me to drink water in five minutes") },
                                minLines = 2,
                                maxLines = 5,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                            )
                        } else {
                            VoiceCard(voiceState, level, text, busy || voiceFinalizing) {
                                if (voiceState == VoiceState.Ready) requestVoice() else finishVoice(submit = false)
                            }
                        }
                        question?.let { followUp ->
                            Text(followUp.prompt, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                followUp.choices.forEach { choice ->
                                    OutlinedButton(onClick = { answerQuestion(choice) }) { Text(choice) }
                                }
                            }
                            if (followUp.choices.isEmpty()) {
                                OutlinedTextField(
                                    value = answerText, onValueChange = { answerText = it },
                                    label = { Text("Your answer") }, modifier = Modifier.fillMaxWidth(),
                                )
                                PrimaryButton("Continue", { answerQuestion(answerText.trim()) }, answerText.isNotBlank())
                            }
                        }
                        (listOfNotNull(message) + feedback.map { it.message }).forEach {
                            Surface(color = Lavender, shape = RoundedCornerShape(14.dp)) {
                                Text(it, Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (feedback.any { it.openCalendar }) {
                            TextButton(onClick = onCalendar, enabled = !busy) { Text("Choose a calendar") }
                        }
                        if (question == null) {
                            PrimaryButton(
                                when {
                                    busy -> "Checking request…"
                                    voiceState == VoiceState.Finishing -> "Finishing transcript…"
                                    else -> "Save request"
                                },
                                onClick = {
                                    if (voiceState == VoiceState.Listening) finishVoice(submit = true)
                                    else if (!listeningRequested) submitText()
                                },
                                enabled = !busy && (voiceState == VoiceState.Listening ||
                                    voiceState == VoiceState.Ready && !listeningRequested && text.isNotBlank()),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun calendarAddition(request: CaptureRequest): String? {
    fun at(time: Long) = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a"))
    return when (request) {
        is CaptureRequest.Meeting -> "Add ${request.title}\n${at(request.startsAt)}"
        is CaptureRequest.DailyCalendarEntry -> "Add ${request.title}\nDaily from ${at(request.startsAt)}"
        is CaptureRequest.Reminder -> if (request.calendarRequested) {
            "Add ${request.title}\nReminder and Calendar entry at ${at(request.dueAt)}"
        } else null
        else -> null
    }
}

@Composable
private fun VoiceCard(state: VoiceState, level: Float, transcript: String, busy: Boolean, onToggle: () -> Unit) {
    val transcriptScroll = rememberScrollState()
    LaunchedEffect(transcript, transcriptScroll.maxValue, state) {
        if (state == VoiceState.Listening && transcriptScroll.maxValue != Int.MAX_VALUE) {
            transcriptScroll.scrollTo(transcriptScroll.maxValue)
        }
    }
    Surface(color = Peach, shape = RoundedCornerShape(20.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                Box(
                    Modifier.size(52.dp).background(Coral, CircleShape)
                        .clickable(enabled = !busy, role = Role.Button, onClickLabel = voiceLabel(state), onClick = onToggle),
                    contentAlignment = Alignment.Center,
                ) { VoiceGlyph(Glyph.Mic, Modifier.size(25.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(voiceLabel(state), fontWeight = FontWeight.Bold)
                    if (state == VoiceState.Listening) {
                        TextButton(onClick = onToggle) { Text("Stop and review") }
                    }
                }
            }
            Waveform(level, state == VoiceState.Listening)
            Text(
                transcript.ifBlank { "Your words will appear here." },
                modifier = Modifier.fillMaxWidth().heightIn(max = 140.dp).verticalScroll(transcriptScroll),
                style = MaterialTheme.typography.bodyLarge,
                color = if (transcript.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else Ink,
            )
        }
    }
}

@Composable
private fun Waveform(level: Float, active: Boolean) {
    val phase = if (active) {
        val transition = rememberInfiniteTransition(label = "Listening waveform")
        val position by transition.animateFloat(
            0f, 6.283f,
            animationSpec = infiniteRepeatable(tween(850, easing = LinearEasing), RepeatMode.Restart),
            label = "Waveform phase",
        )
        position
    } else 0f
    Canvas(Modifier.fillMaxWidth().height(29.dp)) {
        val bars = 24
        val spacing = size.width / (bars + 1)
        repeat(bars) { index ->
            val base = abs(sin(index * .61f + phase))
            val height = size.height * (.16f + base * if (active) (.20f + level * .64f) else .20f)
            val x = spacing * (index + 1)
            drawLine(
                if (index < 12) Color(0xFF7759CC) else Color(0xFFB54344),
                Offset(x, (size.height - height) * .5f),
                Offset(x, (size.height + height) * .5f),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun PrimaryButton(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(51.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Ink),
    ) { Text(label) }
}

private fun voiceLabel(state: VoiceState): String = when (state) {
    VoiceState.Ready -> "Tap to speak"
    VoiceState.Preparing -> "Getting the mic ready…"
    VoiceState.Listening -> "Listening…"
    VoiceState.Finishing -> "Finishing transcript…"
}
