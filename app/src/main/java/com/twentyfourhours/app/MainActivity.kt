package com.twentyfourhours.app

import android.app.TimePickerDialog
import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.os.Build
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private val Background = Color(0xFF0D0E11)
private val SurfaceDark = Color(0xFF17191E)
private val Raised = Color(0xFF20232A)
private val TextPrimary = Color(0xFFF4F3F7)
private val TextMuted = Color(0xFF858B98)
private val Accent = Color(0xFFB7A6FF)
private val RingTrack = Color(0xFF202124)

// Rich jewel tones used consistently by the activity picker, cards, and clock ring.
private val Palette = listOf(
    Color(0xFFA92D2D), // Red
    Color(0xFFA9502D), // Vermilion
    Color(0xFFA9742D), // Orange
    Color(0xFFA9972D), // Golden yellow
    Color(0xFF97A92D), // Lime
    Color(0xFF74A92D), // Leaf green
    Color(0xFF50A92D), // Green
    Color(0xFF2DA92D), // Spring green
    Color(0xFF2DA950), // Jade
    Color(0xFF2DA974), // Sea green
    Color(0xFF2DA997), // Teal
    Color(0xFF2D97A9), // Cyan
    Color(0xFF2D74A9), // Ocean blue
    Color(0xFF2D50A9), // Royal blue
    Color(0xFF2D2DA9), // Indigo
    Color(0xFF502DA9), // Violet
    Color(0xFF742DA9), // Purple
    Color(0xFF972DA9), // Orchid
    Color(0xFFA92D97), // Magenta
    Color(0xFFA92D74), // Berry
    Color(0xFFA92D50), // Rose
)

private data class ActivityBlock(
    val id: Long,
    val title: String,
    val start: Int,
    val end: Int,
    val color: String,
    val subactivities: List<String> = emptyList(),
)

private data class RunningActivity(
    val id: Long,
    val title: String,
    val startedAtMillis: Long,
    val startDate: LocalDate,
    val startMinute: Int,
    val color: String,
    val subactivities: List<String> = emptyList(),
    val scheduledStopAtMillis: Long? = null,
)

class MainActivity : ComponentActivity() {
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = AndroidColor.rgb(13, 14, 17)
        window.navigationBarColor = AndroidColor.rgb(13, 14, 17)
        window.decorView.systemUiVisibility = 0
        setContent { PlannerApp() }
    }

    override fun onResume() {
        super.onResume()
        // Reapply the saved deadline after the user returns from exact-alarm settings.
        loadRunningActivity(this)?.let { scheduleAutomaticStop(this, it) }
    }
}

