package com.milad.micloner.engine

/**
 * v1.5.0 #42 permission usage timeline: parses the read-only output of `cmd appops get <package>` (run through
 * Shizuku or root). AOSP AppOpsService prints one line per op:
 * ```
 * Uid mode: COARSE_LOCATION: foreground
 * CAMERA: allow; time=+2h3m4s5ms ago; duration=+12s30ms
 * READ_CLIPBOARD: ignore; rejectTime=+1d2h ago
 * RECORD_AUDIO: allow; time=+5s ago (running)
 * ```
 * durations use TimeUtils.formatDuration ("+1d2h3m4s5ms"). The idea is App Manager's App Ops page (GPL; it reads
 * the binder instead) — this parser is written from the AOSP output format and unit-tested with samples.
 */
object AppOpsHistory {
    data class Entry(
        val op: String,
        val mode: String,
        /** epoch ms of the last access / rejection (null = never), computed from "… ago". */
        val lastAccess: Long?,
        val lastReject: Long?,
        val durationMs: Long?,
        val running: Boolean,
    ) {
        val group: String get() = groupOf(op)
    }

    private val LINE = Regex("^(?:Uid mode:\\s*)?([A-Z][A-Z0-9_]+):\\s*([a-z_]+|mode=\\d+)(.*)$")
    private val DUR = Regex("([+-])?(?:(\\d+)d)?(?:(\\d+)h)?(?:(\\d+)m(?!s))?(?:(\\d+)s)?(?:(\\d+)ms)?")

    /** "+1d2h3m4s5ms" → ms (sign ignored), or null. */
    fun duration(s: String): Long? {
        val t = s.trim()
        if (t == "0" || t == "+0" || t == "-0") return 0
        val m = DUR.matchEntire(t) ?: return null
        val g = m.groupValues
        if ((2..6).all { g[it].isEmpty() }) return null
        fun v(i: Int) = g[i].toLongOrNull() ?: 0L
        return v(2) * 86_400_000L + v(3) * 3_600_000L + v(4) * 60_000L + v(5) * 1000L + v(6)
    }

    private fun field(rest: String, key: String): String? {
        val i = rest.indexOf("$key=")
        if (i < 0) return null
        val from = i + key.length + 1
        var end = rest.indexOf(';', from)
        if (end < 0) end = rest.length
        return rest.substring(from, end).trim()
    }

    fun parse(output: String, now: Long): List<Entry> {
        val out = LinkedHashMap<String, Entry>()
        for (raw in output.lineSequence()) {
            val line = raw.trim()
            val m = LINE.matchEntire(line) ?: continue
            val op = m.groupValues[1]
            val mode = m.groupValues[2]
            val rest = m.groupValues[3]
            val ago = field(rest, "time")?.removeSuffix("(running)")?.trim()?.removeSuffix("ago")?.trim()?.let(::duration)
            val rej = field(rest, "rejectTime")?.removeSuffix("ago")?.trim()?.let(::duration)
            val dur = field(rest, "duration")?.let(::duration)
            val e = Entry(op, mode, ago?.let { now - it }, rej?.let { now - it }, dur, rest.contains("(running)"))
            val prev = out[op]
            // "Uid mode:" lines carry the mode only; the package line carries the times
            out[op] = if (prev == null) e else e.copy(
                mode = if (line.startsWith("Uid mode")) prev.mode else e.mode,
                lastAccess = e.lastAccess ?: prev.lastAccess, lastReject = e.lastReject ?: prev.lastReject,
                durationMs = e.durationMs ?: prev.durationMs, running = e.running || prev.running,
            )
        }
        return out.values.toList()
    }

    /** Ops a person cares about, grouped (anything else is "other" and hidden by default). */
    fun groupOf(op: String): String = when (op) {
        "CAMERA", "PHONE_CALL_CAMERA" -> "camera"
        "RECORD_AUDIO", "PHONE_CALL_MICROPHONE", "RECEIVE_AMBIENT_TRIGGER_AUDIO", "RECORD_AUDIO_HOTWORD" -> "mic"
        "COARSE_LOCATION", "FINE_LOCATION", "MONITOR_LOCATION", "MONITOR_HIGH_POWER_LOCATION", "ACCESS_MEDIA_LOCATION" -> "location"
        "READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS" -> "contacts"
        "READ_CALENDAR", "WRITE_CALENDAR" -> "calendar"
        "READ_CALL_LOG", "WRITE_CALL_LOG", "CALL_PHONE", "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "PROCESS_OUTGOING_CALLS" -> "phone"
        "READ_SMS", "RECEIVE_SMS", "SEND_SMS", "RECEIVE_MMS", "READ_CELL_BROADCASTS" -> "sms"
        "READ_CLIPBOARD", "WRITE_CLIPBOARD" -> "clipboard"
        "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO",
        "READ_MEDIA_VISUAL_USER_SELECTED", "MANAGE_EXTERNAL_STORAGE", "LEGACY_STORAGE" -> "storage"
        "BODY_SENSORS", "ACTIVITY_RECOGNITION", "ACTIVITY_RECOGNITION_SOURCE", "HIGH_SAMPLING_RATE_SENSORS" -> "sensors"
        "BLUETOOTH_SCAN", "BLUETOOTH_CONNECT", "BLUETOOTH_ADVERTISE", "NEARBY_WIFI_DEVICES", "UWB_RANGING" -> "nearby"
        "POST_NOTIFICATION", "ACCESS_NOTIFICATIONS" -> "notifications"
        "SYSTEM_ALERT_WINDOW" -> "overlay"
        else -> "other"
    }

    /** Entries with a recorded access or rejection, newest first (the timeline). */
    fun timeline(entries: List<Entry>, includeOther: Boolean = false): List<Entry> =
        entries.filter { (it.lastAccess != null || it.lastReject != null) && (includeOther || it.group != "other") }
            .sortedByDescending { maxOf(it.lastAccess ?: 0L, it.lastReject ?: 0L) }
}
