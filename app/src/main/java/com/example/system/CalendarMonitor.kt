package com.example.system

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CalendarEventSnapshot(
    val eventId: Long,
    val title: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val location: String,
    val meetingUrl: String?,
    val calendarEventUri: Uri
) {
    fun minutesUntilStart(nowMs: Long = System.currentTimeMillis()): Int {
        val diff = startTimeMs - nowMs
        if (diff <= 0L) return 0
        return ((diff + 59_999L) / 60_000L).toInt()
    }

    fun isJoinEnabled(nowMs: Long = System.currentTimeMillis()): Boolean {
        return minutesUntilStart(nowMs) <= 5
    }
}

/**
 * F12 CalendarMonitor:
 * - Queries CalendarContract.Instances for [now, now + 60m] and active ongoing events (DTSTART <= now < DTEND)
 * - Excludes all-day events (ALL_DAY = 0), hidden calendars (VISIBLE = 1), unsynced calendars (SYNC_EVENTS = 1)
 * - Polls every 60s + ContentObserver on CalendarContract.Events.CONTENT_URI
 */
class CalendarMonitor(
    private val context: Context,
    private val scope: CoroutineScope
) {
    companion object {
        private const val WINDOW_AHEAD_MS = 60 * 60_000L
        private const val POLL_INTERVAL_MS = 60_000L

        private val MEETING_URL_REGEX = Regex(
            """https?://(?:meet\.google\.com/[^\s<>()]+|(?:[\w.-]+\.)?zoom\.us/j/[^\s<>()]+|teams\.(?:microsoft|live)\.com/[^\s<>()]+|(?:[\w.-]+\.)?webex\.com/[^\s<>()]+|meet\.jit\.si/[^\s<>()]+)""",
            RegexOption.IGNORE_CASE
        )

        fun extractMeetingUrl(location: String?, description: String?): String? {
            val sources = listOfNotNull(description, location)
            for (src in sources) {
                val match = MEETING_URL_REGEX.find(src)?.value?.trimEnd('.', ',', ';', ')')
                if (match != null) return match
            }
            return null
        }
    }

    private val _upcomingEvent = MutableStateFlow<CalendarEventSnapshot?>(null)
    val upcomingEvent: StateFlow<CalendarEventSnapshot?> = _upcomingEvent.asStateFlow()

    private val _hasPermission = MutableStateFlow(checkPermission())
    val hasPermission: StateFlow<Boolean> = _hasPermission.asStateFlow()

    private val dismissedEventEndMs = mutableMapOf<Long, Long>()
    private var enabled = true
    private var pollJob: Job? = null
    private var observerRegistered = false

    private val contentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            scope.launch { refreshNow() }
        }
    }

    fun checkPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun start() {
        if (pollJob != null) return
        registerObserverIfAllowed()
        pollJob = scope.launch {
            while (isActive) {
                refreshNow()
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
        if (observerRegistered) {
            runCatching { context.contentResolver.unregisterContentObserver(contentObserver) }
            observerRegistered = false
        }
    }

    fun setEnabled(isEnabled: Boolean) {
        enabled = isEnabled
        if (!isEnabled) {
            _upcomingEvent.value = null
        } else {
            scope.launch { refreshNow() }
        }
    }

    fun dismissEvent(eventId: Long, endTimeMs: Long? = null) {
        val resolvedEndMs = endTimeMs
            ?: _upcomingEvent.value?.takeIf { it.eventId == eventId }?.endTimeMs
            ?: (System.currentTimeMillis() + WINDOW_AHEAD_MS)
        synchronized(dismissedEventEndMs) {
            dismissedEventEndMs[eventId] = resolvedEndMs
        }
        if (_upcomingEvent.value?.eventId == eventId) {
            _upcomingEvent.value = null
            scope.launch { refreshNow() }
        }
    }

    fun isEventDismissed(eventId: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        return synchronized(dismissedEventEndMs) {
            pruneExpiredDismissalsLocked(nowMs)
            dismissedEventEndMs.containsKey(eventId)
        }
    }

    private fun pruneExpiredDismissalsLocked(nowMs: Long) {
        val it = dismissedEventEndMs.entries.iterator()
        while (it.hasNext()) {
            if (it.next().value <= nowMs) {
                it.remove()
            }
        }
    }

    fun openEventOrJoin(event: CalendarEventSnapshot): Boolean {
        val targetUri = event.meetingUrl?.let { Uri.parse(it) } ?: event.calendarEventUri
        val intent = Intent(Intent.ACTION_VIEW, targetUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    suspend fun refreshNow() {
        val granted = checkPermission()
        _hasPermission.value = granted
        registerObserverIfAllowed()
        if (!granted || !enabled) {
            _upcomingEvent.value = null
            return
        }
        val next = withContext(Dispatchers.IO) { queryNextEvent() }
        _upcomingEvent.value = next
    }

    private fun registerObserverIfAllowed() {
        if (observerRegistered || !checkPermission()) return
        runCatching {
            context.contentResolver.registerContentObserver(
                CalendarContract.Instances.CONTENT_URI,
                true,
                contentObserver
            )
            observerRegistered = true
        }
    }

    private fun queryNextEvent(): CalendarEventSnapshot? {
        val now = System.currentTimeMillis()
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, now - 60_000L)
        ContentUris.appendId(builder, now + WINDOW_AHEAD_MS)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.ALL_DAY
        )
        val selection = buildString {
            append("${CalendarContract.Instances.ALL_DAY} = 0")
            append(" AND ${CalendarContract.Instances.VISIBLE} = 1")
            append(" AND ${CalendarContract.Instances.SYNC_EVENTS} = 1")
            append(" AND ${CalendarContract.Instances.END} > ?")
            append(" AND ${CalendarContract.Instances.BEGIN} <= ?")
        }
        val args = arrayOf(now.toString(), (now + WINDOW_AHEAD_MS).toString())

        return runCatching {
            context.contentResolver.query(
                builder.build(),
                projection,
                selection,
                args,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                val idxId = cursor.getColumnIndex(CalendarContract.Instances.EVENT_ID)
                val idxTitle = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
                val idxBegin = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
                val idxEnd = cursor.getColumnIndex(CalendarContract.Instances.END)
                val idxLoc = cursor.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION)
                val idxDesc = cursor.getColumnIndex(CalendarContract.Instances.DESCRIPTION)

                while (cursor.moveToNext()) {
                    val eventId = if (idxId >= 0) cursor.getLong(idxId) else continue
                    if (isEventDismissed(eventId, now)) continue

                    val begin = if (idxBegin >= 0) cursor.getLong(idxBegin) else continue
                    val end = if (idxEnd >= 0) cursor.getLong(idxEnd) else continue
                    if (end <= now) continue
                    val title = if (idxTitle >= 0) cursor.getString(idxTitle).orEmpty().trim() else ""
                    if (title.isBlank()) continue
                    val location = if (idxLoc >= 0) cursor.getString(idxLoc).orEmpty().trim() else ""
                    val description = if (idxDesc >= 0) cursor.getString(idxDesc).orEmpty() else ""
                    val meetingUrl = extractMeetingUrl(location, description)

                    return@use CalendarEventSnapshot(
                        eventId = eventId,
                        title = title,
                        startTimeMs = begin,
                        endTimeMs = end,
                        location = location,
                        meetingUrl = meetingUrl,
                        calendarEventUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
                    )
                }
                null
            }
        }.getOrNull()
    }
}