@Composable
private fun PlannerApp() {
    val context = LocalContext.current
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    val activities = remember(selectedDate) {
        mutableStateListOf<ActivityBlock>().apply { addAll(loadActivities(context, selectedDate)) }
    }

    var editorOpen by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<ActivityBlock?>(null) }
    var suggestedStart by remember { mutableIntStateOf(0) }
    var suggestedEnd by remember { mutableIntStateOf(60) }
    var currentMinute by remember {
        mutableIntStateOf(LocalTime.now().let { it.hour * 60 + it.minute })
    }
    var runningActivity by remember { mutableStateOf(loadRunningActivity(context)) }
    var timerNowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var editingRunningActivity by remember { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { requestExactAlarmAccessIfNeeded(context) }

    val runningPreview = runningActivity?.takeIf { it.startDate == selectedDate }?.let { active ->
        // For a scheduled live activity, preview its scheduled end; otherwise the
        // ring keeps following the current time while the list labels it "Ongoing".
        val previewEnd = (active.scheduledStopAtMillis?.let { minuteOnDate(active.startDate, it) }
            ?: minuteOnDate(active.startDate, timerNowMillis))
            .coerceIn(active.startMinute + 1, active.startMinute + 1440)
        ActivityBlock(
            active.id, active.title, active.startMinute, previewEnd, active.color, active.subactivities,
        )
    }
    val dayEntries = (activities.toList() + listOfNotNull(runningPreview))
        .distinctBy { it.id }
        .sortedBy { it.start }

    fun editRunningActivity() {
        if (runningActivity == null) return
        selected = null
        editingRunningActivity = true
        editorOpen = true
    }

    fun editAt(minute: Int) {
        editingRunningActivity = false
        val found = activities.firstOrNull { contains(it, minute) }
        selected = found
        if (found != null) {
            suggestedStart = found.start
            suggestedEnd = found.end
        } else {
            suggestedStart = (minute / 60) * 60
            suggestedEnd = min(suggestedStart + 60, 1440)
        }
        editorOpen = true
    }

    fun addActivity() {
        editingRunningActivity = false
        // For today's plan, default the manual editor to the current time.
        // The live timer captures the exact moment its Start timer button is pressed.
        val start = if (selectedDate == LocalDate.now()) {
            LocalTime.now().let { it.hour * 60 + it.minute }
        } else {
            nextFreeMinute(activities)
        }
        selected = null
        suggestedStart = start
        suggestedEnd = min(start + 60, 1440)
        editorOpen = true
    }

    fun persistUpdatedActivities(updated: List<ActivityBlock>) {
        activities.clear()
        activities.addAll(updated)
        saveActivities(context, selectedDate, updated)
    }

    fun startLiveActivity(
        title: String,
        color: String,
        subactivities: List<String>,
        scheduledStopAtMillis: Long?,
    ) {
        if (runningActivity != null) return
        val startedAt = System.currentTimeMillis()
        val localStart = Instant.ofEpochMilli(startedAt).atZone(ZoneId.systemDefault())
        val active = RunningActivity(
            id = startedAt,
            title = title,
            startedAtMillis = startedAt,
            startDate = localStart.toLocalDate(),
            startMinute = localStart.hour * 60 + localStart.minute,
            color = color,
            subactivities = subactivities,
            scheduledStopAtMillis = scheduledStopAtMillis,
        )
        saveRunningActivity(context, active)
        scheduleAutomaticStop(context, active)
        if (scheduledStopAtMillis != null) {
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                requestExactAlarmAccessIfNeeded(context)
            }
        }
        runningActivity = active
        timerNowMillis = startedAt
        editorOpen = false
        editingRunningActivity = false
    }

    fun updateRunningActivity(
        title: String,
        color: String,
        subactivities: List<String>,
        scheduledStopAtMillis: Long?,
    ) {
        val active = runningActivity ?: return
        val updated = active.copy(
            title = title,
            color = color,
            subactivities = subactivities,
            scheduledStopAtMillis = scheduledStopAtMillis,
        )
        saveRunningActivity(context, updated)
        scheduleAutomaticStop(context, updated)
        if (scheduledStopAtMillis != null) {
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                requestExactAlarmAccessIfNeeded(context)
            }
        }
        runningActivity = updated
        editorOpen = false
        editingRunningActivity = false
    }

    fun endLiveActivity(automatic: Boolean = false) {
        val active = runningActivity ?: return
        val finishedAt = if (automatic) {
            active.scheduledStopAtMillis ?: System.currentTimeMillis()
        } else {
            System.currentTimeMillis()
        }
        completeRunningActivity(context, active, finishedAt, notify = automatic)
        if (selectedDate == active.startDate) {
            activities.clear()
            activities.addAll(loadActivities(context, active.startDate))
        }
        runningActivity = null
        editorOpen = false
        editingRunningActivity = false
    }

    val planned = dayEntries.sumOf { it.end - it.start }.coerceIn(0, 1440)
    val free = 1440 - planned
    val today = LocalDate.now()
    val yesterday = today.minusDays(1)
    val tomorrow = today.plusDays(1)
    val dayLabel = when {
        selectedDate == today -> "TODAY"
        selectedDate == yesterday -> "YESTERDAY"
        selectedDate == tomorrow -> "TOMORROW"
        selectedDate.isBefore(yesterday) -> "PAST DAY"
        else -> "FUTURE DAY"
    }
    val planHeading = when {
        selectedDate == today -> "TODAY'S PLAN"
        selectedDate == yesterday -> "YESTERDAY'S PLAN"
        selectedDate == tomorrow -> "TOMORROW'S PLAN"
        selectedDate.isBefore(yesterday) -> "PAST DAY'S PLAN"
        else -> "FUTURE DAY'S PLAN"
    }
    val isToday = selectedDate == today

    LaunchedEffect(isToday) {
        if (isToday) {
            while (true) {
                val now = LocalTime.now()
                currentMinute = now.hour * 60 + now.minute
                delay(1_000L)
            }
        }
    }

    LaunchedEffect(runningActivity?.id, runningActivity?.scheduledStopAtMillis) {
        while (runningActivity != null) {
            val now = System.currentTimeMillis()
            timerNowMillis = now
            val deadline = runningActivity?.scheduledStopAtMillis
            if (deadline != null && now >= deadline) {
                endLiveActivity(automatic = true)
                break
            }
            delay(1_000L)
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Accent, onPrimary = Color(0xFF17131F), background = Background,
        surface = SurfaceDark, onSurface = TextPrimary, secondary = TextMuted,
    )) {
        Surface(Modifier.fillMaxSize(), color = Background) {
            Column(
                Modifier.fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(dayLabel, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.2.sp)
                        Row(
                            Modifier.clip(RoundedCornerShape(9.dp)).clickable { showDatePicker = true }.padding(vertical = 3.dp, horizontal = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Icon(Icons.Default.CalendarMonth, contentDescription = "Choose date", tint = TextMuted, modifier = Modifier.size(18.dp))
                            Text(selectedDate.format(DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault())), color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))

                Box(
                    Modifier.fillMaxWidth().pointerInput(selectedDate) {
                        var dragDistance = 0f
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { change, amount ->
                                dragDistance += amount
                                change.consume()
                            },
                            onDragEnd = {
                                val threshold = 56.dp.toPx()
                                if (dragDistance > threshold) {
                                    selectedDate = selectedDate.plusDays(1).coerceIn(yesterday, tomorrow)
                                    editorOpen = false
                                } else if (dragDistance < -threshold) {
                                    selectedDate = selectedDate.minusDays(1).coerceIn(yesterday, tomorrow)
                                    editorOpen = false
                                }
                                dragDistance = 0f
                            },
                            onDragCancel = { dragDistance = 0f },
                        )
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    DayDial(
                        activities = dayEntries,
                        showCurrentTime = isToday,
                        currentMinute = currentMinute,
                        onTap = ::editAt,
                    )
                    Column(
                        Modifier.fillMaxWidth(0.56f).aspectRatio(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("☾", color = Color(0xFF9699FF), fontSize = 17.sp, lineHeight = 19.sp)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                selectedDate.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())
                                    .uppercase(Locale.getDefault()),
                                color = TextPrimary,
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp,
                            )
                            Text("24", color = TextPrimary, fontSize = 48.sp, lineHeight = 49.sp, fontWeight = FontWeight.Light)
                            Text("HOURS", color = TextMuted, fontSize = 10.sp, letterSpacing = 2.4.sp, fontWeight = FontWeight.Medium)
                        }
                        Text("☀", color = Color(0xFFFFD166), fontSize = 16.sp, lineHeight = 18.sp)
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SurfaceDark).padding(horizontal = 14.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Metric("PLANNED", duration(planned), Accent)
                    Box(Modifier.width(1.dp).height(30.dp).background(RingTrack))
                    Metric("FREE TIME", duration(free), TextPrimary)
                    Box(Modifier.width(1.dp).height(30.dp).background(RingTrack))
                    Metric("ACTIVITIES", dayEntries.size.toString(), TextPrimary)
                }

                if (runningActivity != null) {
                    Spacer(Modifier.height(14.dp))
                    RunningActivityCard(
                        activity = runningActivity!!,
                        nowMillis = timerNowMillis,
                        onClick = ::editRunningActivity,
                        onStop = { endLiveActivity() },
                    )
                }

                Spacer(Modifier.height(25.dp))
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { addActivity() }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(planHeading, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                }
                Spacer(Modifier.height(10.dp))

                if (dayEntries.isEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(SurfaceDark).padding(vertical = 22.dp, horizontal = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("A day with room for anything.", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(5.dp))
                        Text("Tap any point on the ring to add an activity.", color = TextMuted, fontSize = 12.sp, textAlign = TextAlign.Center)
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        dayEntries.forEach { block ->
                            val live = runningActivity?.takeIf { it.id == block.id }
                            ActivityRow(
                                block = block,
                                onClick = { if (live != null) editRunningActivity() else editAt(block.start) },
                                isRunning = live != null,
                                runningEndMinute = live?.scheduledStopAtMillis?.let {
                                    minuteOnDate(live.startDate, it)
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
            }
        }
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = selectedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        // The date picker is shown outside the main content MaterialTheme, so give
        // the dialog its own Soluna dark theme instead of Android's default light surface.
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = Accent,
                onPrimary = Color(0xFF17131F),
                background = Background,
                surface = Background,
                onSurface = TextPrimary,
                secondary = TextMuted,
            )
        ) {
            DatePickerDialog(
                onDismissRequest = { showDatePicker = false },
                confirmButton = {
                    TextButton(onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            selectedDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                            editorOpen = false
                        }
                        showDatePicker = false
                    }) { Text("Done", color = Accent) }
                },
                dismissButton = {
                    TextButton(onClick = { showDatePicker = false }) { Text("Cancel", color = TextMuted) }
                },
                // Apply the same background to the dialog's outer surface, including
                // the footer behind the Cancel and Done actions.
                colors = DatePickerDefaults.colors(containerColor = Background),
            ) {
                DatePicker(
                    state = datePickerState,
                    colors = DatePickerDefaults.colors(
                        containerColor = Background,
                        titleContentColor = TextPrimary,
                        headlineContentColor = TextPrimary,
                        weekdayContentColor = TextMuted,
                        subheadContentColor = TextMuted,
                        yearContentColor = TextPrimary,
                        currentYearContentColor = Accent,
                        selectedYearContentColor = Color(0xFF17131F),
                        selectedYearContainerColor = Accent,
                        dayContentColor = TextPrimary,
                        disabledDayContentColor = TextMuted,
                        selectedDayContentColor = Color(0xFF17131F),
                        disabledSelectedDayContentColor = TextMuted,
                        selectedDayContainerColor = Accent,
                        todayContentColor = Accent,
                        todayDateBorderColor = Accent,
                        dayInSelectionRangeContainerColor = Raised,
                        dayInSelectionRangeContentColor = TextPrimary,
                        dividerColor = RingTrack,
                    ),
                )
            }
        }
    }

    if (editorOpen) {
        ActivityEditor(
            existing = selected,
            running = if (editingRunningActivity) runningActivity else null,
            initialStart = suggestedStart,
            initialEnd = suggestedEnd,
            allActivities = dayEntries,
            onStartTimer = if (isToday && runningActivity == null && !editingRunningActivity) {
                { title, color, subs, stopAt -> startLiveActivity(title, color, subs, stopAt) }
            } else null,
            onSaveRunning = { title, color, subs, stopAt ->
                updateRunningActivity(title, color, subs, stopAt)
            },
            onDismiss = {
                editorOpen = false
                editingRunningActivity = false
            },
            onSave = { updated ->
                val next = activities.toMutableList()
                val index = next.indexOfFirst { it.id == updated.id }
                if (index >= 0) next[index] = updated else next.add(updated)
                persistUpdatedActivities(next)
                editorOpen = false
            },
            onDelete = { id ->
                persistUpdatedActivities(activities.filterNot { it.id == id })
                editorOpen = false
            },
        )
    }
}

