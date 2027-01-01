package com.mimi.app.studio.contacts

import com.mimi.app.studio.data.BehaviorRuleEntity
import java.time.LocalTime
import org.json.JSONObject

/**
 * Reads quiet windows from the behavior_rules table.
 * Rule JSON example: {"type":"quiet_hours","start":"22:00","end":"06:00"}
 */
object QuietWindow {
    private val QUIET_TYPES = setOf("quiet_hours", "quiet_window", "quiet")

    fun isQuiet(rules: List<BehaviorRuleEntity>, now: LocalTime = LocalTime.now()): Boolean {
        return rules.any { rule ->
            if (!rule.enabled) return@any false
            val json = runCatching { JSONObject(rule.ruleJson) }.getOrNull() ?: return@any false
            val type = json.optString("type").lowercase()
            val namedQuiet = rule.name.lowercase().contains("quiet")
            if (type !in QUIET_TYPES && !namedQuiet) return@any false
            val start = parseTime(json.optString("start")) ?: return@any false
            val end = parseTime(json.optString("end")) ?: return@any false
            if (start == end) return@any false
            if (start < end) {
                now >= start && now < end
            } else {
                now >= start || now < end
            }
        }
    }

    private fun parseTime(value: String): LocalTime? {
        val match = Regex("^(\\d{1,2}):(\\d{2})$").find(value.trim()) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return LocalTime.of(hour, minute)
    }
}
