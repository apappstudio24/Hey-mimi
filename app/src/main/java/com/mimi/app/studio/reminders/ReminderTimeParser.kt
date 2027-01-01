package com.mimi.app.studio.reminders

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/**
 * Parses Tamil and Tanglish reminder times into epoch millis.
 * Supports "காலை 10:00", "காலை 10 மணி", "மாலை 5 மணி", "10:30", "5 pm",
 * "நாளைக்கு".
 */
object ReminderTimeParser {

    private val tomorrowWords = listOf(
        "நாளைக்கு", "நாளை", "naalaikku", "nalaiku", "naalai", "naalaiku", "tomorrow",
    )
    private val morningWords = listOf("காலை", "அதிகாலை", "விடியற்காலை", "kaalai", "kalai", "morning")
    private val eveningWords = listOf(
        "மாலை", "மதியம்", "பிற்பகல்", "இரவு", "afternoon", "evening", "night", "iravu", "maalai", "malai",
    )

    private val colonTime = Regex("(\\d{1,2})\\s*[:.]\\s*(\\d{2})")
    private val maniTime = Regex("(\\d{1,2})\\s*(?:மணி|மணிக்கு|mani|manikku)")
    private val atTime = Regex("(?:at|அட்)\\s+(\\d{1,2})")
    private val plainNumber = Regex("(\\d{1,2})")
    private val pmRegex = Regex("(?:^|[^a-z])pm(?:$|[^a-z])")
    private val amRegex = Regex("(?:^|[^a-z])am(?:$|[^a-z])")

    fun parse(
        text: String,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        if (text.isBlank()) return null
        val lower = text.lowercase(Locale.ROOT)
        val addDay = tomorrowWords.any { lower.contains(it) }
        val hasMorning = morningWords.any { lower.contains(it) }
        val hasEvening = eveningWords.any { lower.contains(it) }
        val explicitPm = when {
            pmRegex.containsMatchIn(lower) -> true
            amRegex.containsMatchIn(lower) -> false
            else -> null
        }

        val colon = colonTime.find(lower)
        val mani = maniTime.find(lower)
        val at = atTime.find(lower)

        var hour: Int? = null
        var minute = 0
        when {
            colon != null -> {
                hour = colon.groupValues[1].toIntOrNull()
                minute = colon.groupValues[2].toIntOrNull() ?: 0
            }
            mani != null -> hour = mani.groupValues[1].toIntOrNull()
            at != null -> hour = at.groupValues[1].toIntOrNull()
            explicitPm != null -> hour = plainNumber.find(lower)?.groupValues?.get(1)?.toIntOrNull()
            hasMorning || hasEvening -> hour = plainNumber.find(lower)?.groupValues?.get(1)?.toIntOrNull()
        }
        val rawHour = hour ?: return null
        if (minute !in 0..59) return null
        val pm: Boolean? = explicitPm ?: when {
            hasEvening && !hasMorning -> true
            hasMorning && !hasEvening -> false
            else -> null
        }
        val hour24 = convertHour(rawHour, pm) ?: return null
        val baseDate = LocalDate.ofInstant(Instant.ofEpochMilli(nowMillis), zone)
            .plusDays(if (addDay) 1 else 0)
        var dateTime = LocalDateTime.of(baseDate, LocalTime.of(hour24, minute))
        if (!addDay && dateTime.atZone(zone).toInstant().toEpochMilli() <= nowMillis) {
            dateTime = dateTime.plusDays(1)
        }
        return dateTime.atZone(zone).toInstant().toEpochMilli()
    }

    fun label(
        epochMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val date = LocalDate.ofInstant(Instant.ofEpochMilli(epochMillis), zone)
        val time = LocalTime.ofInstant(Instant.ofEpochMilli(epochMillis), zone)
        val today = LocalDate.ofInstant(Instant.ofEpochMilli(nowMillis), zone)
        val prefix = if (date == today.plusDays(1)) "நாளைக்கு " else ""
        val period = when {
            time.hour < 12 -> "காலை"
            time.hour < 16 -> "மதியம்"
            else -> "மாலை"
        }
        val hour12 = if (time.hour % 12 == 0) 12 else time.hour % 12
        val clock = if (time.minute == 0) {
            "$hour12"
        } else {
            String.format(Locale.US, "%d:%02d", hour12, time.minute)
        }
        return "$prefix$period $clock மணி"
    }

    private fun convertHour(rawHour: Int, pm: Boolean?): Int? {
        if (rawHour !in 0..23) return null
        if (pm == null) return rawHour
        if (rawHour == 0 || rawHour > 12) return rawHour
        return if (pm) {
            if (rawHour < 12) rawHour + 12 else 12
        } else {
            if (rawHour == 12) 0 else rawHour
        }
    }
}