@Composable
private fun Metric(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, color = TextMuted, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp)
        Text(value, color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RunningActivityCard(
    activity: RunningActivity,
    nowMillis: Long,
    onClick: () -> Unit,
    onStop: () -> Unit,
) {
    val activityColor = parseColor(activity.color)
    val elapsed = elapsedClock(activity.startedAtMillis, nowMillis)
    val shape = RoundedCornerShape(16.dp)

    Column(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(SurfaceDark)
            .border(1.dp, activityColor.copy(alpha = 0.72f), shape)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("NOW TRACKING", color = activityColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                Text(activity.title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "STARTED ${activity.startDate.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))} · ${timeLabel(activity.startMinute)}",
                    color = TextMuted,
                    fontSize = 10.sp,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(elapsed, color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.Medium)
                Text("ELAPSED", color = TextMuted, fontSize = 9.sp, letterSpacing = 1.sp)
            }
        }
        activity.scheduledStopAtMillis?.let { stopAt ->
            Text(
                "AUTO STOP · ${stopTimeLabel(stopAt)}",
                color = activityColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.5.sp,
            )
        }
        Button(
            onClick = onStop,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(11.dp),
            colors = ButtonDefaults.buttonColors(containerColor = activityColor),
        ) {
            Text("END ACTIVITY", color = readableTextColor(activityColor), fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp)
        }
    }
}

@Composable
private fun ActivityRow(
    block: ActivityBlock,
    onClick: () -> Unit,
    isRunning: Boolean = false,
    runningEndMinute: Int? = null,
) {
    val color = parseColor(block.color)
    val timeRange = when {
        isRunning && runningEndMinute == null -> "${timeLabel(block.start)} – Ongoing"
        isRunning -> "${timeLabel(block.start)} – ${timeLabel(runningEndMinute!!)}"
        else -> "${timeLabel(block.start)} – ${timeLabel(block.end)}"
    }
    val foreground = readableTextColor(color)
    val badgeBackground = if (foreground == Color.White) {
        Color.White.copy(alpha = 0.16f)
    } else {
        Color.Black.copy(alpha = 0.10f)
    }

    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(color)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                block.title,
                color = foreground,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                timeRange,
                color = foreground.copy(alpha = 0.76f),
                fontSize = 11.sp,
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier.clip(RoundedCornerShape(9.dp))
                .background(badgeBackground)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (isRunning) "LIVE" else duration(block.end - block.start),
                color = foreground,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun DayDial(
    activities: List<ActivityBlock>,
    showCurrentTime: Boolean,
    currentMinute: Int,
    onTap: (Int) -> Unit,
) {
    Canvas(
        Modifier.fillMaxWidth().widthIn(max = 320.dp).aspectRatio(1f).pointerInput(activities) {
            detectTapGestures { tap ->
                val cx = size.width / 2f
                val cy = size.height / 2f
                val dx = tap.x - cx
                val dy = tap.y - cy
                val distance = sqrt(dx * dx + dy * dy)
                val radius = minOf(size.width, size.height).toFloat() * 0.39f
                if (distance in (radius * 0.80f)..(radius * 1.20f)) {
                    val degrees = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                    val clockAngle = (degrees + 90f + 360f) % 360f
                    onTap(((clockAngle / 360f) * 1440f).roundToInt().coerceIn(0, 1439))
                }
            }
        },
    ) {
        val center = Offset(size.width / 2f, size.height / 2f)
        // Larger, fuller proportions inspired by the reference dial.
        val radius = size.minDimension * 0.39f
        val stroke = 32.dp.toPx()
        val topLeft = Offset(center.x - radius, center.y - radius)
        val arcSize = Size(radius * 2f, radius * 2f)

        // Charcoal unplanned time and sharp, flat-ended activity segments.
        drawArc(
            RingTrack, -90f, 360f, false, topLeft, arcSize,
            style = Stroke(stroke, cap = StrokeCap.Butt),
        )

        activities.forEach { item ->
            val color = parseColor(item.color)
            val first = min(item.end - item.start, 1440 - item.start)
            activityArc(color, item.start, first, topLeft, arcSize, stroke)
            val remainder = item.end - item.start - first
            if (remainder > 0) activityArc(color, 0, remainder, topLeft, arcSize, stroke)
        }

        // Draw ticks after the activity arcs so they remain crisp and visible.
        // All marks start at the inner border (where the ring meets the center)
        // and extend outward. Major marks span almost the full 32dp band, medium
        // marks stop before the label lane, and minor marks stay short and precise.
        val tickInner = radius - stroke * 0.5f + 0.5.dp.toPx()
        val majorTickLength = stroke - 1.5.dp.toPx()
        val mediumTickLength = stroke * 0.50f
        val minorTickLength = stroke * 0.28f
        for (minute in 0 until 1440 step 5) {
            val isHour = minute % 60 == 0
            val isQuarter = minute % 15 == 0
            val angle = Math.toRadians((-90f + minute / 1440f * 360f).toDouble())
            val tickLength = when {
                isHour -> majorTickLength
                isQuarter -> mediumTickLength
                else -> minorTickLength
            }
            val outer = tickInner + tickLength
            val segment = activities.firstOrNull { contains(it, minute) }
            val tickColor = if (segment != null) {
                val activityColor = parseColor(segment.color)
                val tint = when {
                    isHour -> 0.70f
                    isQuarter -> 0.56f
                    else -> 0.42f
                }
                lightenForTick(activityColor, tint).copy(alpha = 0.98f)
            } else {
                Color(0xFFB0B4BE).copy(
                    alpha = when {
                        isHour -> 0.82f
                        isQuarter -> 0.66f
                        else -> 0.52f
                    }
                )
            }

            drawLine(
                tickColor,
                Offset(center.x + cos(angle).toFloat() * tickInner, center.y + sin(angle).toFloat() * tickInner),
                Offset(center.x + cos(angle).toFloat() * outer, center.y + sin(angle).toFloat() * outer),
                strokeWidth = when {
                    isHour -> 1.85.dp.toPx()
                    isQuarter -> 1.20.dp.toPx()
                    else -> 0.90.dp.toPx()
                },
                cap = StrokeCap.Butt,
            )
        }

        // Three-hour labels occupy a separate outer radial zone within the band.
        val labelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(238, 238, 242)
            textAlign = android.graphics.Paint.Align.CENTER
            textSize = 10.sp.toPx()
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        }
        // Keep numbers on the mid/outer side of the band; medium and minor ticks end inside this lane.
        val labelRadius = radius + 4.dp.toPx()
        listOf(0, 3, 6, 9, 12, 15, 18, 21).forEach { hour ->
            val angle = Math.toRadians((-90f + hour * 15f).toDouble())
            drawContext.canvas.nativeCanvas.drawText(
                String.format(Locale.US, "%02d", hour),
                center.x + cos(angle).toFloat() * labelRadius,
                center.y + sin(angle).toFloat() * labelRadius + 3.5.dp.toPx(),
                labelPaint,
            )
        }

        // Both the indicator line and pill use the same minute state, refreshed
        // from LocalTime every second by PlannerApp while today's plan is visible.
        if (showCurrentTime) {
            val hour = (currentMinute / 60).coerceIn(0, 23)
            val minute = currentMinute % 60
            val angleDegrees = -90f + currentMinute / 1440f * 360f
            val angle = Math.toRadians(angleDegrees.toDouble())
            val cosAngle = cos(angle).toFloat()
            val sinAngle = sin(angle).toFloat()

            val lineInner = radius - stroke * 0.5f - 1.dp.toPx()
            val lineOuter = radius + stroke * 0.5f + 13.dp.toPx()
            drawLine(
                Color.White,
                Offset(center.x + cosAngle * lineInner, center.y + sinAngle * lineInner),
                Offset(center.x + cosAngle * lineOuter, center.y + sinAngle * lineOuter),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Butt,
            )

            val timeText = String.format(Locale.US, "%02d:%02d", hour, minute)
            val pillPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.WHITE
                textAlign = android.graphics.Paint.Align.CENTER
                textSize = 9.sp.toPx()
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            }
            val pillHeight = 18.dp.toPx()
            val pillWidth = pillPaint.measureText(timeText) + 12.dp.toPx()
            val desiredRadius = radius + stroke * 0.5f + 25.dp.toPx()
            val pillCenterX = (center.x + cosAngle * desiredRadius)
                .coerceIn(pillWidth / 2f + 2.dp.toPx(), size.width - pillWidth / 2f - 2.dp.toPx())
            val pillCenterY = (center.y + sinAngle * desiredRadius)
                .coerceIn(pillHeight / 2f + 2.dp.toPx(), size.height - pillHeight / 2f - 2.dp.toPx())
            val pillRect = android.graphics.RectF(
                pillCenterX - pillWidth / 2f,
                pillCenterY - pillHeight / 2f,
                pillCenterX + pillWidth / 2f,
                pillCenterY + pillHeight / 2f,
            )
            drawContext.canvas.nativeCanvas.drawRoundRect(
                pillRect, pillHeight / 2f, pillHeight / 2f, pillPaint,
            )
            val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.rgb(25, 26, 30)
                textAlign = android.graphics.Paint.Align.CENTER
                textSize = 9.sp.toPx()
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            }
            val baseline = pillCenterY - (textPaint.ascent() + textPaint.descent()) / 2f
            drawContext.canvas.nativeCanvas.drawText(timeText, pillCenterX, baseline, textPaint)
        }
    }
}

private fun lightenForTick(color: Color, amount: Float): Color {
    val tint = amount.coerceIn(0f, 1f)
    return Color(
        red = color.red + (1f - color.red) * tint,
        green = color.green + (1f - color.green) * tint,
        blue = color.blue + (1f - color.blue) * tint,
        alpha = color.alpha,
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.activityArc(
    color: Color, start: Int, duration: Int, topLeft: Offset, size: Size, stroke: Float,
) {
    if (duration <= 0) return
    val sweep = duration / 1440f * 360f
    drawArc(color, -90f + start / 1440f * 360f, sweep, false, topLeft, size, style = Stroke(stroke, cap = StrokeCap.Butt))
}

@Composable
private fun ActivityEditor(
    existing: ActivityBlock?,
    running: RunningActivity? = null,
    initialStart: Int,
    initialEnd: Int,
    allActivities: List<ActivityBlock>,
    onDismiss: () -> Unit,
    onSave: (ActivityBlock) -> Unit,
    onDelete: (Long) -> Unit,
    onStartTimer: ((String, String, List<String>, Long?) -> Unit)? = null,
    onSaveRunning: ((String, String, List<String>, Long?) -> Unit)? = null,
) {
    val context = LocalContext.current
    var isLiveMode by remember(existing?.id, running?.id, initialStart) { mutableStateOf(false) }
    var title by remember(existing?.id, running?.id, initialStart) {
        mutableStateOf(running?.title ?: existing?.title.orEmpty())
    }
    var start by remember(existing?.id, running?.id, initialStart) {
        mutableIntStateOf(running?.startMinute ?: initialStart)
    }
    var end by remember(existing?.id, initialEnd) { mutableIntStateOf(initialEnd) }
    var selectedColor by remember(existing?.id, running?.id) {
        mutableStateOf(parseColor(running?.color ?: existing?.color ?: colorHex(Palette.first())))
    }
    var subactivities by remember(existing?.id, running?.id, initialStart) {
        mutableStateOf(running?.subactivities ?: existing?.subactivities ?: emptyList())
    }
    var stopTimeEnabled by remember(running?.id) {
        mutableStateOf(running?.scheduledStopAtMillis != null)
    }
    var stopAtMillis by remember(running?.id) { mutableStateOf(running?.scheduledStopAtMillis) }
    var editingSubactivityIndex by remember(existing?.id, running?.id, initialStart) { mutableIntStateOf(-1) }
    var error by remember { mutableStateOf<String?>(null) }

    fun pickTime(isStart: Boolean) {
        val current = if (isStart) start else end % 1440
        TimePickerDialog(context, { _, hour, minute ->
            val picked = hour * 60 + minute
            if (isStart) {
                val oldEnd = end % 1440
                start = picked
                end = if (oldEnd <= picked) oldEnd + 1440 else oldEnd
            } else end = if (picked <= start) picked + 1440 else picked
            error = null
        }, current / 60, current % 60, false).show()
    }

    fun pickStopTime() {
        val zone = ZoneId.systemDefault()
        val now = Instant.ofEpochMilli(System.currentTimeMillis()).atZone(zone)
        val initial = stopAtMillis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
            ?: now.plusHours(1).toLocalTime()
        TimePickerDialog(context, { _, hour, minute ->
            var chosen = now.toLocalDate().atTime(hour, minute)
            if (!chosen.isAfter(now.toLocalDateTime())) chosen = chosen.plusDays(1)
            stopAtMillis = chosen.atZone(zone).toInstant().toEpochMilli()
            error = null
        }, initial.hour, initial.minute, false).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Raised,
        title = {
            Text(
                when {
                    running != null -> "Edit live activity"
                    existing != null -> "Edit activity"
                    else -> "New activity"
                },
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; error = null },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Activity name") },
                    placeholder = { Text("e.g. Exercise") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        disabledTextColor = TextMuted,
                        cursorColor = Accent,
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = RingTrack,
                        focusedLabelColor = Accent,
                        unfocusedLabelColor = TextMuted,
                        focusedPlaceholderColor = TextMuted,
                        unfocusedPlaceholderColor = TextMuted,
                    ),
                )
                if (existing == null && running == null && onStartTimer != null) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("ACTIVITY TYPE", color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                            Text(
                                if (isLiveMode) "Live activity · runs until you stop it"
                                else "Standard activity · fixed start and end",
                                color = TextMuted,
                                fontSize = 10.sp,
                            )
                        }
                        Switch(
                            checked = isLiveMode,
                            onCheckedChange = { isLiveMode = it; error = null },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF17131F),
                                checkedTrackColor = Accent,
                            ),
                        )
                    }
                }
                Text("TIME", color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                if (running != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TimeButton(
                            "STARTED",
                            "${running.startDate.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))} · ${timeLabel(running.startMinute)}",
                            Modifier.weight(1f),
                        ) { }
                    }
                } else if (isLiveMode) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("STARTS WHEN TIMER STARTS", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "The exact start time is captured when you press Start timer. No planned end time.",
                            color = TextMuted,
                            fontSize = 10.sp,
                        )
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        TimeButton("START", timeLabel(start), Modifier.weight(1f)) { pickTime(true) }
                        Text("—", color = TextMuted)
                        TimeButton("END", timeLabel(end), Modifier.weight(1f)) { pickTime(false) }
                    }
                }

                if (((running == null && existing == null && onStartTimer != null && isLiveMode)) || running != null) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("AUTOMATIC STOP", color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                            Text("End and save this activity at a chosen time", color = TextMuted, fontSize = 10.sp)
                        }
                        Switch(
                            checked = stopTimeEnabled,
                            onCheckedChange = { enabled ->
                                stopTimeEnabled = enabled
                                if (enabled && stopAtMillis == null) {
                                    stopAtMillis = System.currentTimeMillis() + 60L * 60L * 1000L
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF17131F),
                                checkedTrackColor = Accent,
                            ),
                        )
                    }
                    if (stopTimeEnabled) {
                        TimeButton(
                            "STOP AT",
                            stopAtMillis?.let { stopTimeLabel(it) } ?: "Choose time",
                            Modifier.fillMaxWidth(),
                            onClick = ::pickStopTime,
                        )
                    }
                    if (running == null) {
                        Text(
                            "You can still end the activity manually at any time.",
                            color = TextMuted,
                            fontSize = 10.sp,
                        )
                    }
                }

                if (running == null && existing == null && onStartTimer != null && isLiveMode) {
                    Text(
                        "LIVE ACTIVITIES HAVE NO END TIME UNLESS AUTOMATIC STOP IS ENABLED.",
                        color = TextMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.4.sp,
                    )
                }
                Text("COLOR", color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Palette.chunked(7).forEach { rowColors ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            rowColors.forEach { color ->
                                Box(
                                    Modifier.size(32.dp).clip(CircleShape).background(color)
                                        .then(if (selectedColor == color) Modifier.border(2.dp, TextPrimary, CircleShape) else Modifier)
                                        .clickable { selectedColor = color },
                                )
                            }
                        }
                    }
                }

                Divider(color = RingTrack)
                Text(
                    "SUBACTIVITIES",
                    modifier = Modifier.clickable {
                        subactivities = subactivities + ""
                        editingSubactivityIndex = subactivities.lastIndex
                    },
                    color = TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                )
                if (subactivities.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        subactivities.forEachIndexed { index, subactivity ->
                            SubactivityPill(
                                text = subactivity,
                                color = selectedColor,
                                isEditing = editingSubactivityIndex == index,
                                onTextChange = { value ->
                                    subactivities = subactivities.mapIndexed { itemIndex, old ->
                                        if (itemIndex == index) value else old
                                    }
                                },
                                onSwipeLeft = {
                                    subactivities = subactivities.filterIndexed { itemIndex, _ -> itemIndex != index }
                                    editingSubactivityIndex = -1
                                },
                                onSwipeRight = { editingSubactivityIndex = index },
                            )
                        }
                    }
                }
                error?.let { Text(it, color = Color(0xFFFF9AA7), fontSize = 11.sp) }
            }
        },
        confirmButton = {
            when {
                running != null -> {
                    Button(
                        onClick = {
                            val clean = title.trim()
                            val stopAt = if (stopTimeEnabled) stopAtMillis else null
                            when {
                                clean.isEmpty() -> error = "Give this activity a name."
                                stopTimeEnabled && (stopAt == null || stopAt <= System.currentTimeMillis()) ->
                                    error = "Choose a stop time in the future."
                                stopAt != null && stopAt > System.currentTimeMillis() + 24L * 60L * 60L * 1000L ->
                                    error = "Choose an automatic stop within the next 24 hours."
                                else -> onSaveRunning?.invoke(
                                    clean,
                                    colorHex(selectedColor),
                                    subactivities.map { it.trim() }.filter { it.isNotEmpty() },
                                    stopAt,
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent),
                    ) {
                        Text("Save changes", color = Color(0xFF17131F), fontWeight = FontWeight.SemiBold)
                    }
                }
                existing == null && onStartTimer != null && isLiveMode -> {
                    OutlinedButton(
                        onClick = {
                            val clean = title.trim()
                            val stopAt = if (stopTimeEnabled) stopAtMillis else null
                            when {
                                clean.isEmpty() -> error = "Give this activity a name."
                                stopTimeEnabled && (stopAt == null || stopAt <= System.currentTimeMillis()) ->
                                    error = "Choose a stop time in the future."
                                stopAt != null && stopAt > System.currentTimeMillis() + 24L * 60L * 60L * 1000L ->
                                    error = "Choose an automatic stop within the next 24 hours."
                                else -> onStartTimer(
                                    clean,
                                    colorHex(selectedColor),
                                    subactivities.map { it.trim() }.filter { it.isNotEmpty() },
                                    stopAt,
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Accent),
                    ) {
                        Text("Start timer")
                    }
                }
                else -> {
                    Button(
                        onClick = {
                            val clean = title.trim()
                            when {
                                clean.isEmpty() -> error = "Give this activity a name."
                                end <= start -> error = "The end time must be after the start time."
                                end - start > 1440 -> error = "An activity can last up to 24 hours."
                                allActivities.any { it.id != existing?.id && overlaps(start, end, it) } ->
                                    error = "That time overlaps another activity."
                                else -> onSave(
                                    ActivityBlock(
                                        existing?.id ?: System.currentTimeMillis(),
                                        clean,
                                        start,
                                        end,
                                        colorHex(selectedColor),
                                        subactivities.map { it.trim() }.filter { it.isNotEmpty() },
                                    )
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent),
                    ) {
                        Text("Save", color = Color(0xFF17131F), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (existing != null) TextButton(onClick = { onDelete(existing.id) }) { Text("Delete", color = Color(0xFFFF9AA7)) }
                TextButton(onClick = onDismiss) { Text("Cancel", color = TextMuted) }
            }
        },
    )
}

@Composable
private fun SubactivityPill(
    text: String,
    color: Color,
    isEditing: Boolean,
    onTextChange: (String) -> Unit,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
) {
    val foreground = readableTextColor(color)
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(isEditing) {
        if (isEditing) focusRequester.requestFocus()
    }

    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(color)
            .pointerInput(isEditing) {
                var dragDistance = 0f
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, amount ->
                        dragDistance += amount
                        change.consume()
                    },
                    onDragEnd = {
                        val threshold = 38.dp.toPx()
                        when {
                            dragDistance <= -threshold -> onSwipeLeft()
                            dragDistance >= threshold -> onSwipeRight()
                        }
                        dragDistance = 0f
                    },
                    onDragCancel = { dragDistance = 0f },
                )
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isEditing) {
            BasicTextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier.weight(1f).focusRequester(focusRequester),
                singleLine = true,
                textStyle = TextStyle(
                    color = foreground,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
                cursorBrush = SolidColor(foreground),
                decorationBox = { innerTextField ->
                    Box {
                        if (text.isEmpty()) {
                            Text("Subactivity name", color = foreground.copy(alpha = 0.62f), fontSize = 12.sp)
                        }
                        innerTextField()
                    }
                },
            )
        } else {
            Text(
                text.ifBlank { " " },
                modifier = Modifier.weight(1f),
                color = foreground,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun readableTextColor(background: Color): Color {
    fun linearize(channel: Float): Float =
        if (channel <= 0.04045f) channel / 12.92f
        else ((channel + 0.055f) / 1.055f).pow(2.4f)

    val luminance = 0.2126f * linearize(background.red) +
        0.7152f * linearize(background.green) +
        0.0722f * linearize(background.blue)

    // Pick the higher-contrast foreground at the WCAG black/white crossover.
    return if (luminance > 0.179f) Color(0xFF1B1C21) else Color.White
}

@Composable
private fun TimeButton(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(SurfaceDark).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = TextMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Text(value, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun minuteOnDate(startDate: LocalDate, timestampMillis: Long): Int {
    val localTime = Instant.ofEpochMilli(timestampMillis).atZone(ZoneId.systemDefault())
    val dayOffset = ChronoUnit.DAYS.between(startDate, localTime.toLocalDate()).toInt().coerceAtLeast(0)
    return dayOffset * 1440 + localTime.hour * 60 + localTime.minute
}

private fun elapsedClock(startedAtMillis: Long, nowMillis: Long): String {
    val elapsedSeconds = ((nowMillis - startedAtMillis) / 1_000L).coerceAtLeast(0L)
    val hours = elapsedSeconds / 3_600L
    val minutes = (elapsedSeconds % 3_600L) / 60L
    val seconds = elapsedSeconds % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

private const val ACTION_AUTOMATIC_STOP = "com.twentyfourhours.app.AUTOMATIC_STOP"
private const val EXTRA_RUNNING_ACTIVITY_ID = "running_activity_id"
private const val NOTIFICATION_CHANNEL_ID = "activity_completion"
private const val AUTOMATIC_STOP_REQUEST_CODE = 24124

private fun stopTimeLabel(timestampMillis: Long): String {
    val stop = Instant.ofEpochMilli(timestampMillis).atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    val dateLabel = when (stop.toLocalDate()) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> stop.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
    }
    return "$dateLabel · ${stop.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))}"
}

private fun automaticStopPendingIntent(context: Context, activityId: Long = -1L): PendingIntent {
    val intent = Intent(context, AutomaticStopReceiver::class.java)
        .setAction(ACTION_AUTOMATIC_STOP)
        .putExtra(EXTRA_RUNNING_ACTIVITY_ID, activityId)
    return PendingIntent.getBroadcast(
        context,
        AUTOMATIC_STOP_REQUEST_CODE,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private fun scheduleAutomaticStop(context: Context, activity: RunningActivity) {
    val deadline = activity.scheduledStopAtMillis ?: run {
        cancelAutomaticStop(context)
        return
    }
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val pendingIntent = automaticStopPendingIntent(context, activity.id)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && alarmManager.canScheduleExactAlarms()) {
        alarmManager.setExactAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            deadline,
            pendingIntent,
        )
    } else {
        // Fall back to an idle-capable inexact alarm until exact-alarm access is granted.
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            deadline,
            pendingIntent,
        )
    }
}

private fun cancelAutomaticStop(context: Context) {
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val pendingIntent = automaticStopPendingIntent(context)
    alarmManager.cancel(pendingIntent)
    pendingIntent.cancel()
}

private fun requestExactAlarmAccessIfNeeded(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    if (alarmManager.canScheduleExactAlarms()) return
    try {
        context.startActivity(
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                .setData(Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (_: Exception) {
        // The inexact alarm remains scheduled as a fallback.
    }
}

private fun showActivityFinishedNotification(context: Context, activity: RunningActivity) {
    if (Build.VERSION.SDK_INT >= 33 &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        manager.createNotificationChannel(
            NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Activity timers",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Alerts when a timed live activity reaches its stop time."
            }
        )
    }
    val notification = Notification.Builder(context, NOTIFICATION_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
        .setContentTitle("Activity finished")
        .setContentText("${activity.title} has ended and been saved.")
        .setAutoCancel(true)
        .build()
    manager.notify((activity.id % Int.MAX_VALUE).toInt(), notification)
}

private fun completeRunningActivity(
    context: Context,
    activity: RunningActivity,
    finishedAtMillis: Long,
    notify: Boolean,
) {
    val endMinute = minuteOnDate(activity.startDate, finishedAtMillis)
        .coerceIn(activity.startMinute + 1, activity.startMinute + 1440)
    val completed = ActivityBlock(
        id = activity.id,
        title = activity.title,
        start = activity.startMinute,
        end = endMinute,
        color = activity.color,
        subactivities = activity.subactivities,
    )
    val updated = (loadActivities(context, activity.startDate) + completed)
        .distinctBy { it.id }
        .sortedBy { it.start }
    saveActivities(context, activity.startDate, updated)
    saveRunningActivity(context, null)
    cancelAutomaticStop(context)
    if (notify) showActivityFinishedNotification(context, activity)
}

class AutomaticStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val active = loadRunningActivity(context) ?: return
        val expectedId = intent?.getLongExtra(EXTRA_RUNNING_ACTIVITY_ID, -1L) ?: -1L
        if (active.id != expectedId) return
        val deadline = active.scheduledStopAtMillis ?: return
        if (deadline > System.currentTimeMillis()) {
            scheduleAutomaticStop(context, active)
            return
        }
        completeRunningActivity(context, active, deadline, notify = true)
    }
}

class RescheduleAutomaticStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            loadRunningActivity(context)?.let { scheduleAutomaticStop(context, it) }
        }
    }
}

private fun nextFreeMinute(items: List<ActivityBlock>): Int {
    // For an unassigned new activity, begin with midnight and find the first free hour.
    for (offset in 0 until 24) {
        val minute = offset * 60
        if (items.none { contains(it, minute) }) return minute
    }
    return 0
}

private fun contains(block: ActivityBlock, minute: Int): Boolean = ((minute - block.start + 1440) % 1440) < (block.end - block.start)

private fun overlaps(start: Int, end: Int, other: ActivityBlock): Boolean = listOf(-1440, 0, 1440).any { offset ->
    start < other.end + offset && end > other.start + offset
}

private fun timeLabel(total: Int): String = LocalTime.of((total % 1440) / 60, total % 60)
    .format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()))

private fun duration(total: Int): String {
    val h = total / 60
    val m = total % 60
    return when { h == 0 -> "${m}m"; m == 0 -> "${h}h"; else -> "${h}h ${m}m" }
}

private fun colorHex(color: Color): String = String.format(Locale.US, "#%06X", 0xFFFFFF and color.toArgb())
private fun parseColor(value: String): Color = try {
    val parsed = Color(AndroidColor.parseColor(value))
    Palette.firstOrNull { it.toArgb() == parsed.toArgb() } ?: run {
        val sourceHsv = FloatArray(3)
        AndroidColor.colorToHSV(parsed.toArgb(), sourceHsv)
        // Keep neutral legacy shades neutral; map older saturated swatches to the
        // closest hue in the revised palette so saved activities remain editable.
        if (sourceHsv[1] < 0.20f) {
            parsed
        } else {
            val index = Palette.indices.minBy { candidateIndex ->
                val candidateHsv = FloatArray(3)
                AndroidColor.colorToHSV(Palette[candidateIndex].toArgb(), candidateHsv)
                val rawHueDistance = kotlin.math.abs(sourceHsv[0] - candidateHsv[0])
                val hueDistance = min(rawHueDistance, 360f - rawHueDistance) / 180f
                val saturationDistance = sourceHsv[1] - candidateHsv[1]
                val valueDistance = sourceHsv[2] - candidateHsv[2]
                hueDistance * hueDistance +
                    saturationDistance * saturationDistance * 0.12f +
                    valueDistance * valueDistance * 0.08f
            }
            Palette[index]
        }
    }
} catch (_: Exception) {
    Palette.first()
}

private fun loadRunningActivity(context: Context): RunningActivity? {
    val preferences = context.getSharedPreferences("twenty_four_hours", Context.MODE_PRIVATE)
    val raw = preferences.getString("running_activity", null) ?: return null
    return try {
        val item = JSONObject(raw)
        val subArray = item.optJSONArray("subactivities")
        val subs = buildList {
            if (subArray != null) {
                for (i in 0 until subArray.length()) {
                    val value = subArray.optString(i).trim()
                    if (value.isNotEmpty()) add(value)
                }
            }
        }
        RunningActivity(
            id = item.optLong("id", 0L),
            title = item.optString("title", ""),
            startedAtMillis = item.optLong("startedAtMillis", 0L),
            startDate = LocalDate.parse(item.optString("startDate")),
            startMinute = item.optInt("startMinute", -1),
            color = item.optString("color", colorHex(Palette.first())),
            subactivities = subs,
            scheduledStopAtMillis = item.optLong("scheduledStopAtMillis", -1L).takeIf { it > 0L },
        ).takeIf {
            it.title.isNotBlank() &&
                it.startedAtMillis > 0L &&
                it.startMinute in 0..1439
        }
    } catch (_: Exception) {
        null
    }
}

private fun saveRunningActivity(context: Context, activity: RunningActivity?) {
    val preferences = context.getSharedPreferences("twenty_four_hours", Context.MODE_PRIVATE)
    if (activity == null) {
        preferences.edit().remove("running_activity").apply()
        return
    }

    val subJson = JSONArray()
    activity.subactivities.forEach { subJson.put(it) }
    val json = JSONObject()
        .put("id", activity.id)
        .put("title", activity.title)
        .put("startedAtMillis", activity.startedAtMillis)
        .put("startDate", activity.startDate.toString())
        .put("startMinute", activity.startMinute)
        .put("color", activity.color)
        .put("subactivities", subJson)
        .put("scheduledStopAtMillis", activity.scheduledStopAtMillis ?: -1L)

    preferences.edit().putString("running_activity", json.toString()).apply()
}

private fun loadActivities(context: Context, date: LocalDate): List<ActivityBlock> {
    val preferences = context.getSharedPreferences("twenty_four_hours", Context.MODE_PRIVATE)
    val dateKey = "activities_${date}"
    var raw = preferences.getString(dateKey, null)

    // Preserve the schedule made in the first app version by assigning it to today's date.
    if (raw == null && date == LocalDate.now()) {
        raw = preferences.getString("activities", null)
        if (raw != null) {
            preferences.edit().putString(dateKey, raw).remove("activities").apply()
        }
    }

    if (raw.isNullOrBlank()) return emptyList()
    return try {
        val array = JSONArray(raw)
        buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val subArray = item.optJSONArray("subactivities")
                val subs = buildList {
                    if (subArray != null) {
                        for (j in 0 until subArray.length()) {
                            val sub = subArray.optString(j).trim()
                            if (sub.isNotEmpty()) add(sub)
                        }
                    }
                }
                add(
                    ActivityBlock(
                        item.optLong("id", System.currentTimeMillis() + i),
                        item.optString("title", "Activity"),
                        item.optInt("start", 0),
                        item.optInt("end", 60),
                        item.optString("color", colorHex(Palette.first())),
                        subs,
                    )
                )
            }
        }.filter { it.title.isNotBlank() && it.start in 0..1439 && it.end > it.start && it.end - it.start <= 1440 }
            .sortedBy { it.start }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun saveActivities(context: Context, date: LocalDate, activities: List<ActivityBlock>) {
    val json = JSONArray()
    activities.sortedBy { it.start }.forEach { item ->
        val subJson = JSONArray()
        item.subactivities.forEach { subJson.put(it) }
        json.put(
            JSONObject()
                .put("id", item.id)
                .put("title", item.title)
                .put("start", item.start)
                .put("end", item.end)
                .put("color", item.color)
                .put("subactivities", subJson)
        )
    }
    context.getSharedPreferences("twenty_four_hours", Context.MODE_PRIVATE)
        .edit()
        .putString("activities_${date}", json.toString())
        .apply()
}

